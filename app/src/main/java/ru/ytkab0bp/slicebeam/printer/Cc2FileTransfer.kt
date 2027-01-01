package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** The two places a Centauri Carbon 2 keeps files; [path] is the download address. */
internal enum class Cc2Storage(val media: String, val path: String) {
    LOCAL("local", "/download"),
    USB("u-disk", "/download/udisk"),
}

internal data class Cc2File(
    val name: String,
    val size: Long,
    /** Seconds since 1970, 0 when unknown. */
    val created: Long,
    val layers: Int,
    val printSeconds: Int,
)

internal data class Cc2Disk(val total: Long, val used: Long) {
    val free: Long get() = (total - used).coerceAtLeast(0)
}

/** File list, download and deletion. Everything here blocks and belongs on a worker thread. */
internal object Cc2FileTransfer {
    private const val PAGE = 50
    private const val MAX_FILES = 2_000
    private val PRINTABLE = listOf(".gcode", ".gco", ".3mf")

    /** Name, offset and "u-disk" folder as captured from OrcaSlicer's device tab (pycentauri notes). */
    fun list(connection: Cc2Connection, storage: Cc2Storage): List<Cc2File> {
        val files = LinkedHashMap<String, Cc2File>()
        var offset = 0
        while (offset < MAX_FILES) {
            val answer = connection.request(1044, JsonObject().apply {
                addProperty("storage_media", storage.media)
                addProperty("offset", offset)
                addProperty("limit", PAGE)
                if (storage == Cc2Storage.USB) addProperty("dir", "/")
            })
            val page = answer.array("file_list") ?: break
            parse(page).forEach { files[it.name] = it }
            offset += page.size()
            if (page.size() == 0 || offset >= (answer.int("total") ?: 0)) break
        }
        return files.values.sortedByDescending { it.created }
    }

    internal fun parse(list: JsonArray): List<Cc2File> = list.filter { it.isJsonObject }.map { it.asJsonObject }.mapNotNull {
        val name = it.string("filename")?.trimStart('/').orEmpty()
        if (PRINTABLE.none { end -> name.lowercase(Locale.ROOT).endsWith(end) }) return@mapNotNull null
        fun long(key: String) = it.string(key)?.toDoubleOrNull()?.toLong() ?: 0L
        val created = long("create_time")
        Cc2File(name, long("size"), if (created > 100_000_000_000L) created / 1000 else created,
            it.int("layer") ?: 0, it.int("print_time") ?: 0)
    }

    fun disk(connection: Cc2Connection): Cc2Disk? = try {
        val answer = connection.request(1048)
        fun long(key: String) = answer.string(key)?.toDoubleOrNull()?.toLong()
        long("total_bytes")?.takeIf { it > 0 }?.let { Cc2Disk(it, long("used_bytes") ?: 0) }
    } catch (error: Cc2Exception) {
        if (error.reason == Cc2Exception.Reason.CLOSED) throw error
        null
    }

    fun delete(connection: Cc2Connection, storage: Cc2Storage, names: List<String>) {
        if (names.isEmpty()) return
        connection.request(1047, JsonObject().apply {
            addProperty("storage_media", storage.media)
            add("file_path", JsonArray().apply { names.forEach(::add) })
        })
    }

    internal fun downloadPath(storage: Cc2Storage, name: String, token: String): String {
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return storage.path + "?file_name=" + encode(name) + "&X-Token=" + encode(token)
    }

    /** Copies one file off the printer. A result with the wrong length counts as failed. */
    @Throws(IOException::class)
    fun download(
        host: String, code: String?, storage: Cc2Storage, file: Cc2File, target: OutputStream,
        port: Int = 80, progress: (Long) -> Boolean,
    ) {
        val token = code?.trim()?.takeIf { it.isNotEmpty() } ?: "123456"
        val connection = URL("http", host, port, downloadPath(storage, file.name, token)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("X-Token", token)
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val announced = connection.getHeaderField("Content-Length")?.toLongOrNull()
            var done = 0L
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    target.write(buffer, 0, read)
                    done += read
                    if (!progress(done)) throw Stopped()
                }
            }
            target.flush()
            val expected = if (file.size > 0) file.size else announced ?: done
            if (done == 0L || done != expected) throw IOException("got $done of $expected bytes")
        } finally {
            connection.disconnect()
        }
    }

    /** Only the beginning of a file, where slicers put the picture. Null when there is none. */
    @Throws(IOException::class)
    fun picture(host: String, code: String?, storage: Cc2Storage, name: String, port: Int = 80): ByteArray? {
        val token = code?.trim()?.takeIf { it.isNotEmpty() } ?: "123456"
        val connection = URL("http", host, port, downloadPath(storage, name, token)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("X-Token", token)
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return ru.ytkab0bp.slicebeam.utils.GCodePicture.read(connection.inputStream)
        } finally {
            // Ends the transfer; the rest of the file stays on the printer.
            connection.disconnect()
        }
    }

    class Stopped : IOException("stopped by the user")
}
