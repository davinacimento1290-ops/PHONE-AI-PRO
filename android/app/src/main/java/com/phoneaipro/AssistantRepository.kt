package com.phoneaipro

import android.util.Base64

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
        .callTimeout(75, TimeUnit.SECONDS)
        // Railway may take longer to complete a cold TLS connection than a browser
        // request. Keep connect timeout separate from response processing time.
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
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

    suspend fun planTask(
        message: String,
        provider: String,
        apiBaseUrl: String,
        screenContext: String = "",
        completedSteps: List<String> = emptyList(),
        continuation: Boolean = false,
        screenImage: ByteArray? = null
    ): List<AgentAction> = withContext(Dispatchers.IO) {
        val base = apiBaseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://10.0.2.2")) {
            "Configure uma URL HTTPS válida da API nas configurações."
        }
        require(provider == "gemini" || provider == "openrouter") {
            "Provedor de IA inválido."
        }
        val completedJson = JSONArray()
        completedSteps.takeLast(15).forEach { completedJson.put(it.take(300)) }
        val json = JSONObject()
            .put("message", message.take(4000))
            .put("provider", provider)
            .put("screen_context", screenContext.take(10000))
            .put("completed_steps", completedJson)
            .put("continuation", continuation)
        if (screenImage != null) {
            require(screenImage.size <= 1_500_000) { "A captura visual excede o limite de envio." }
            json.put("screen_image_base64", Base64.encodeToString(screenImage, Base64.NO_WRAP))
        }
        val payload = json.toString()
        val request = Request.Builder().url("$base/v1/agent/plan")
             .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(raw).optString("detail") }.getOrNull()
                throw IllegalStateException(
                    detail?.takeIf { it.isNotBlank() }
                        ?: "Falha ao planejar tarefa (" + response.code + ")."
                )
            }
            val steps = JSONObject(raw).optJSONArray("steps") ?: JSONArray()
            require(steps.length() <= 1) {
                "O planejador retornou mais de uma ação; por segurança, nenhuma foi executada."
            }
            (0 until steps.length()).map { index ->
                val item = steps.getJSONObject(index)
                val action = item.optString("action")
                require(action in setOf("open_app", "go_home", "go_back", "tap", "type_text", "submit_search", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe")) {
                    "O plano contém uma ação não permitida."
                }
                val appName = item.optString("app_name").takeIf { it.isNotBlank() }
                val target = item.optString("target").takeIf { it.isNotBlank() }
                val text = item.optString("text").takeIf { it.isNotBlank() }
                val direction = item.optString("direction").takeIf { it.isNotBlank() }
                val elementIndex = item.optInt("element_index", -1).takeIf { it > 0 }
                val x1 = item.optInt("x1", -1).takeIf { it >= 0 }
                val y1 = item.optInt("y1", -1).takeIf { it >= 0 }
                val x2 = item.optInt("x2", -1).takeIf { it >= 0 }
                val y2 = item.optInt("y2", -1).takeIf { it >= 0 }
                val centerX = item.optInt("center_x", -1).takeIf { it >= 0 }
                val centerY = item.optInt("center_y", -1).takeIf { it >= 0 }
                val zoomIn = if (item.has("zoom_in")) item.optBoolean("zoom_in") else null
                val degrees = item.optInt("degrees", 0).takeIf { it != 0 }
                val durationMs = item.optLong("duration_ms", 350L)
                require(action != "tap" || target != null || elementIndex != null) {
                    "O plano não identificou o controle visível."
                }
                require(action != "type_text" || (target != null && text != null && text.length <= 200)) {
                    "O plano não identificou um campo de busca e texto curto."
                }
                require(action != "scroll" || direction in setOf("up", "down")) {
                    "O plano informou uma direção de rolagem inválida."
                }
                require(action != "swipe" || (x1 != null && y1 != null && x2 != null && y2 != null)) {
                    "O plano não informou as coordenadas do gesto."
                }
                require(action != "pinch" || (centerX != null && centerY != null && zoomIn != null)) {
                    "O plano não informou o centro e a direção do zoom."
                }
                require(action != "rotate" || (centerX != null && centerY != null && degrees != null)) {
                    "O plano não informou o centro e o ângulo da rotação."
                }
                require(action != "two_finger_swipe" || (x1 != null && y1 != null && x2 != null && y2 != null)) {
                    "O plano não informou as coordenadas do gesto de dois dedos."
                }
                AgentAction(
                    action = action,
                    appName = appName,
                    reason = item.optString("reason").take(120),
                    target = target,
                    text = text,
                    direction = direction,
                    elementIndex = elementIndex,
                    x1 = x1, y1 = y1, x2 = x2, y2 = y2,
                    centerX = centerX, centerY = centerY, zoomIn = zoomIn,
                    degrees = degrees, durationMs = durationMs
                )
            }
        }
    }

}

data class AgentAction(
    val action: String,
    val appName: String?,
    val reason: String,
    val target: String? = null,
    val text: String? = null,
    val direction: String? = null,
    val elementIndex: Int? = null,
    val x1: Int? = null,
    val y1: Int? = null,
    val x2: Int? = null,
    val y2: Int? = null,
    val centerX: Int? = null,
    val centerY: Int? = null,
    val zoomIn: Boolean? = null,
    val degrees: Int? = null,
    val durationMs: Long = 350L
)
