package ru.ytkab0bp.slicebeam.ai

import com.google.gson.JsonParser
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Looks up facts Cadi does not know: Google Search through Gemini when the key allows it,
 * otherwise the built-in parts list, Wikipedia and DuckDuckGo's answer service.
 */
object AiResearch {
    class Result(val text: String, val sources: List<String>)

    /** Google Search is not part of every Gemini plan; remember a refusal for this session. */
    @Volatile private var googleRefused = false

    fun run(query: String): Result {
        val out = StringBuilder(); val sources = LinkedHashSet<String>()
        val parts = AiKnowledge.matchParts(query)
        if (parts.isNotEmpty()) { out.append("Teileliste der App: ").append(parts.joinToString("; ")).append('\n'); sources += "Teileliste der App" }
        if (AiSettings.engine == AiSettings.ENGINE_OFFLINE) {
            if (out.isEmpty()) out.append("Nichts gefunden. Der Nutzer hat „Offline“ eingestellt, deshalb keine Internetsuche. Frage nach den Maßen.")
            return Result(out.toString(), sources.toList())
        }
        if (AiBrain.hasOnline() && !googleRefused) {
            try {
                val r = CadiGemini.chat(
                    "Du recherchierst Fakten für 3D-Druck-Konstruktionen. Nutze die Google-Suche. Antworte knapp auf Deutsch mit konkreten Maßen in mm und nenne je Angabe die Quelle. Markiere Unsicheres.",
                    listOf(AiBrain.Turn(true, query)), search = true) { true }
                if (r.sources.isNotEmpty()) {
                    out.append(r.text.take(3500))
                    return Result(out.toString(), sources.toList() + r.sources.take(4))
                }
            } catch (e: Exception) {
                val code = (e as? CadiGemini.ApiError)?.code ?: 0
                if (code in 400..499) googleRefused = true
            }
        }
        var reached = false
        runCatching { wikipedia(query, "de") }.onSuccess { reached = true; for ((title, text) in it) { out.append("Wikipedia, ").append(title).append(": ").append(text).append('\n'); sources += "Wikipedia: $title" } }
        runCatching { duck(query) }.onSuccess { reached = true; if (it != null) { out.append(it.first).append('\n'); sources += it.second } }
        if (sources.isEmpty()) runCatching { wikipedia(query, "en") }.onSuccess { for ((title, text) in it) { out.append("Wikipedia (en), ").append(title).append(": ").append(text).append('\n'); sources += "Wikipedia: $title" } }
        if (out.isEmpty()) out.append(if (reached) "Nichts Brauchbares gefunden. Sage das ehrlich und frage nach den Maßen." else "Keine Internetverbindung. Sage das ehrlich und frage nach den Maßen.")
        return Result(out.toString().take(6000), sources.toList())
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "CADslicebuilder/1.5 (https://github.com/illldisposer/CADslicebuilder)")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun wikipedia(query: String, lang: String): List<Pair<String, String>> {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=3&gsrsearch=" + enc(query) +
            "&prop=extracts&explaintext=1&exintro=1&exlimit=3"
        val pages = JsonParser.parseString(get(url)).asJsonObject.getAsJsonObject("query")?.getAsJsonObject("pages") ?: return emptyList()
        return pages.entrySet().map { it.value.asJsonObject }.sortedBy { it["index"]?.asInt ?: 9 }
            .mapNotNull { p -> p["extract"]?.asString?.trim()?.takeIf { it.length > 40 }?.let { p["title"].asString to it.replace(Regex("""\s+"""), " ").take(1100) } }
    }

    private fun duck(query: String): Pair<String, String>? {
        val o = JsonParser.parseString(get("https://api.duckduckgo.com/?format=json&no_html=1&skip_disambig=1&q=" + enc(query))).asJsonObject
        val text = o["AbstractText"]?.asString.orEmpty().ifBlank { o["Answer"]?.takeIf { it.isJsonPrimitive }?.asString.orEmpty() }
        return if (text.isBlank()) null else text.take(900) to (o["AbstractSource"]?.asString?.ifBlank { null } ?: "DuckDuckGo")
    }
}
