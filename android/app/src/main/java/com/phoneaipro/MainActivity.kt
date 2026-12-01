package com.phoneaipro

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.phoneaipro.data.ChatStore
import com.phoneaipro.data.ConversationEntity
import com.phoneaipro.data.PhoneAiDatabase
import com.phoneaipro.AgentAction
import com.phoneaipro.phoneuse.FloatingAssistantService
import com.phoneaipro.phoneuse.PhoneTaskEngine
import com.phoneaipro.phoneuse.PhoneUseAccessibilityService
import com.phoneaipro.phoneuse.TaskParseResult
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var database: PhoneAiDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        database = Room.databaseBuilder(
            applicationContext,
            PhoneAiDatabase::class.java,
            "phone-ai-pro.db"
        ).build()
        val store = ChatStore(database.chatDao())
        setContent { MaterialTheme { PhoneAIChat(store) } }
    }

    override fun onDestroy() {
        if (::database.isInitialized) database.close()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneAIChat(store: ChatStore) {
    val assistant = remember { AssistantRepository() }
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current
    val preferences = remember { appContext.getSharedPreferences("phone_ai_pro_settings", Context.MODE_PRIVATE) }
    var selectedProvider by remember { mutableStateOf(preferences.getString("provider", "openrouter") ?: "openrouter") }
    var apiBaseUrl by remember { mutableStateOf(preferences.getString("api_base_url", BuildConfig.API_BASE_URL).orEmpty()) }
    var settingsOpen by remember { mutableStateOf(false) }
    var voiceModeEnabled by remember { mutableStateOf(preferences.getBoolean("voice_mode_enabled", false)) }
    var speakPendingReply by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    val ttsEngine = remember {
        TextToSpeech(appContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
        }
    }
    DisposableEffect(ttsEngine) {
        onDispose {
            ttsEngine.stop()
            ttsEngine.shutdown()
        }
    }
    val conversations by store.conversations().collectAsState(initial = emptyList())
    var selectedId by remember { mutableStateOf<String?>(null) }
    val messageFlow = remember(selectedId) {
        selectedId?.let { store.messages(it) } ?: flowOf(emptyList())
    }
    val messages by messageFlow.collectAsState(initial = emptyList())

    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingPhoneTask by remember { mutableStateOf<TaskParseResult.Ready?>(null) }
    var pendingAgentPlan by remember { mutableStateOf<List<AgentAction>?>(null) }
    var pendingAgentGoal by remember { mutableStateOf<String?>(null) }
    var completedAgentSteps by remember { mutableStateOf<List<String>>(emptyList()) }
    var renameTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val selectedConversation = conversations.firstOrNull { it.id == selectedId }

    LaunchedEffect(speakPendingReply, voiceModeEnabled, ttsReady, messages.lastOrNull()?.id) {
        val latest = messages.lastOrNull()
        if (speakPendingReply && voiceModeEnabled && ttsReady && latest?.role == "assistant") {
            ttsEngine.language = Locale.forLanguageTag("pt-BR")
            ttsEngine.speak(
                latest.content.take(3500),
                TextToSpeech.QUEUE_FLUSH,
                null,
                "phone-ai-voice-mode"
            )
            speakPendingReply = false
        }
    }

    LaunchedEffect(conversations) {
        if (conversations.isEmpty()) {
            selectedId = null
            val created = store.createConversation()
            selectedId = created.id
        } else if (selectedId == null || conversations.none { it.id == selectedId }) {
            selectedId = conversations.first().id
        }
    }


    if (pendingAgentPlan != null) {
        val plan = pendingAgentPlan.orEmpty()
        AlertDialog(
            onDismissRequest = {
                pendingAgentPlan = null
                pendingAgentGoal = null
                completedAgentSteps = emptyList()
            },
            title = { Text("Confirmar próxima ação do PHONE AI PRO") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("A IA propôs " + plan.size + " próxima ação. Cada etapa exige sua aprovação.")
                    plan.forEachIndexed { index, step ->
                        val details = listOfNotNull(step.appName, step.target, step.direction, step.text)
                            .joinToString(" — ")
                        Text((index + 1).toString() + ". " + step.reason +
                            if (details.isBlank()) "" else " — " + details)
                    }
                    Text(
                        "Para decidir o próximo passo, textos visíveis da tela atual (sem valores de campos de senha) serão enviados ao provedor de IA escolhido. Telas financeiras ou não verificáveis são bloqueadas.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val approved = pendingAgentPlan.orEmpty()
                    val goal = pendingAgentGoal.orEmpty()
                    pendingAgentPlan = null
                    scope.launch {
                        loading = true
                        error = null
                        try {
                            if (approved.size != 1 || goal.isBlank()) {
                                error = "Plano inválido: o agente deve executar somente uma ação por vez."
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }
                            if (!FloatingAssistantService.beginTask(appContext, "Preparando tarefa")) {
                                error = "Permita Exibir sobre outros apps para usar o assistente flutuante."
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }

                            val step = approved.single()
                            if (FloatingAssistantService.isStopRequested(appContext)) {
                                error = "Tarefa cancelada pelo usuário."
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }

                            val result = PhoneTaskEngine(appContext).executeAgentAction(
                                step,
                                completedAgentSteps.size + 1,
                                15
                            )
                            if (result.startsWith("ERRO:")) {
                                error = result.removePrefix("ERRO:").trim()
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }

                            completedAgentSteps = completedAgentSteps + result.take(300)
                            if (step.action == "go_home") {
                                error = "Tarefa concluída. " + result
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }
                            if (completedAgentSteps.size >= 15) {
                                error = "A tarefa atingiu o limite de 15 ações. Último resultado: " + result
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }

                            delay(1100)
                            if (FloatingAssistantService.isStopRequested(appContext)) {
                                error = "Tarefa cancelada pelo usuário."
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }
                            val screen = PhoneUseAccessibilityService.readSafeScreen()
                            if (!screen.allowed) {
                                error = "Ação executada, mas a próxima etapa foi bloqueada: " +
                                    (screen.reason ?: "tela não verificável.")
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }

                            val next = assistant.planTask(
                                goal,
                                selectedProvider,
                                apiBaseUrl,
                                screen.content,
                                completedAgentSteps,
                                true
                            )
                            if (FloatingAssistantService.isStopRequested(appContext)) {
                                error = "Tarefa cancelada pelo usuário."
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                                return@launch
                            }
                            if (next.isEmpty()) {
                                error = "Tarefa concluída. " + (completedAgentSteps.lastOrNull() ?: result)
                                pendingAgentGoal = null
                                completedAgentSteps = emptyList()
                            } else {
                                pendingAgentPlan = next
                            }
                        } catch (exception: Exception) {
                            error = exception.message ?: "Falha ao executar a próxima etapa."
                            pendingAgentGoal = null
                            completedAgentSteps = emptyList()
                        } finally {
                            if (!FloatingAssistantService.isStopRequested(appContext)) {
                                FloatingAssistantService.stop(appContext)
                            }
                            loading = false
                        }
                    }
                }) { Text("Aprovar e executar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingAgentPlan = null
                    pendingAgentGoal = null
                    completedAgentSteps = emptyList()
                }) { Text("Cancelar") }
            }
        )
    }

    if (pendingPhoneTask != null) {
        AlertDialog(
            onDismissRequest = { pendingPhoneTask = null },
            title = { Text("Confirmar ação no Android") },
            text = { Text(pendingPhoneTask?.confirmation.orEmpty() + "\n\nA ação só será executada depois da sua confirmação.") },
            confirmButton = {
                TextButton(onClick = {
                    val approved = pendingPhoneTask
                    pendingPhoneTask = null
                    if (approved != null) {
                        runCatching { PhoneTaskEngine(appContext).execute(approved.task) }
                            .onSuccess { error = it }
                            .onFailure { error = it.message ?: "Não foi possível executar a tarefa." }
                    }
                }) { Text("Confirmar") }
            },
            dismissButton = { TextButton(onClick = { pendingPhoneTask = null }) { Text("Cancelar") } }
        )
    }

    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Configurações da IA") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Provedor de IA")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedProvider == "gemini",
                            onClick = { selectedProvider = "gemini" },
                            label = { Text("Gemini") }
                        )
                        FilterChip(
                            selected = selectedProvider == "openrouter",
                            onClick = { selectedProvider = "openrouter" },
                            label = { Text("OpenRouter") }
                        )
                    }
                    OutlinedTextField(
                        value = apiBaseUrl,
                        onValueChange = { apiBaseUrl = it.take(300) },
                        label = { Text("URL HTTPS da API") },
                        placeholder = { Text("https://seu-projeto.up.railway.app") },
                        singleLine = true
                    )
                    Text(
                        "As chaves dos provedores ficam somente no servidor. Não cole chaves aqui.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    HorizontalDivider()
                    Text("Proteção de tela", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "A IA pode abrir apps não financeiros, ler rótulos visíveis, tocar em controles identificados, preencher somente campos de busca e rolar listas. Cada ação exige aprovação. Senhas, envios, compras, exclusões e telas financeiras são bloqueados.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(
                        onClick = {
                            appContext.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    ) { Text("Abrir configurações de acessibilidade") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    preferences.edit()
                        .putString("provider", selectedProvider)
                        .putString("api_base_url", apiBaseUrl.trim().trimEnd('/'))
                        .apply()
                    settingsOpen = false
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { settingsOpen = false }) { Text("Cancelar") } }
        )
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renomear conversa") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(60) },
                    singleLine = true,
                    label = { Text("Nome da conversa") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = renameTarget
                    if (target != null && renameText.isNotBlank()) {
                        scope.launch {
                            runCatching { store.rename(target.id, renameText) }
                                .onFailure { error = it.message }
                            renameTarget = null
                        }
                    }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } }
        )
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Excluir conversa?") },
            text = { Text("As mensagens desta conversa também serão apagadas deste aparelho.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = deleteTarget
                    if (target != null) {
                        scope.launch {
                            store.delete(target.id)
                            if (selectedId == target.id) selectedId = null
                            deleteTarget = null
                        }
                    }
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text("Suas conversas", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(20.dp))
                Button(
                    onClick = {
                        scope.launch {
                            selectedId = store.createConversation().id
                            error = null
                            drawerState.close()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) { Text("＋ Nova conversa") }

                conversations.forEach { conversation ->
                    NavigationDrawerItem(
                        label = { Text(conversation.title, maxLines = 1) },
                        selected = conversation.id == selectedId,
                        onClick = {
                            selectedId = conversation.id
                            error = null
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
                if (selectedConversation != null) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text("Conversa selecionada", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = {
                            renameText = selectedConversation.title
                            renameTarget = selectedConversation
                        }) { Text("Renomear") }
                        TextButton(onClick = { deleteTarget = selectedConversation }) { Text("Excluir") }
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(selectedConversation?.title ?: "PHONE AI PRO", maxLines = 1) },
                    navigationIcon = {
                        TextButton(onClick = { scope.launch { drawerState.open() } }) { Text("☰") }
                    },
                    actions = {
                        TextButton(onClick = {
                            voiceModeEnabled = !voiceModeEnabled
                            preferences.edit().putBoolean("voice_mode_enabled", voiceModeEnabled).apply()
                            if (!voiceModeEnabled) {
                                ttsEngine.stop()
                                speakPendingReply = false
                            }
                        }) { Text(if (voiceModeEnabled) "🔊 Voz ON" else "🔇 Voz OFF") }
                        TextButton(onClick = { settingsOpen = true }) { Text("Config") }
                        TextButton(onClick = {
                            scope.launch {
                                selectedId = store.createConversation().id
                                error = null
                            }
                        }) { Text("Nova") }
                    }
                )
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (messages.isEmpty() && !loading) {
                        item {
                            Text(
                                "Olá! Sou o PHONE AI PRO. Suas conversas ficam salvas neste aparelho.",
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                    items(messages, key = { it.id }) { message ->
                        val fromUser = message.role == "user"
                        Surface(
                            color = if (fromUser) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    if (fromUser) "Você" else "PHONE AI PRO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(message.content, style = MaterialTheme.typography.bodyLarge)
                                if (!fromUser) SpeakResponseButton(message.content)
                            }
                        }
                    }
                    if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceInputButton(onResult = { spoken -> input = (input + " " + spoken).trim() })
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it; error = null },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Pergunte qualquer coisa...") },
                        enabled = !loading,
                        maxLines = 4
                    )
                    Button(
                        enabled = !loading && input.isNotBlank() && selectedId != null,
                        onClick = {
                            val prompt = input.trim()
                            val conversationId = selectedId ?: return@Button
                            val taskResult = PhoneTaskEngine(appContext).parse(prompt)
                            when (taskResult) {
                                is TaskParseResult.Ready -> {
                                    pendingPhoneTask = taskResult
                                    return@Button
                                }
                                is TaskParseResult.Rejected -> {
                                    error = taskResult.reason
                                    return@Button
                                }
                                TaskParseResult.NotACommand -> Unit
                            }
                            input = ""
                            loading = true
                            error = null
                            scope.launch {
                                try {
                                    store.addMessage(conversationId, "user", prompt)
                                    val context = store.historyForApi(conversationId).dropLast(1)
                                    val reply = assistant.send(prompt, context, selectedProvider, apiBaseUrl)
                                    store.addMessage(conversationId, "assistant", reply)
                                    speakPendingReply = voiceModeEnabled
                                } catch (exception: Exception) {
                                    error = exception.message ?: "Não foi possível obter uma resposta."
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    ) { Text("Enviar") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    enabled = !loading && input.isNotBlank() && selectedId != null,
                    onClick = {
                        val prompt = input.trim()
                        input = ""
                        loading = true
                        error = null
                        scope.launch {
                            try {
                                val plan = assistant.planTask(
                                    prompt,
                                    selectedProvider,
                                    apiBaseUrl,
                                    screenContext = "",
                                    completedSteps = emptyList(),
                                    continuation = false
                                )
                                if (plan.isEmpty()) {
                                    error = "Não encontrei uma primeira ação segura para esse pedido."
                                    pendingAgentGoal = null
                                    completedAgentSteps = emptyList()
                                } else {
                                    pendingAgentGoal = prompt
                                    completedAgentSteps = emptyList()
                                    pendingAgentPlan = plan
                                }
                            } catch (exception: Exception) {
                                error = exception.message ?: "Não foi possível planejar a tarefa."
                            } finally {
                                loading = false
                            }
                        }
                    }
                ) { Text("Executar no celular") }
                }
            }
        }
    }
}
