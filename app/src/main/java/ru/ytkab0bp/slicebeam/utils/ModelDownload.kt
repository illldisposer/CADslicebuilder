package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipInputStream

/** Fetches a model file chosen on a website and unpacks ZIP files. */
internal object ModelDownload {
    private val MODEL_TYPES = setOf("stl", "3mf", "step", "stp", "obj", "amf")
    private const val MAX_BYTES = 600L * 1024 * 1024
    private const val MAX_FILES = 40
    private const val MAX_REDIRECTS = 8

    class NotAModel(val name: String) : IOException(name)
    class Stopped : IOException()

    fun type(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun isModel(name: String): Boolean = type(name) in MODEL_TYPES

    /** The file behind links such as "bambustudio://open?file=https%3A%2F%2F…". */
    fun fileOfAppLink(link: String): String? {
        val scheme = link.substringBefore(':', "").lowercase(Locale.ROOT)
        if (scheme !in setOf("bambustudio", "bambustudioopen", "orcaslicer", "prusaslicer")) return null
        val decoded = runCatching { URLDecoder.decode(link.substringAfter(':'), "UTF-8") }.getOrNull() ?: return null
        val start = decoded.indexOf("https://")
        return if (start < 0) null else decoded.substring(start).takeIf { runCatching { URI(it.replace(" ", "%20")).host }.getOrNull() != null }
            ?.replace(" ", "%20")
    }

    /** Name from the server's header, else from the address. Never contains a path. */
    fun fileName(disposition: String?, url: String): String {
        val header = disposition.orEmpty()
        val star = Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
        val plain = Regex("filename\\s*=\\s*(\"([^\"]*)\"|[^;]+)", RegexOption.IGNORE_CASE).find(header)
            ?.let { it.groupValues[2].ifEmpty { it.groupValues[1] } }
        fun decode(text: String) = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
        val raw = star?.let(::decode) ?: plain ?: decode(url.substringBefore('?').substringBefore('#').substringAfterLast('/'))
        return safe(raw)
    }

    private fun safe(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\p{Cntrl}:*?\"<>|]"), "_").trim().trimStart('.').takeLast(120)
            .ifEmpty { "modell" }

    /** What of an unpacked archive is loaded: all STL files, or else the first other model. */
    fun chosen(files: List<File>): List<File> {
        val stl = files.filter { type(it.name) == "stl" }
        return stl.ifEmpty { files.filter { isModel(it.name) }.take(1) }
    }

    fun unpack(archive: File, folder: File): List<File> {
        val files = ArrayList<File>()
        var total = 0L
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (files.size < MAX_FILES) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || !isModel(entry.name) || entry.name.contains("__MACOSX")) continue
                val name = safe(entry.name)
                var target = File(folder, name)
                var number = 2
                while (target.exists()) target = File(folder, "${name.substringBeforeLast('.')}_${number++}.${type(name)}")
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) throw IOException("archive too large")
                        out.write(buffer, 0, count)
                    }
                }
                files += target
            }
        }
        return files
    }

    /**
     * Downloads [address] into [folder]. Cookies are asked for again at every redirect, so the login of one
     * site never reaches another.
     */
    fun fetch(
        address: String, userAgent: String?, disposition: String?, folder: File,
        cookies: (String) -> String?, stopped: () -> Boolean, progress: (Int) -> Unit,
    ): List<File> {
        var url = address
        repeat(MAX_REDIRECTS) {
            if (!url.startsWith("https://", ignoreCase = true)) throw IOException("https only")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20_000
                connection.readTimeout = 30_000
                userAgent?.let { connection.setRequestProperty("User-Agent", it) }
                cookies(url)?.let { connection.setRequestProperty("Cookie", it) }
                val code = connection.responseCode
                if (code in 300..399) {
                    url = URL(URL(url), connection.getHeaderField("Location") ?: throw IOException("HTTP $code")).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                val header = connection.getHeaderField("Content-Disposition") ?: disposition
                val name = listOf(fileName(header, url), fileName(header, address)).let { names ->
                    names.firstOrNull { isModel(it) || type(it) == "zip" } ?: names.first()
                }
                if (!isModel(name) && type(name) != "zip") throw NotAModel(name)
                folder.mkdirs()
                val size = connection.contentLengthLong
                val file = File(folder, name)
                connection.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            if (stopped()) throw Stopped()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                            done += count
                            if (done > MAX_BYTES) throw IOException("file too large")
                            progress(if (size > 0) (done * 100 / size).toInt() else -1)
                        }
                        if (size > 0 && done != size) throw IOException("incomplete")
                    }
                }
                if (type(name) != "zip") return listOf(file)
                val files = chosen(unpack(file, File(folder, "zip").apply { mkdirs() }))
                file.delete()
                return files.ifEmpty { throw NotAModel(name) }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }
}
