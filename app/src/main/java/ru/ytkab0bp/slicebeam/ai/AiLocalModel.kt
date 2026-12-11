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
            "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    private const val MODEL_NAME = "qwen2.5-1.5b-instruct-q8.task"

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
                .setMaxTokens(768)
                .build(),
        ).also { engine = it }
        llm.generateResponse(prompt)
    }

    /** Blocking; translates a free-text request into commands. Empty list when nothing usable came back. */
    fun interpret(context: Context, request: String): List<AiCommand> {
        val prompt = buildString {
            append("<|im_start|>system\n")
            append(SYSTEM_PROMPT)
            append("<|im_end|>\n<|im_start|>user\n")
            append(request.trim())
            append("<|im_end|>\n<|im_start|>assistant\n")
        }
        val answer = generate(context, prompt)
        return AiCommandDsl.parse(answer)
    }

    private val SYSTEM_PROMPT = """
Du steuerst einen 3D-Editor. Übersetze die Anweisung des Nutzers in Befehle, einen pro Zeile.
Erlaubte Befehle (Längen in mm, Winkel in Grad, Achse X=Breite, Y=Länge, Z=Höhe, ALL=gleichmäßig):
SCALE_TO <X|Y|Z|ALL> <mm>      Größe einer Achse auf einen Wert setzen
SCALE_BY <X|Y|Z|ALL> <mm>      Achse um mm vergrößern (negativ = verkleinern)
SCALE_PCT <X|Y|Z|ALL> <prozent> Größe auf Prozent setzen (100 = unverändert)
ROTATE <X|Y|Z> <grad>
MOVE <dx> <dy> <dz>
MIRROR <X|Y|Z>
HOLE <durchmesser>             Loch mittig von oben durchbohren
BOX <x> <y> <z>                neuer Quader
CYL <durchmesser> <höhe>       neuer Zylinder
SPHERE <durchmesser>           neue Kugel
CENTER                         auf dem Bett zentrieren
ORIENT                         automatisch ausrichten
Antworte NUR mit Befehlen. Wenn nichts davon passt, antworte mit: NONE
Beispiel: "mach es 1 cm breiter und dreh es um 45 grad" ->
SCALE_BY X 10
ROTATE Z 45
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
            val line = rawLine.trim().trimStart('-', '*', ' ').replace(',', '.')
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
                "CENTER" -> AiCommand.Center
                "ORIENT" -> AiCommand.AutoOrient
                else -> null
            }
            if (parsed != null) out += parsed
        }
        return out
    }
}
