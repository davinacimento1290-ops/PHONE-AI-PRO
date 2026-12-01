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

    suspend fun planTask(message: String, provider: String, apiBaseUrl: String): List<AgentAction> =
        withContext(Dispatchers.IO) {
            val base = apiBaseUrl.trim().trimEnd('/')
            require(base.startsWith("https://") || base.startsWith("http://10.0.2.2")) {
                "Configure uma URL HTTPS válida da API nas configurações."
            }
            require(provider == "gemini" || provider == "openrouter") { "Provedor de IA inválido." }
            val json = JSONObject().put("message", message.take(4000)).put("provider", provider).toString()
            val request = Request.Builder().url("$base/v1/agent/plan")
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                    throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "Falha ao planejar tarefa (" + response.code + ").")
                }
                val steps = JSONObject(raw).optJSONArray("steps") ?: JSONArray()
                require(steps.length() in 1..5) { "A IA não encontrou uma sequência segura de ações para esse pedido." }
                (0 until steps.length()).map { index ->
                    val item = steps.getJSONObject(index)
                    val action = item.optString("action")
                    require(action in setOf("open_app", "go_home", "go_back")) { "O plano contém uma ação não permitida." }
                    val appName = item.optString("app_name").takeIf { it.isNotBlank() }
                    require(action != "open_app" || appName != null) { "O plano não informou qual aplicativo abrir." }
                    AgentAction(action, appName, item.optString("reason").take(120))
                }
            }
        }

}

data class AgentAction(val action: String, val appName: String?, val reason: String)
