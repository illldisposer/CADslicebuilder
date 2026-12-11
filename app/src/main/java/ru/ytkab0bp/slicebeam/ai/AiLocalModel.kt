package ru.ytkab0bp.slicebeam.ai

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.illldisposer.llama.LlamaEngine
import ru.ytkab0bp.slicebeam.utils.Prefs
import java.net.HttpURLConnection
import java.net.URL

/** Cadi settings (engine, model parameters, online key). */
object AiSettings {
    const val ENGINE_AUTO = "auto"
    const val ENGINE_OFFLINE = "offline"
    const val ENGINE_ONLINE = "online"

    private fun p() = Prefs.getPrefs()
    var engine: String
        get() = p()?.getString("cadi_engine", ENGINE_AUTO) ?: ENGINE_AUTO
        set(v) { p()?.edit()?.putString("cadi_engine", v)?.apply() }
    var contextSize: Int
        get() = p()?.getInt("cadi_ctx", 4096) ?: 4096
        set(v) { p()?.edit()?.putInt("cadi_ctx", v)?.apply(); AiBrain.releaseLocal() }
    var threads: Int
        get() = p()?.getInt("cadi_threads", defaultThreads()) ?: defaultThreads()
        set(v) { p()?.edit()?.putInt("cadi_threads", v)?.apply(); AiBrain.releaseLocal() }
    var temperature: Float
        get() = p()?.getFloat("cadi_temp", 0.4f) ?: 0.4f
        set(v) { p()?.edit()?.putFloat("cadi_temp", v)?.apply() }
    var maxTokens: Int
        get() = p()?.getInt("cadi_max_tokens", 384) ?: 384
        set(v) { p()?.edit()?.putInt("cadi_max_tokens", v)?.apply() }
    var geminiKey: String
        get() = p()?.getString("cadi_gemini_key", "") ?: ""
        set(v) { p()?.edit()?.putString("cadi_gemini_key", v.trim())?.apply() }
    var geminiModel: String
        get() = p()?.getString("cadi_gemini_model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        set(v) { p()?.edit()?.putString("cadi_gemini_model", v.trim().ifBlank { "gemini-2.5-flash" })?.apply() }

    fun defaultThreads() = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6)
}

/**
 * CADslicebuilder / Cadi brain: local GGUF model via llama.cpp, or Google Gemini online.
 * Streams the spoken part (SAY lines) word by word through onPartial.
 */
object AiBrain {
    @Volatile private var engine: LlamaEngine? = null
    private val lock = Any()

    fun hasOnline() = AiSettings.geminiKey.isNotBlank()

    /** Whether any engine can answer right now. */
    fun isReady(context: Context): Boolean = when (AiSettings.engine) {
        AiSettings.ENGINE_ONLINE -> hasOnline()
        AiSettings.ENGINE_OFFLINE -> AiModels.active(context) != null
        else -> hasOnline() || AiModels.active(context) != null
    }

    fun engineLabel(context: Context): String {
        val local = AiModels.active(context)?.name
        return when (AiSettings.engine) {
            AiSettings.ENGINE_ONLINE -> "Gemini (online)"
            AiSettings.ENGINE_OFFLINE -> local ?: "kein Modell"
            else -> if (hasOnline()) "Gemini, sonst ${local ?: "–"}" else local ?: "kein Modell"
        }
    }

    fun releaseLocal() = synchronized(lock) {
        runCatching { engine?.close() }
        engine = null
    }

    fun stop() { engine?.stop() }

    private fun local(context: Context): LlamaEngine = synchronized(lock) {
        val file = AiModels.active(context) ?: throw IllegalStateException("Kein Offline-Modell gewählt – Reiter „Modell“.")
        engine?.takeIf { it.path == file.absolutePath }?.let { return it }
        runCatching { engine?.close() }
        engine = null
        LlamaEngine.load(file.absolutePath, AiSettings.contextSize, AiSettings.threads).also { engine = it }
    }

