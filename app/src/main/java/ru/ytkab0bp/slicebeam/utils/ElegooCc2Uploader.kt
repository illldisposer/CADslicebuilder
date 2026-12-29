package ru.ytkab0bp.slicebeam.utils

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CADslicebuilder: file upload to an Elegoo Centauri Carbon 2 in "LAN Only" mode.
 *
 * The printer takes files as `PUT /upload` on port 80: raw 1 MiB chunks with a
 * `Content-Range` header, the MD5 of the whole file and the access code as `X-Token`.
 * The protocol is not published by Elegoo; this follows the community notes of the
 * pycentauri project (docs/PROTOCOL.md, "File transfer").
 */
object ElegooCc2Uploader {
    const val CHUNK_SIZE = 1024 * 1024
    private const val DEFAULT_ACCESS_CODE = "123456"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 180_000
    private const val MAX_NAME_LENGTH = 96

    @JvmStatic
    fun isCentauriCarbon2(printerModel: String?): Boolean =
        printerModel?.trim()?.lowercase(Locale.ROOT)?.startsWith("elegoo centauri carbon 2") == true

    /**
     * Header-safe file name: ASCII letters, digits, dot, dash and underscore only, always
     * ending in `.gcode`. Anything else would have to survive an HTTP header unchanged.
     */
    @JvmStatic
    fun remoteFileName(suggested: String?): String {
        val raw = suggested?.trim().orEmpty()
        val withoutExtension = raw.replace(Regex("(?i)\\.gcode$"), "")
        var stem = withoutExtension
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
            .replace("Ä", "Ae").replace("Ö", "Oe").replace("Ü", "Ue").replace("ß", "ss")
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.')
        if (stem.isEmpty()) stem = "CADslicebuilder"
        if (stem.length > MAX_NAME_LENGTH) stem = stem.substring(0, MAX_NAME_LENGTH).trimEnd('_', '.')
        return "$stem.gcode"
    }

    @JvmStatic
    fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5") // Mandated by the printer protocol; not a security use.
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val hex = StringBuilder(32)
        for (byte in digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", byte.toInt() and 0xff))
        return hex.toString()
    }

    /**
     * Blocking upload; call from a worker thread. Returns the file name stored on the printer.
     *
     * @param uploadUrl full URL of the printer's upload endpoint, e.g. `http://192.168.1.50/upload`
     * @param progress called after every chunk with (bytes sent, total bytes)
     * @throws IOException with a message that can be shown to the user
     */
    @JvmStatic
    @Throws(IOException::class)
    fun upload(
        uploadUrl: String,
        accessCode: String?,
        file: File,
        suggestedName: String?,
        progress: (Long, Long) -> Unit,
    ): String {
        if (!file.isFile || file.length() <= 0L) throw IOException(tr("Die G-Code-Datei ist leer oder fehlt."))
        checkReachable(uploadUrl)
        val token = accessCode?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ACCESS_CODE
        val baseName = remoteFileName(suggestedName)
        // Feste Kopie: Prüfsumme und gesendete Bytes kommen garantiert aus derselben Datei.
        val snapshot = File(file.parentFile, "cc2_upload_snapshot.gcode")
        ProjectHistory.hold()
        try {
            val insertAt = paddingInsertPoint(file)
            // Erster Versuch: Schnitte so legen, dass kein 1-MiB-Teil mit Leerzeichen/Zeilenumbruch beginnt
            // (der Drucker verfaelscht sonst offenbar die Pruefsumme, Code 9004, obwohl alles ankam).
            var shift = chooseShiftFor(file, insertAt, exclude = -1)
            writePadded(file, snapshot, insertAt, shift)
            var name = baseName
            var retried = false
            while (true) {
                try {
                    uploadOnce(uploadUrl, token, snapshot, name, progress)
                    return name
                } catch (e: PrinterRejected) {
                    if (retried) throw IOException(e.message)
                    // Genau ein zweiter Versuch: neuer Name; bei Pruefsummenfehler zusaetzlich andere Schnittlage.
                    retried = true
                    name = uniqueName(baseName, Date())
                    if (e.transferError) {
                        shift = chooseShiftFor(file, insertAt, exclude = shift)
                        writePadded(file, snapshot, insertAt, shift)
                    }
                }
            }
        } finally {
            ProjectHistory.release()
            snapshot.delete()
        }
    }

    private fun isBlank(b: Int) = b == '\n'.code || b == ' '.code || b == '\t'.code || b == '\r'.code

