package ru.ytkab0bp.slicebeam.ai

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * CADslicebuilder: offline language model (Qwen2.5 1.5B Instruct, 8-bit, MediaPipe LLM Inference).
 * Downloaded once (~1.6 GB) into app storage; afterwards everything runs on the phone without internet.
 */
object AiLocalModel {
    private const val MODEL_URL =
        "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/" +
            "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task"
    private const val MODEL_NAME = "qwen2.5-1.5b-instruct-q8-4k.task"

    // Als Any gehalten: MediaPipe ist mit Java 21 gebaut, kapt-Stubs dürfen den Typ nicht sehen.
    @Volatile private var engine: Any? = null
    private val lock = Any()

    fun modelFile(context: Context): File = File(File(context.filesDir, "ai"), MODEL_NAME)

    fun isDownloaded(context: Context): Boolean = modelFile(context).let { it.isFile && it.length() > 100_000_000L }

    /** Blocking download with progress 0..1. Call on a background thread. */
    fun download(context: Context, onProgress: (Float) -> Unit) {
        val target = modelFile(context)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "$MODEL_NAME.part")
        var url = URL(MODEL_URL)
        var connection: HttpURLConnection
        var redirects = 0
        while (true) {
            connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            if (part.exists() && part.length() > 0) connection.setRequestProperty("Range", "bytes=${part.length()}-")
            val code = connection.responseCode
            if (code in 300..399 && redirects < 8) {
                url = URL(url, connection.getHeaderField("Location"))
                connection.disconnect()
                redirects++
                continue
            }
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            break
        }
        val resumed = connection.responseCode == 206
        if (!resumed && part.exists()) part.delete()
        val already = if (resumed) part.length() else 0L
        val total = already + connection.contentLengthLong.coerceAtLeast(0L)
        connection.inputStream.use { input ->
            FileOutputStream(part, resumed).use { output ->
                val buffer = ByteArray(1 shl 16)
                var done = already
                var lastReport = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (total > 0 && done - lastReport > 4_000_000L) {
                        lastReport = done
                        onProgress((done.toDouble() / total).toFloat())
                    }
                }
            }
        }
        connection.disconnect()
        if (!part.renameTo(target)) throw IllegalStateException("Modell konnte nicht gespeichert werden")
        onProgress(1f)
    }

    private fun generate(context: Context, prompt: String): String = synchronized(lock) {
        val llm = (engine as? com.google.mediapipe.tasks.genai.llminference.LlmInference) ?: com.google.mediapipe.tasks.genai.llminference.LlmInference.createFromOptions(
            context.applicationContext,
            com.google.mediapipe.tasks.genai.llminference.LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile(context).absolutePath)
                .setMaxTokens(4096)
                .build(),
        ).also { engine = it }
        llm.generateResponse(prompt)
    }

    /** Blocking; answers a request with commands and/or spoken text. [history] = earlier (user, cadi) turns. */
    fun interpret(context: Context, request: String, history: List<Pair<String, String>> = emptyList()): List<AiCommand> {
        val knowledge = buildString {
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
        val prompt = buildString {
            append("<|im_start|>system\n")
            append(SYSTEM_PROMPT)
            if (knowledge.isNotEmpty()) append("\n").append(knowledge)
            append("<|im_end|>\n")
            for ((u, a) in history.takeLast(4)) {
                append("<|im_start|>user\n").append(u).append("<|im_end|>\n")
                append("<|im_start|>assistant\n").append(a).append("<|im_end|>\n")
            }
            append("<|im_start|>user\n")
            append(request.trim())
            append("<|im_end|>\n<|im_start|>assistant\n")
        }
        val answer = generate(context, prompt)
        return AiCommandDsl.parse(answer)
    }

    private val SYSTEM_PROMPT = """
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
Bei Druckfehlern nenne die wahrscheinlichen Ursachen und wo man die Einstellung findet; ändere nur, wenn der Nutzer es will.
Rate dem Nutzer ab, wenn ein Wert für das Material keinen Sinn ergibt, aber führe es aus, wenn er darauf besteht.
Beispiel: "mach es 1 cm breiter" ->
SAY Klar, ich mache es 10 mm breiter.
SCALE_BY X 10
""".trimIndent()

    fun release() = synchronized(lock) {
        runCatching { (engine as? com.google.mediapipe.tasks.genai.llminference.LlmInference)?.close() }
        engine = null
    }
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