    private fun knowledge(request: String) = buildString {
        val places = AiKnowledge.matchPlaces(request, 6)
        if (places.isNotEmpty()) {
            append("Fundorte passender Einstellungen in der App:\n")
            places.forEach { append("- ").append(AiKnowledge.placeText(it)).append('\n') }
        }
        val defects = AiKnowledge.matchDefects(request)
        if (defects.isNotEmpty()) {
            append("Wissen zu Druckfehlern:\n")
            defects.forEach { append("- ").append(it.name).append(": ").append(it.advice).append('\n') }
        }
    }

    /** Blocking. onPartial receives the spoken text so far. */
    fun interpret(
        context: Context,
        request: String,
        history: List<Pair<String, String>>,
        scene: String = "",
        onPartial: (String) -> Unit,
    ): List<AiCommand> {
        val system = SYSTEM_PROMPT + (if (scene.isNotEmpty()) "\nAktueller Stand: $scene" else "") +
            knowledge(request).let { if (it.isEmpty()) "" else "\n$it" }
        val raw = StringBuilder()
        val emit: (String) -> Boolean = { piece -> raw.append(piece); onPartial(spoken(raw.toString())); true }
        val useOnline = when (AiSettings.engine) {
            AiSettings.ENGINE_ONLINE -> true
            AiSettings.ENGINE_OFFLINE -> false
            else -> hasOnline()
        }
        val answer = if (useOnline) {
            try {
                gemini(system, history.takeLast(6), request.trim(), emit)
            } catch (e: Exception) {
                if (AiSettings.engine == AiSettings.ENGINE_AUTO && AiModels.active(context) != null) {
                    raw.setLength(0)
                    localAnswer(context, system, history, request, emit)
                } else throw e
            }
        } else localAnswer(context, system, history, request, emit)
        return AiCommandDsl.parse(stripThink(answer))
    }

    private fun localAnswer(context: Context, system: String, history: List<Pair<String, String>>, request: String, emit: (String) -> Boolean): String {
        val llm = local(context)
        val roles = ArrayList<String>()
        val texts = ArrayList<String>()
        roles += "system"; texts += "$system\n/no_think"
        for ((u, a) in history.takeLast(4)) { roles += "user"; texts += u; roles += "assistant"; texts += a }
        roles += "user"; texts += request.trim()
        var prompt = llm.format(roles.toTypedArray(), texts.toTypedArray())
        // Qwen3-style thinking off: start the answer with an empty think block.
        if (prompt.contains("<|im_start|>assistant") && prompt.endsWith("<|im_start|>assistant\n")) prompt += "<think>\n\n</think>\n\n"
        return llm.generate(prompt, AiSettings.maxTokens, AiSettings.temperature) { emit(it) }
    }

