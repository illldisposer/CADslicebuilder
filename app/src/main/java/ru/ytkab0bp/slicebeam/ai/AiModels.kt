package ru.ytkab0bp.slicebeam.ai

import android.content.Context
import android.net.Uri
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Cadi's local GGUF models: list, import, Hugging Face search and resumable, verified downloads. */
object AiModels {
    const val PREF_ACTIVE = "cadi_model_path"

    data class HfModel(val id: String, val downloads: Long, val likes: Long)
    data class HfFile(val repo: String, val name: String, val size: Long)
    data class Recommended(val title: String, val note: String, val file: HfFile)

    val recommended = listOf(
        Recommended("Qwen3 4B Instruct", "Empfohlen · gutes Deutsch · ca. 2,5 GB",
            HfFile("unsloth/Qwen3-4B-Instruct-2507-GGUF", "Qwen3-4B-Instruct-2507-Q4_K_M.gguf", 2497281120L)),
        Recommended("Gemma 3 4B", "Sehr gutes Deutsch · ca. 2,5 GB",
            HfFile("unsloth/gemma-3-4b-it-GGUF", "gemma-3-4b-it-Q4_K_M.gguf", 2489894016L)),
        Recommended("Qwen3 1.7B", "Schnell, einfacher · ca. 1,1 GB",
            HfFile("unsloth/Qwen3-1.7B-GGUF", "Qwen3-1.7B-Q4_K_M.gguf", 1107409472L)),
        Recommended("Qwen2.5 1.5B Instruct", "Sehr schnell, schwächer · ca. 1,1 GB",
            HfFile("Qwen/Qwen2.5-1.5B-Instruct-GGUF", "qwen2.5-1.5b-instruct-q4_k_m.gguf", 1117320736L)),
    )

    fun dir(context: Context): File {
        // Altes MediaPipe-Modell (1,6 GB) aus Version 1.3.x entfernen.
        File(context.filesDir, "ai").takeIf { it.isDirectory }?.deleteRecursively()
        return File(context.filesDir, "models").apply { mkdirs() }
    }

    fun local(context: Context): List<File> =
        dir(context).listFiles { f -> f.isFile && f.name.endsWith(".gguf", true) }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun active(context: Context): File? {
        val path = ru.ytkab0bp.slicebeam.utils.Prefs.getPrefs()?.getString(PREF_ACTIVE, null)
        val chosen = path?.let(::File)?.takeIf { it.isFile }
        return chosen ?: local(context).firstOrNull()
    }

    fun setActive(file: File?) {
        ru.ytkab0bp.slicebeam.utils.Prefs.getPrefs()?.edit()?.putString(PREF_ACTIVE, file?.absolutePath)?.apply()
        AiBrain.releaseLocal()
    }

    fun delete(context: Context, file: File) {
        if (active(context)?.absolutePath == file.absolutePath) setActive(null)
        file.delete()
    }

    /** Copies a GGUF picked by the user into app storage (other apps' folders are not readable directly). */
    fun import(context: Context, uri: Uri, onProgress: (Float) -> Unit): File {
        val resolver = context.contentResolver
        var name = "modell.gguf"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0) size = c.getLong(s)
            }
        }
        if (!name.endsWith(".gguf", true)) throw IllegalArgumentException("Keine GGUF-Datei: $name")
        val target = File(dir(context), name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val part = File(target.path + ".part")
        resolver.openInputStream(uri)!!.use { input ->
            FileOutputStream(part).use { out ->
                val buf = ByteArray(1 shl 20)
                var done = 0L
                var last = 0L
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    done += r
                    if (size > 0 && done - last > 20_000_000) { last = done; onProgress(done.toFloat() / size) }
                }
            }
        }
        if (size > 0 && part.length() != size) { part.delete(); throw IllegalStateException("Kopieren unvollständig") }
        checkGguf(part)
        if (!part.renameTo(target)) throw IllegalStateException("Speichern fehlgeschlagen")
        onProgress(1f)
        return target
    }

    private fun checkGguf(file: File) {
        val magic = ByteArray(4)
        file.inputStream().use { it.read(magic) }
        if (String(magic, Charsets.US_ASCII) != "GGUF") { file.delete(); throw IllegalStateException("Datei ist keine gültige GGUF") }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "CADslicebuilder-Cadi")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("Hugging Face antwortet mit HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    /** Searches Hugging Face for repositories that contain GGUF files. */
    fun search(query: String): List<HfModel> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val json = JsonParser.parseString(get("https://huggingface.co/api/models?search=$q&filter=gguf&sort=downloads&direction=-1&limit=40")).asJsonArray
        return json.map { e ->
            val o = e.asJsonObject
            HfModel(o["id"].asString, o["downloads"]?.asLong ?: 0L, o["likes"]?.asLong ?: 0L)
        }
    }

    /** GGUF files of a repository (also in sub folders), largest quality first. */
    fun files(repo: String): List<HfFile> {
        val out = ArrayList<HfFile>()
        fun walk(path: String, depth: Int) {
            val url = "https://huggingface.co/api/models/$repo/tree/main" + if (path.isEmpty()) "" else "/" + path
            for (e in JsonParser.parseString(get(url)).asJsonArray) {
                val o = e.asJsonObject
                val p = o["path"].asString
                when {
                    o["type"]?.asString == "directory" && depth < 1 -> walk(p, depth + 1)
                    p.endsWith(".gguf", true) && !p.contains("mmproj", true) -> {
                        val size = o["lfs"]?.asJsonObject?.get("size")?.asLong ?: o["size"]?.asLong ?: 0L
                        out += HfFile(repo, p, size)
                    }
                }
            }
        }
        walk("", 0)
        return out.sortedBy { it.size }
    }

    fun localFileFor(context: Context, f: HfFile) = File(dir(context), f.name.substringAfterLast('/'))

    /** Resumable download with size and format check. Blocking. */
    fun download(context: Context, f: HfFile, isCancelled: () -> Boolean, onProgress: (Float) -> Unit): File {
        val target = localFileFor(context, f)
        val part = File(target.path + ".part")
        val path = f.name.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        var url = URL("https://huggingface.co/${f.repo}/resolve/main/$path")
        var redirects = 0
        var c: HttpURLConnection
        while (true) {
            c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "CADslicebuilder-Cadi")
            if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
            val code = c.responseCode
            if (code in 300..399 && redirects < 10) { url = URL(url, c.getHeaderField("Location")); c.disconnect(); redirects++; continue }
            if (code == 401 || code == 403) throw IllegalStateException("Dieses Modell ist gesperrt (Anmeldung/Lizenz bei Hugging Face nötig).")
            if (code == 416 && f.size > 0 && part.length() == f.size) break
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            break
        }
        val resumed = c.responseCode == 206
        if (!resumed && part.exists()) part.delete()
        val total = if (f.size > 0) f.size else (if (resumed) part.length() else 0L) + c.contentLengthLong.coerceAtLeast(0)
        if (c.responseCode in 200..299) {
            c.inputStream.use { input ->
                FileOutputStream(part, resumed).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = part.length()
                    var last = 0L
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Abgebrochen")
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        if (total > 0 && done - last > 8_000_000) { last = done; onProgress(done.toFloat() / total) }
                    }
                }
            }
        }
        c.disconnect()
        if (total > 0 && part.length() < total) throw IllegalStateException("Download unterbrochen – nochmal tippen setzt fort.")
        checkGguf(part)
        if (!part.renameTo(target)) throw IllegalStateException("Speichern fehlgeschlagen")
        onProgress(1f)
        return target
    }
}