    /** Einfuegestelle fuer die Fuellzeile: hinter dem Vorschaubild-Block, sonst hinter dem Kopfblock, sonst -1. */
    @JvmStatic
    fun paddingInsertPoint(file: File): Long {
        val head = ByteArray(minOf(file.length(), CHUNK_SIZE.toLong() - 4096).toInt())
        FileInputStream(file).use { input -> var n = 0; while (n < head.size) { val r = input.read(head, n, head.size - n); if (r < 0) break; n += r } }
        val text = String(head, Charsets.ISO_8859_1)
        for (marker in listOf("; THUMBNAIL_BLOCK_END\n", "; HEADER_BLOCK_END\n")) {
            val i = text.indexOf(marker)
            if (i >= 0) return (i + marker.length).toLong()
        }
        return -1L
    }

    /**
     * Laenge der Fuellzeile (0 = keine), damit kein Teil ab dem zweiten mit Leerraum beginnt.
     * byteAt liefert ein Byte der Originaldatei; die Fuellzeile ist "; pad xxxx\n" (mind. 8 Bytes).
     */
    @JvmStatic
    fun chooseShift(insertAt: Long, total: Long, byteAt: (Long) -> Int, exclude: Int): Int {
        if (insertAt < 0) return 0
        val candidates = sequenceOf(0) + (8..400).asSequence()
        for (s in candidates) {
            if (s == exclude) continue
            var ok = true
            var p = CHUNK_SIZE.toLong()
            while (p < total + s) {
                val b = when {
                    p < insertAt -> byteAt(p)
                    p < insertAt + s -> padByte((p - insertAt).toInt(), s)
                    else -> byteAt(p - s)
                }
                if (isBlank(b)) { ok = false; break }
                p += CHUNK_SIZE
            }
            if (ok) return s
        }
        return 0
    }

    /** Byte i der Fuellzeile der Laenge s: "; pad " + x… + "\n". */
    @JvmStatic
    fun padByte(i: Int, s: Int): Int = when {
        i == s - 1 -> '\n'.code
        i < PAD_PREFIX.length -> PAD_PREFIX[i].code
        else -> 'x'.code
    }

    private const val PAD_PREFIX = "; pad "

    private fun chooseShiftFor(file: File, insertAt: Long, exclude: Int): Int =
        java.io.RandomAccessFile(file, "r").use { raf ->
            chooseShift(insertAt, file.length(), { pos -> raf.seek(pos); raf.read() }, exclude)
        }