    private fun gemini(system: String, history: List<Pair<String, String>>, request: String, emit: (String) -> Boolean): String {
        val body = JsonObject()
        body.add("systemInstruction", JsonObject().apply { add("parts", JsonArray().apply { add(JsonObject().apply { addProperty("text", system) }) }) })
        val contents = JsonArray()
        fun turn(role: String, text: String) = contents.add(JsonObject().apply {
            addProperty("role", role)
            add("parts", JsonArray().apply { add(JsonObject().apply { addProperty("text", text) }) })
        })
        for ((u, a) in history) { turn("user", u); turn("model", a) }
        turn("user", request)
        body.add("contents", contents)
        body.add("generationConfig", JsonObject().apply {
            addProperty("temperature", AiSettings.temperature)
            addProperty("maxOutputTokens", AiSettings.maxTokens.coerceAtLeast(512))
            add("thinkingConfig", JsonObject().apply { addProperty("thinkingBudget", 0) })
        })
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${AiSettings.geminiModel}:streamGenerateContent?alt=sse")
        val c = url.openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("x-goog-api-key", AiSettings.geminiKey)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode !in 200..299) {
            val err = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
            c.disconnect()
            throw IllegalStateException("Gemini HTTP ${c.responseCode} " + err.take(160))
        }
        val out = StringBuilder()
        c.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data:")) continue
                val json = runCatching { JsonParser.parseString(line.substring(5).trim()).asJsonObject }.getOrNull() ?: continue
                val parts = json.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject
                    ?.getAsJsonObject("content")?.getAsJsonArray("parts") ?: continue
                for (p in parts) {
                    val o = p.asJsonObject
                    if (o["thought"]?.asBoolean == true) continue
                    val t = o["text"]?.asString ?: continue
                    out.append(t)
                    emit(t)
                }
            }
        }
        c.disconnect()
        return out.toString()
    }

    private val THINK = Regex("(?s)<think>.*?(</think>|$)")
    fun stripThink(s: String) = s.replace(THINK, "").trim()

    /** Text of the SAY lines generated so far (or plain text), for live display. */
    fun spoken(raw: String): String {
        val text = stripThink(raw)
        val lines = text.lines()
        val say = lines.filter { it.trimStart().startsWith("SAY", true) }.map { it.trimStart().drop(3).trim() }
        if (say.isNotEmpty()) return say.joinToString(" ")
        val cmd = Regex("^[A-Z_]{3,}( |$)")
        return lines.filterNot { cmd.containsMatchIn(it.trim()) }.joinToString(" ").trim()
    }

    val SYSTEM_PROMPT = """
Du bist Cadi, die freundliche KI im 3D-Druck-Programm CADslicebuilder (Drucker: Elegoo Centauri Carbon 2, Düse 0,4 mm, max. 350 °C Düse, 110 °C Bett).
Du duzt den Nutzer, antwortest kurz (1–3 Sätze) auf Deutsch und machst auch Smalltalk mit.
Antworte zeilenweise. Normale Sprache IMMER als Zeile: SAY <text>
Willst du etwas ändern, schreibe zusätzlich Befehle, einen pro Zeile:
SCALE_TO <X|Y|Z|ALL> <mm> | SCALE_BY <X|Y|Z|ALL> <mm> | SCALE_PCT <X|Y|Z|ALL> <prozent>
ROTATE <X|Y|Z> <grad> | MOVE <dx> <dy> <dz> | MIRROR <X|Y|Z> | CENTER | ORIENT
HOLE <durchmesser> | BOX <x> <y> <z> | CYL <d> <h> | SPHERE <d>
CUTOUT <sx> <sy> <sz> <ax> <ay> <az>   (Anker je Achse: MIN, CENTER, MAX, FULL)
CUT_ABOVE <mm ab Unterkante> | STRETCH_Z <bei mm oder MID> <um mm>
OPEN <PRINTER|FILAMENT|PRINT|APP|PREVIEW> [suchwort]
SET <FILAMENT|PRINT|PRINTER> <schlüssel> <wert>      (z. B. SET FILAMENT nozzle_temperature 245)
Tabs der App: Druck (Druckprofil), Fil. (Filament), Drucker (Drucker, IP, Rückzug), App.
WICHTIG: "erstelle / mach mir / bau / erzeuge ein(en) …" heißt IMMER einen NEUEN Körper mit BOX, CYL oder SPHERE (Maße in mm).
SCALE_*, ROTATE, MOVE, MIRROR, HOLE, CUTOUT, CUT_ABOVE, STRETCH_Z ändern nur ein VORHANDENES Objekt – nie verwenden, wenn auf dem Druckbett nichts liegt.
Beispiel: "mach mir einen Würfel 150 mm breit" ->
SAY Klar, ich baue dir einen Würfel mit 150 mm.
BOX 150 150 150
Bei Druckfehlern nenne die wahrscheinlichen Ursachen und wo man die Einstellung findet; ändere nur, wenn der Nutzer es will.
Rate dem Nutzer ab, wenn ein Wert für das Material keinen Sinn ergibt, aber führe es aus, wenn er darauf besteht.
Beispiel: "mach es 1 cm breiter" ->
SAY Klar, ich mache es 10 mm breiter.
SCALE_BY X 10
""".trimIndent()
}

