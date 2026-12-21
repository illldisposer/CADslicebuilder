package ru.ytkab0bp.slicebeam.ai

import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.HttpURLConnection
import java.net.URL

/** Google Gemini over its REST interface, tolerant to retired models and changed options. */
object CadiGemini {
    class Result(val text: String, val sources: List<String>)
    class ApiError(val code: Int, message: String) : Exception(message)

    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/"
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var thinking = true
    @Volatile private var replacement: String? = null
    @Volatile private var replacementFor: String? = null

    fun cancel() { val c = connection; if (c != null) Thread { runCatching { c.disconnect() } }.start() }

    private fun model(): String = AiSettings.geminiModel.let { if (replacementFor == it) replacement ?: it else it }

    fun chat(system: String, turns: List<AiBrain.Turn>, search: Boolean = false, emit: (String) -> Boolean): Result {
        var waited = false
        while (true) {
            try {
                return request(model(), system, turns, search, emit)
            } catch (e: ApiError) {
                val m = e.message.orEmpty()
                when {
                    e.code == 400 && thinking && m.contains("think", true) -> thinking = false
                    e.code == 404 && replacementFor != AiSettings.geminiModel -> {
                        replacement = pick(models()) ?: throw friendly(e)
                        replacementFor = AiSettings.geminiModel
                    }
                    (e.code == 503 || e.code == 500) && !waited -> { waited = true; Thread.sleep(2500) }
                    else -> throw friendly(e)
                }
            }
        }
    }

    private fun friendly(e: ApiError): ApiError {
        val m = e.message.orEmpty()
        return ApiError(e.code, when {
            m.contains("API key", true) || e.code == 401 -> "Der Gemini-Schlüssel wird nicht angenommen. Prüf ihn bitte im Reiter „Einstellungen“."
            e.code == 403 -> "Dieser Gemini-Schlüssel darf das Modell nicht benutzen."
            e.code == 429 -> "Das Gratis-Kontingent bei Gemini ist gerade aufgebraucht. Warte kurz oder nimm im Reiter „Modell“ ein Offline-Modell."
            e.code >= 500 -> "Gemini ist gerade überlastet. Versuch es gleich nochmal."
            e.code == 404 -> "Das Gemini-Modell „${AiSettings.geminiModel}“ gibt es nicht mehr. Wähle im Reiter „Einstellungen“ ein anderes."
            else -> "Gemini meldet Fehler ${e.code}: " + m.take(140)
        })
    }

    /** Models this key can use, newest first. Blocking. */
    fun models(): List<String> {
        val c = open("models?pageSize=200")
        try {
            if (c.responseCode !in 200..299) throw friendly(error(c))
            return JsonParser.parseString(c.inputStream.bufferedReader().readText()).asJsonObject.getAsJsonArray("models")
                .map { it.asJsonObject }
                .filter { m -> m.getAsJsonArray("supportedGenerationMethods")?.any { it.asString == "generateContent" } == true }
                .map { it["name"].asString.removePrefix("models/") }
                .filter { it.startsWith("gemini-") && !Regex("image|tts|audio|live|embedding|preview|robotics|computer|latest|-\\d{3}$").containsMatchIn(it) }
                .distinct().sortedWith(compareByDescending<String> { version(it) }.thenBy { it })
        } finally { c.disconnect() }
    }

    private fun version(name: String) = Regex("""gemini-(\d+(?:\.\d+)?)""").find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    private fun pick(all: List<String>) = all.firstOrNull { it.endsWith("-flash") } ?: all.firstOrNull { it.contains("flash") } ?: all.firstOrNull()

    private fun open(path: String): HttpURLConnection = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 120_000
        setRequestProperty("x-goog-api-key", AiSettings.geminiKey)
    }

    private fun error(c: HttpURLConnection): ApiError {
        val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
        val text = runCatching { JsonParser.parseString(body).asJsonObject.getAsJsonObject("error")["message"].asString }.getOrNull() ?: body.take(200)
        return ApiError(c.responseCode, text)
    }

    private fun obj(vararg p: Pair<String, Any>) = JsonObject().apply {
        for ((k, v) in p) when (v) {
            is String -> addProperty(k, v)
            is Number -> addProperty(k, v)
            is JsonObject -> add(k, v)
            is JsonArray -> add(k, v)
        }
    }

    private fun arr(items: List<JsonObject>) = JsonArray().apply { items.forEach { add(it) } }

    private fun request(model: String, system: String, turns: List<AiBrain.Turn>, search: Boolean, emit: (String) -> Boolean): Result {
        val body = obj(
            "systemInstruction" to obj("parts" to arr(listOf(obj("text" to system)))),
            "contents" to arr(turns.map { t ->
                val parts = ArrayList<JsonObject>()
                t.jpeg?.let { parts += obj("inlineData" to obj("mimeType" to "image/jpeg", "data" to Base64.encodeToString(it, Base64.NO_WRAP))) }
                parts += obj("text" to t.text)
                obj("role" to (if (t.fromUser) "user" else "model"), "parts" to arr(parts))
            }),
        )
        val config = obj("maxOutputTokens" to 16384)
        if (thinking) config.add("thinkingConfig", obj("thinkingLevel" to (if (search) "low" else "medium")))
        body.add("generationConfig", config)
        if (search) body.add("tools", arr(listOf(obj("google_search" to JsonObject()))))

        val c = open("models/$model:streamGenerateContent?alt=sse")
        connection = c
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw error(c)
            val out = StringBuilder()
            val sources = LinkedHashSet<String>()
            var blocked: String? = null
            c.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val json = runCatching { JsonParser.parseString(line.substring(5).trim()).asJsonObject }.getOrNull() ?: continue
                    val candidate = json.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject
                    if (candidate == null) { json.getAsJsonObject("promptFeedback")?.get("blockReason")?.let { blocked = it.asString }; continue }
                    candidate.getAsJsonObject("groundingMetadata")?.getAsJsonArray("groundingChunks")?.forEach { g ->
                        g.asJsonObject.getAsJsonObject("web")?.get("title")?.asString?.let { sources += it }
                    }
                    for (p in candidate.getAsJsonObject("content")?.getAsJsonArray("parts") ?: continue) {
                        val o = p.asJsonObject
                        if (o["thought"]?.asBoolean == true) continue
                        val t = o["text"]?.asString ?: continue
                        out.append(t)
                        if (!emit(t)) return Result(out.toString(), sources.toList())
                    }
                }
            }
            if (out.isBlank()) throw ApiError(200, if (blocked != null) "Gemini hat die Anfrage abgelehnt ($blocked)." else "Gemini hat leer geantwortet. Versuch es bitte nochmal.")
            return Result(out.toString(), sources.toList())
        } finally {
            connection = null
            c.disconnect()
        }
    }
}
