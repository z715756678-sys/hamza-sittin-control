package app.hz.hamza

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GeminiAction(
    val type: String,
    val packageName: String? = null,
    val text: String? = null,
    val x: Int? = null,
    val y: Int? = null,
)

data class GeminiResponse(
    val spoken: String,
    val actions: List<GeminiAction>,
)

class GeminiClient(private val key: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun test(): Boolean {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put(
                "parts", JSONArray().put(JSONObject().put("text", "Reply with the Arabic word ناجح only.")),
            )))
        val response = request(body)
        return response.isNotBlank()
    }

    fun decide(userText: String, screenContext: String): GeminiResponse {
        val prompt = """
            أنت HZ، مساعد صوتي عربي يعمل مباشرة على هاتف Android للمستخدم حمزه ستين.
            افهم الكلام التفصيلي، نفّذ طلبه بخطوات واضحة، ولا تنفذ أمرًا خطيرًا أو يتطلب موافقة دون سؤال.
            أجب بصيغة JSON فقط بدون markdown أو شرح خارج JSON.
            الشكل:
            {"spoken":"رد عربي مناسب وقصير","actions":[{"type":"open_app","package":"com.example.app"},{"type":"click_text","text":"الإعدادات"},{"type":"set_text","text":"النص المراد"},{"type":"scroll_down"},{"type":"scroll_up"},{"type":"back"},{"type":"home"},{"type":"tap","x":540,"y":1200},{"type":"wait","text":"1200"}]}
            الأنواع المسموحة فقط: open_app, click_text, set_text, scroll_down, scroll_up, back, home, tap, wait.
            افتح التطبيقات بالحزمة المعروفة قدر الإمكان.
            إذا كان الطلب يحتاج معلومات أكثر، ضع سؤالك في spoken ولا أضف actions.
            لا تخترع وجود زر أو نص غير موجود في شاشة المستخدم.
            النص المرئي الحالي:
            $screenContext
            أمر المستخدم:
            $userText
        """.trimIndent()

        val body = JSONObject()
            .put("generationConfig", JSONObject()
                .put("temperature", 0.2)
                .put("responseMimeType", "application/json"))
            .put("contents", JSONArray().put(JSONObject().put(
                "parts", JSONArray().put(JSONObject().put("text", prompt)),
            )))

        val raw = request(body)
        if (raw.isBlank()) throw IllegalStateException("empty")
        val json = runCatching {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            JSONObject(if (start >= 0 && end > start) raw.substring(start, end + 1) else raw)
        }.getOrElse { JSONObject().put("spoken", "لم أفهم الاستجابة، حدّد الأمر مجددًا.") }

        val actions = mutableListOf<GeminiAction>()
        json.optJSONArray("actions")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val type = item.optString("type").trim()
                if (type.isNotBlank()) actions += GeminiAction(
                    type = type,
                    packageName = item.optString("package").takeIf { it.isNotBlank() },
                    text = item.optString("text").takeIf { it.isNotBlank() },
                    x = item.optInt("x").takeIf { item.has("x") },
                    y = item.optInt("y").takeIf { item.has("y") },
                )
            }
        }
        return GeminiResponse(
            spoken = json.optString("spoken").ifBlank { "جاهز." },
            actions = actions,
        )
    }

    private fun request(body: JSONObject): String {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$key")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val code = response.code
                throw IllegalArgumentException("HTTP $code")
            }
            val root = JSONObject(text)
            val candidates = root.optJSONArray("candidates")
            val first = candidates?.optJSONObject(0)
            val content = first?.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            if (parts == null || parts.length() == 0) return ""
            return parts.optJSONObject(0)?.optString("text").orEmpty()
        }
    }
}