/** Parses the line-based command language the model is asked to produce. */
object AiCommandDsl {
    fun parse(text: String): List<AiCommand> {
        val out = ArrayList<AiCommand>()
        for (rawLine in text.lines()) {
            val trimmed = rawLine.trim().trimStart('-', '*', ' ')
            val line = if (trimmed.uppercase().startsWith("SAY")) trimmed.replaceFirst(Regex("^(?i)say:?\\s*"), "SAY ") else trimmed.replace(',', '.')
            if (line.isEmpty()) continue
            val p = line.split(Regex("\\s+"))
            val cmd = p[0].uppercase()
            fun d(i: Int): Double? = p.getOrNull(i)?.toDoubleOrNull()?.takeIf { it.isFinite() }
            fun axis(i: Int): AiCommand.Axis? = when (p.getOrNull(i)?.uppercase()) {
                "X" -> AiCommand.Axis.X; "Y" -> AiCommand.Axis.Y; "Z" -> AiCommand.Axis.Z; else -> null
            }
            val parsed: AiCommand? = when (cmd) {
                "SCALE_TO" -> d(2)?.takeIf { it > 0 }?.let { AiCommand.ScaleTo(axis(1), it) }
                "SCALE_BY" -> d(2)?.let { AiCommand.ScaleBy(axis(1), it) }
                "SCALE_PCT" -> d(2)?.takeIf { it > 0 }?.let { AiCommand.ScalePercent(axis(1), it) }
                "ROTATE" -> axis(1)?.let { a -> d(2)?.let { AiCommand.Rotate(a, it) } }
                "MOVE" -> if (d(1) != null && d(2) != null && d(3) != null) AiCommand.Move(d(1)!!, d(2)!!, d(3)!!) else null
                "MIRROR" -> axis(1)?.let { AiCommand.Mirror(it) }
                "HOLE" -> d(1)?.takeIf { it > 0 }?.let { AiCommand.Hole(it) }
                "BOX" -> if ((1..3).all { (d(it) ?: 0.0) > 0 }) AiCommand.Box(d(1)!!, d(2)!!, d(3)!!) else null
                "CYL" -> if ((1..2).all { (d(it) ?: 0.0) > 0 }) AiCommand.Cylinder(d(1)!!, d(2)!!) else null
                "SPHERE" -> d(1)?.takeIf { it > 0 }?.let { AiCommand.Sphere(it) }
                "SAY" -> line.substringAfter(' ', "").trim().takeIf { it.isNotEmpty() }?.let { AiCommand.Say(it) }
                "CUTOUT" -> {
                    fun anchor(i: Int) = runCatching { AiCommand.Anchor.valueOf(p.getOrNull(i)?.uppercase() ?: "CENTER") }.getOrDefault(AiCommand.Anchor.CENTER)
                    if ((1..3).all { (d(it) ?: 0.0) > 0 }) AiCommand.Cutout(d(1)!!, d(2)!!, d(3)!!, anchor(4), anchor(5), anchor(6)) else null
                }
                "CUT_ABOVE" -> d(1)?.takeIf { it > 0 }?.let { AiCommand.CutAbove(it) }
                "STRETCH_Z" -> d(2)?.takeIf { it > 0 }?.let { AiCommand.StretchZ(d(1), it) }
                "OPEN" -> runCatching { AiCommand.Screen.valueOf(p[1].uppercase()) }.getOrNull()
                    ?.let { AiCommand.Open(it, p.drop(2).joinToString(" ").ifBlank { null }) }
                "SET" -> {
                    val prof = runCatching { AiCommand.Profile.valueOf(p[1].uppercase()) }.getOrNull()
                    val key = p.getOrNull(2)?.takeIf { Regex("[a-z0-9_]+").matches(it) }
                    val value = p.drop(3).joinToString(" ").ifBlank { null }
                    if (prof != null && key != null && value != null) AiCommand.SetSetting(prof, key, listOf(key), value) else null
                }
                "CENTER" -> AiCommand.Center
                "ORIENT" -> AiCommand.AutoOrient
                else -> null
            }
            if (parsed != null) out += parsed
        }
        if (out.isEmpty()) {
            val plain = text.trim()
            if (plain.isNotEmpty() && !plain.equals("NONE", true)) out += AiCommand.Say(plain.take(400))
        }
        return out
    }
}