    /** Kopie mit Fuellzeile ("; pad " + x… + "\n", Laenge shift) an der Einfuegestelle. */
    @JvmStatic
    fun writePadded(source: File, target: File, insertAt: Long, shift: Int) {
        if (shift <= 0 || insertAt < 0) { source.copyTo(target, overwrite = true); return }
        val pad = ByteArray(shift) { padByte(it, shift).toByte() }
        FileInputStream(source).use { input ->
            java.io.FileOutputStream(target).use { out ->
                val buf = ByteArray(64 * 1024)
                var left = insertAt
                while (left > 0) { val r = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r < 0) break; out.write(buf, 0, r); left -= r }
                out.write(pad)
                while (true) { val r = input.read(buf); if (r < 0) break; out.write(buf, 0, r) }
            }
        }
    }

    /** `stem_HHmmss.gcode`: eindeutiger Name fuer den zweiten Versuch, Laenge bleibt im Limit. */
    @JvmStatic
    fun uniqueName(baseName: String, now: Date): String {
        val time = SimpleDateFormat("HHmmss", Locale.ROOT).format(now)
        val stem = baseName.removeSuffix(".gcode").take(MAX_NAME_LENGTH - time.length - 1).trimEnd('_', '.')
        return remoteFileName(stem + "_" + time)
    }

    /** Kurzfassung der Druckerantwort fuer die Fehlermeldung (HTML-Tags raus, max. 160 Zeichen). */
    @JvmStatic
    fun replySnippet(body: String): String {
        val text = body.replace(Regex("(?s)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (text.length > 160) text.substring(0, 157).trimEnd() + "…" else text
    }

    private class PrinterRejected(val code: Int, message: String) : IOException(message) {
        val transferError: Boolean get() = code == 9000 || code == 9004 || code == 9008 || code == 9009
    }

    private fun uploadOnce(uploadUrl: String, token: String, file: File, name: String, progress: (Long, Long) -> Unit) {
        val total = file.length()
        val md5 = md5Hex(file)
        // Elegoo's own SDK sends the access code as header and as query parameter.
        val separator = if (uploadUrl.contains('?')) '&' else '?'
        val url = URL(uploadUrl + separator + "X-Token=" + URLEncoder.encode(token, "UTF-8"))
        val buffer = ByteArray(CHUNK_SIZE)
        var offset = 0L
        FileInputStream(file).use { input ->
            while (offset < total) {
                val length = readChunk(input, buffer)
                if (length <= 0) throw IOException(tr("Die G-Code-Datei konnte nicht vollständig gelesen werden."))
                sendChunk(url, buffer, length, offset, total, name, md5, token)
                offset += length
                progress(offset, total)
            }
        }
    }

    /** Fails fast with a clear message when nothing answers at the printer's address. */
    private fun checkReachable(uploadUrl: String) {
        val u = runCatching { URL(uploadUrl) }.getOrNull() ?: throw IOException(tr("Die Druckeradresse ist ungültig."))
        val port = if (u.port > 0) u.port else 80
        try {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host, port), 3000) }
        } catch (e: IOException) {
            throw IOException(
                tr("Drucker unter {0} nicht gefunden. Ist er eingeschaltet, im selben WLAN wie das Handy und ist am Drucker „LAN Only“ an? Die IP steht am Drucker unter Einstellungen → Netzwerk.", u.host), e,
            )
        }
    }

    /** German text for the printer's upload error codes (from Elegoo's elegoo-link SDK). */
    internal fun describeCode(code: Int): String = when (code) {
        1000 -> tr("Zugriff verweigert – Zugangscode im Druckerprofil prüfen")
        1001, 1002, 9007 -> tr("Speicherort am Drucker nicht gefunden")
        1003 -> tr("ungültige Anfrage")
        1004, 9001, 9002, 9003 -> tr("Datei konnte am Drucker nicht geschrieben werden – Speicher prüfen und Drucker neu starten")
        1009 -> tr("Drucker ist beschäftigt – laufenden Druck/Vorgang abwarten")
        9000 -> "Dateiteile kamen in falscher Reihenfolge an"
        9004, 9008, 9009 -> tr("Prüfsumme stimmt nicht – Datei kam nicht vollständig an (WLAN gestört?)")
        else -> tr("unbekannter Fehler")
    }

    private fun readChunk(input: FileInputStream, buffer: ByteArray): Int {
        var filled = 0
        while (filled < buffer.size) {
            val read = input.read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        return filled
    }

    private fun sendChunk(
        url: URL,
        buffer: ByteArray,
        length: Int,
        offset: Long,
        total: Long,
        name: String,
        md5: String,
        token: String,
    ) {
        val connection = try {
            url.openConnection() as HttpURLConnection
        } catch (error: IOException) {
            throw IOException(unreachableMessage(), error)
        }
        try {
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.useCaches = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setFixedLengthStreamingMode(length)
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setRequestProperty("Content-Range", "bytes " + offset + "-" + (offset + length - 1) + "/" + total)
            connection.setRequestProperty("X-File-Name", name)
            connection.setRequestProperty("X-File-MD5", md5)
            connection.setRequestProperty("X-Token", token)
            val status: Int
            val body: String
            try {
                connection.outputStream.use { it.write(buffer, 0, length) }
                status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                body = stream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty().trim()
            } catch (error: IOException) {
                if (error is ConnectException || error is NoRouteToHostException ||
                    error is UnknownHostException || error is SocketTimeoutException
                ) throw IOException(unreachableMessage(), error)
                throw IOException(
                    tr("Die Verbindung zum Drucker ist beim Senden abgebrochen. Prüfe das WLAN und versuche es erneut."),
                    error,
                )
            }
            if (status == 401 || status == 403) {
                throw IOException(
                    tr("Der Drucker hat den Zugangscode abgelehnt. Trage den Code vom Druckerbildschirm im Druckerprofil als API-Schlüssel ein."),
                )
            }
            val reply = replySnippet(body).let { if (it.isEmpty()) "" else tr(" Antwort des Druckers: {0}", it) }
            if (status != 200 && status != 201 && status != 204) {
                throw PrinterRejected(-status, tr("Der Drucker hat den Upload von {0} abgelehnt (HTTP {1}).{2}", name, status, reply))
            }
            val errorCode = errorCodeOf(body)
            if (errorCode != null && errorCode != 0) {
                throw PrinterRejected(errorCode, tr("Der Drucker hat den Upload von {0} abgelehnt: {1} (Code {2}).{3}", name, describeCode(errorCode), errorCode, reply))
            }
        } finally {
            connection.disconnect()
        }
    }

    /** `error_code` of a JSON reply, or null when the reply has none. A body is optional. */
    internal fun errorCodeOf(body: String): Int? {
        val match = Regex("\"error_code\"\\s*:\\s*(-?\\d+)").find(body) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun unreachableMessage(): String =
        tr("Der Drucker ist unter dieser Adresse nicht erreichbar. Prüfe die IP-Adresse im Druckerprofil und ob am Drucker „LAN Only“ eingeschaltet ist.")
}
