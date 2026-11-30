package com.phoneaipro

import com.phoneaipro.data.MessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AssistantRepository {
    private val client = OkHttpClient.Builder()
        .callTimeout(50, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun send(
        message: String,
        history: List<MessageEntity>,
        provider: String,
        apiBaseUrl: String
    ): String = withContext(Dispatchers.IO) {
        val base = apiBaseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://10.0.2.2")) {
            "Configure uma URL HTTPS válida da API nas configurações."
        }
        require(provider == "gemini" || provider == "openrouter") {
            "Provedor de IA inválido."
        }

        val historyJson = JSONArray()
        history.takeLast(20).forEach { item ->
            if (item.role == "user" || item.role == "assistant") {
                historyJson.put(JSONObject().put("role", item.role).put("content", item.content.take(12000)))
            }
        }
        val json = JSONObject()
            .put("message", message)
            .put("history", historyJson)
            .put("provider", provider)
            .toString()
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url("$base/v1/assistant/message").post(body).build()

        client.newCall(request).execute().use { result ->
            val raw = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "Falha na API (" + result.code + ").")
            }
            JSONObject(raw).optString("reply").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("A API retornou uma resposta vazia.")
        }
    }
}
