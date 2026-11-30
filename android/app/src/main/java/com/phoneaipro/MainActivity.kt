package com.phoneaipro

import android.os.Bundle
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class ChatMessage(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PhoneAIChat() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneAIChat() {
    val repository = remember { AssistantRepository() }
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = { TopAppBar(title = { Text("PHONE AI PRO") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (messages.isEmpty()) item { Text("Olá! Envie uma mensagem para começar. A IA precisa estar configurada no servidor.") }
                items(messages) { message ->
                    Surface(
                        color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
                    ) { Text(message.text, Modifier.padding(14.dp)) }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it; error = null }, modifier = Modifier.weight(1f),
                    placeholder = { Text("Digite sua mensagem...") }, enabled = !loading, maxLines = 4
                )
                Button(enabled = !loading && input.isNotBlank(), onClick = {
                    val prompt = input.trim()
                    input = ""
                    messages.add(ChatMessage(prompt, true))
                    loading = true
                    error = null
                    scope.launch {
                        try { messages.add(ChatMessage(repository.send(prompt), false)) }
                        catch (e: Exception) { error = e.message ?: "Não foi possível enviar a mensagem." }
                        finally { loading = false }
                    }
                }) { Text("Enviar") }
            }
        }
    }
}
