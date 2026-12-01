package com.phoneaipro

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale

@Composable
fun VoiceInputButton(onResult: (String) -> Unit) {
    val context = LocalContext.current
    var listening by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    val startListening = {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            status = "Reconhecimento de voz indisponível neste aparelho."
        } else {
            runCatching {
                val engine = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = engine
                engine.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { listening = true; status = "Ouvindo…" }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { listening = false }
                    override fun onError(error: Int) {
                        listening = false
                        status = "Não foi possível reconhecer a fala. Tente novamente."
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!text.isNullOrBlank()) { onResult(text); status = null }
                        else status = "Nenhuma fala reconhecida."
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                engine.startListening(intent)
            }.onFailure {
                listening = false
                status = "Não foi possível iniciar o microfone."
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else status = "Permissão do microfone negada."
    }

    DisposableEffect(Unit) {
        onDispose {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        }
    }

    TextButton(onClick = {
        status = null
        if (listening) {
            recognizer?.stopListening()
            listening = false
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }) { Text(if (listening) "Parar" else "🎙") }
    status?.let { Text(it) }
}

@Composable
fun SpeakResponseButton(text: String) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    val engine = remember {
        TextToSpeech(context) { result -> ready = result == TextToSpeech.SUCCESS }
    }
    DisposableEffect(engine) {
        onDispose { engine.stop(); engine.shutdown() }
    }
    TextButton(onClick = {
        if (ready) {
            engine.language = Locale.forLanguageTag("pt-BR")
            engine.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "phone-ai-response")
        }
    }, enabled = ready) { Text("🔊 Ouvir") }
}
