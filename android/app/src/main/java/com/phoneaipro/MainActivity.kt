package com.phoneaipro

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.phoneaipro.data.ChatStore
import com.phoneaipro.data.ConversationEntity
import com.phoneaipro.data.PhoneAiDatabase
import com.phoneaipro.AgentAction
import com.phoneaipro.agent.AgentRunRequest
import com.phoneaipro.agent.AgentRunStatus
import com.phoneaipro.agent.PhoneAgentRuntime
import com.phoneaipro.phoneuse.FloatingAssistantService
import com.phoneaipro.phoneuse.PhoneTaskEngine
import com.phoneaipro.phoneuse.PhoneUseAccessibilityService
import com.phoneaipro.phoneuse.TaskParseResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private data class PendingAgentApproval(
    val action: AgentAction,
    val stepNumber: Int,
    val completion: CompletableDeferred<Boolean>
)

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
        setContent {
            val preferences = remember {
                getSharedPreferences("phone_ai_pro_settings", Context.MODE_PRIVATE)
            }
            var darkMode by remember { mutableStateOf(true) }
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFB7F36B),
                    onPrimary = Color(0xFF11170B),
                    secondary = Color(0xFF83D7C2),
                    background = Color(0xFF07090B),
                    surface = Color(0xFF101317),
                    surfaceVariant = Color(0xFF1A1F24),
                    onBackground = Color(0xFFF2F4F5),
                    onSurface = Color(0xFFF2F4F5),
                    onSurfaceVariant = Color(0xFFADB5BD),
                    outline = Color(0xFF333B43),
                    error = Color(0xFFFF6B6B)
                )
            ) {
                PhoneAIChat(
                    store = store,
                    darkMode = darkMode,
                    onDarkModeChange = { enabled ->
                        darkMode = enabled
                        preferences.edit().putBoolean("dark_mode", enabled).apply()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        if (::database.isInitialized) database.close()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneAIChat(
    store: ChatStore,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit
) {
    val assistant = remember { AssistantRepository() }
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current
    val preferences = remember { appContext.getSharedPreferences("phone_ai_pro_settings", Context.MODE_PRIVATE) }
    var selectedProvider by remember { mutableStateOf(preferences.getString("provider", "openrouter") ?: "openrouter") }
    var apiBaseUrl by remember { mutableStateOf(preferences.getString("api_base_url", BuildConfig.API_BASE_URL).orEmpty()) }
    var shareScreenWithModel by remember { mutableStateOf(preferences.getBoolean("share_screen_with_model", true)) }
    var postActionWaitSeconds by remember {
        mutableStateOf(preferences.getInt("post_action_wait_seconds", 3).coerceIn(0, 30))
    }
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
    var pendingAgentApproval by remember { mutableStateOf<PendingAgentApproval?>(null) }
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


    if (pendingAgentApproval != null) {
        val approval = pendingAgentApproval
        val action = approval?.action
        AlertDialog(
            onDismissRequest = {
                pendingAgentApproval = null
                approval?.completion?.complete(false)
            },
            title = { Text("Autorizar tarefa no celular") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Confira esta etapa antes da execução — etapa ${approval?.stepNumber ?: 0}. A IA aguardará sua autorização antes de cada ação:")
                    Text(action?.reason.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    action?.appName?.let { Text("Aplicativo: $it") }
                    action?.target?.let { Text("Controle/campo: $it") }
                    action?.elementIndex?.let { Text("Elemento visual identificado: [$it]") }
                    action?.text?.let { Text("Texto que será digitado: $it") }
                    action?.direction?.let { Text("Direção: $it") }
                    Text(
                        "A autorização vale somente para esta tarefa. Enviar, publicar, comprar, pagar, excluir, alterar segurança, telas financeiras e permissões do Android continuam bloqueados.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingAgentApproval = null
                    approval?.completion?.complete(true)
                }) { Text("Aprovar e executar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingAgentApproval = null
                    approval?.completion?.complete(false)
                }) { Text("Recusar") }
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
                    Text(
                        "Tema noturno premium • preto profundo com detalhes em verde-lima.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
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
                        "A IA pode abrir apps não financeiros, ler a tela, localizar controles e executar ações permitidas. Cada etapa exige sua confirmação antes de tocar ou alterar a tela. Senhas, envios, publicações, compras, exclusões e telas financeiras continuam protegidos.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Permitir que a IA veja a tela")
                            Text(
                                "Ative para enviar uma captura visual da tela atual ao modelo selecionado durante tarefas. A captura só é tentada em apps externos verificáveis e não financeiros; telas protegidas, senhas e apps financeiros não são capturados. Se a captura falhar, a IA continua apenas com os textos de acessibilidade. Desative quando não quiser compartilhar imagens.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = shareScreenWithModel,
                            onCheckedChange = { shareScreenWithModel = it }
                        )
                    }
                    HorizontalDivider()
                    Text("Tempo de espera após cada ação", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$postActionWaitSeconds segundo(s) antes de reler e analisar a tela",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = postActionWaitSeconds.toFloat(),
                        onValueChange = { postActionWaitSeconds = it.toInt().coerceIn(0, 30) },
                        valueRange = 0f..30f,
                        steps = 29
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("0 s", style = MaterialTheme.typography.labelSmall)
                        Text("15 s", style = MaterialTheme.typography.labelSmall)
                        Text("30 s", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        "O valor é aplicado imediatamente nas próximas etapas da tarefa. 3 segundos é o padrão.",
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
                        .putBoolean("share_screen_with_model", shareScreenWithModel)
                        .putInt("post_action_wait_seconds", postActionWaitSeconds)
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
            containerColor = Color(0xFF07090B),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFF0D1013),
                        titleContentColor = Color(0xFFF4F6F7),
                        navigationIconContentColor = Color(0xFFB7F36B),
                        actionIconContentColor = Color(0xFFB7F36B)
                    ),
                    title = {
                        Column {
                            Text("PHONE AI PRO", style = MaterialTheme.typography.titleMedium)
                            Text(
                                selectedConversation?.title ?: "Assistente pessoal",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9AA4AD),
                                maxLines = 1
                            )
                        }
                    },
                    navigationIcon = {
                        TextButton(onClick = { scope.launch { drawerState.open() } }) { Text("☰") }
                    },
                    actions = {
                        TextButton(onClick = {
                            if (!FloatingAssistantService.openChat(appContext)) {
                                error = "Ative a permissão Exibir sobre outros apps para abrir o chat flutuante."
                                appContext.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${appContext.packageName}")))
                            }
                        }) { Text("Chat flutuante") }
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
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (messages.isEmpty() && !loading) {
                        item {
                            Surface(
                                color = Color(0xFF11161A),
                                shape = RoundedCornerShape(22.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF293139))
                            ) {
                                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("PHONE AI PRO", color = Color(0xFFB7F36B), style = MaterialTheme.typography.labelLarge)
                                    Text("Seu celular. Sua IA. Seus comandos.", style = MaterialTheme.typography.titleLarge, color = Color(0xFFF4F6F7))
                                    Text("Descreva o que deseja fazer e acompanhe cada etapa antes da execução.", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF9AA4AD))
                                }
                            }
                        }
                    }
                    items(messages, key = { it.id }) { message ->
                        val fromUser = message.role == "user"
                        Surface(
                            color = if (fromUser) Color(0xFFB7F36B) else Color(0xFF14191E),
                            contentColor = if (fromUser) Color(0xFF11170B) else Color(0xFFF0F3F5),
                            shape = RoundedCornerShape(
                                topStart = 20.dp,
                                topEnd = 20.dp,
                                bottomEnd = if (fromUser) 7.dp else 20.dp,
                                bottomStart = if (fromUser) 20.dp else 7.dp
                            ),
                            border = if (fromUser) null else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF252D34)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    if (fromUser) "Você" else "PHONE AI PRO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (fromUser) Color(0xFF344321) else Color(0xFF9AA4AD)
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
                        placeholder = { Text("Diga o que deseja executar…") },
                        enabled = !loading,
                        maxLines = 4,
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFB7F36B),
                            unfocusedBorderColor = Color(0xFF343D45),
                            focusedContainerColor = Color(0xFF111519),
                            unfocusedContainerColor = Color(0xFF111519),
                            cursorColor = Color(0xFFB7F36B)
                        )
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
                    ,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFB7F36B),
                            contentColor = Color(0xFF11170B)
                        )
                    ) { Text("Enviar") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    enabled = !loading && input.isNotBlank() && selectedId != null,
                    onClick = {
                        val prompt = input.trim()
                        val conversationId = selectedId ?: return@TextButton
                        input = ""
                        loading = true
                        error = null
                        scope.launch {
                            var overlayStarted = false
                            try {
                                store.addMessage(conversationId, "user", prompt)
                                overlayStarted = FloatingAssistantService.beginTask(
                                    appContext, "Preparando tarefa"
                                )
                                if (!overlayStarted) {
                                    error = "Permita Exibir sobre outros apps para acompanhar e interromper a tarefa."
                                    return@launch
                                }

                                val runtime = PhoneAgentRuntime.create(
                                    context = appContext,
                                    repository = assistant,
                                    provider = { selectedProvider },
                                    apiBaseUrl = { apiBaseUrl },
                                    requestApproval = { action, stepNumber ->
                                        val preview = buildString {
                                            append("ETAPA $stepNumber • ")
                                            append(action.reason.take(90))
                                            action.appName?.let { append(" • App: $it") }
                                            action.target?.let { append(" • Alvo: $it") }
                                            action.elementIndex?.let { append(" • Elemento: [$it]") }
                                            action.text?.let { append(" • Texto: $it") }
                                            action.direction?.let { append(" • Direção: $it") }
                                        }
                                        FloatingAssistantService.requestStepApproval(appContext, preview)
                                    },
                                    shareScreenWithModel = { shareScreenWithModel },
                                    onProgress = { status -> FloatingAssistantService.updateStatus(appContext, status) }
                                )
                                val result = runtime.run(AgentRunRequest(prompt))
                                val response = "Status: ${result.status}\n${result.message}"
                                FloatingAssistantService.updateStatus(appContext, "${result.status}: ${result.message}")
                                store.addMessage(conversationId, "assistant", response)
                                error = if (result.status == AgentRunStatus.COMPLETED) null else result.message
                            } catch (exception: Exception) {
                                error = exception.message ?: "Não foi possível executar a tarefa no Android."
                                if (overlayStarted) FloatingAssistantService.updateStatus(appContext, "Falha: ${error.orEmpty()}")
                            } finally {
                                pendingAgentApproval?.completion?.complete(false)
                                pendingAgentApproval = null
                                if (overlayStarted) FloatingAssistantService.updateStatus(appContext, "Tarefa encerrada • toque em Parar para fechar")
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
