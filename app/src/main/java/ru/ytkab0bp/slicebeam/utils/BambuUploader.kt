package ru.ytkab0bp.slicebeam.utils

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * CADslicebuilder: file upload to a Bambu Lab printer (e.g. P1S) in "LAN Only" mode.
 *
 * The printer runs an implicit-TLS FTP server on port 990, user `bblp`, password = the
 * 8-digit access code shown on the printer. Its certificate is self-signed, so it is not
 * verified. The data connection must resume the control connection's TLS session, which
 * is done by wrapping the data socket with the control host/port as session key.
 * Printing is started on the printer; a remote start (MQTT) is not sent from here.
 */
object BambuUploader {
    private const val PORT = 990
    private const val USER = "bblp"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 180_000
    private const val MAX_NAME_LENGTH = 96

    @JvmStatic
    fun isBambuLab(printerModel: String?): Boolean =
        printerModel?.trim()?.lowercase(Locale.ROOT)?.startsWith("bambu lab") == true

    /** FTP-safe name, always ending in `.gcode.3mf`. */
    @JvmStatic
    fun remoteFileName(suggested: String?): String {
        val raw = suggested?.trim().orEmpty()
        var stem = raw.replace(Regex("(?i)(\\.gcode)?\\.3mf$"), "").replace(Regex("(?i)\\.gcode$"), "")
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
            .replace("Ä", "Ae").replace("Ö", "Oe").replace("Ü", "Ue").replace("ß", "ss")
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.')
        if (stem.isEmpty()) stem = "CADslicebuilder"
        if (stem.length > MAX_NAME_LENGTH) stem = stem.substring(0, MAX_NAME_LENGTH).trimEnd('_', '.')
        return "$stem.gcode.3mf"
    }

    /** Host name or IP from the configured print host (accepts "192.168.1.5", "http://192.168.1.5:80/" …). */
    @JvmStatic
    fun hostOf(configuredHost: String?): String? {
        val base = PrinterUploadUrl.baseUrl(configuredHost) ?: return null
        return try { URI(base).host?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    }

    /**
     * Uploads [file] to the printer's storage root. Returns the remote file name.
     * @throws IOException with a message that can be shown to the user
     */
    @JvmStatic
    @Throws(IOException::class)
    fun upload(
        configuredHost: String?,
        accessCode: String?,
        file: File,
        suggestedName: String?,
        onProgress: (sent: Long, total: Long) -> Unit,
    ): String {
        val host = hostOf(configuredHost)
            ?: throw IOException(tr("Die Druckeradresse ist ungültig. Trage die IP-Adresse des Druckers ein."))
        val code = accessCode?.trim().orEmpty()
        if (code.isEmpty()) throw IOException(tr("Der Zugriffscode fehlt. Trage ihn im Druckerprofil als API-Key ein (steht am Drucker unter WLAN/Netzwerk)."))
        val total = file.length()
        if (!file.isFile || total <= 0L) throw IOException(tr("Die Druckdatei ist leer oder fehlt."))
        val remoteName = remoteFileName(suggestedName)
        val factory = trustAllFactory()

        val control: SSLSocket = try {
            val raw = Socket()
            raw.connect(InetSocketAddress(host, PORT), CONNECT_TIMEOUT_MS)
            raw.soTimeout = READ_TIMEOUT_MS
            (factory.createSocket(raw, host, PORT, true) as SSLSocket).also { it.startHandshake() }
        } catch (error: IOException) {
            throw IOException(unreachableMessage(), error)
        }
        try {
            val reader = BufferedReader(InputStreamReader(control.inputStream, Charsets.UTF_8))
            val writer = control.outputStream
            expect(reader, 220)
            command(writer, "USER $USER"); expect(reader, 331, 230)
            command(writer, "PASS $code")
            val login = read(reader)
            if (login.code != 230) throw IOException(tr("Anmeldung am Drucker fehlgeschlagen. Prüfe den Zugriffscode ({0}).", login.text))
            command(writer, "PBSZ 0"); expect(reader, 200)
            command(writer, "PROT P"); expect(reader, 200)
            command(writer, "TYPE I"); expect(reader, 200)
            command(writer, "PASV")
            val pasv = read(reader)
            if (pasv.code != 227) throw IOException(tr("Der Drucker hat die Datenverbindung abgelehnt ({0}).", pasv.text))
            val dataPort = parsePasvPort(pasv.text)

            val rawData = Socket()
            try {
                rawData.connect(InetSocketAddress(host, dataPort), CONNECT_TIMEOUT_MS)
            } catch (error: IOException) {
                throw IOException(unreachableMessage(), error)
            }
            rawData.soTimeout = READ_TIMEOUT_MS
            command(writer, "STOR /$remoteName")
            // Session key = control host/port so the cached TLS session is resumed.
            val data = factory.createSocket(rawData, host, PORT, true) as SSLSocket
            val start = read(reader)
            if (start.code != 150 && start.code != 125) {
                data.close()
                throw IOException(tr("Der Drucker hat den Upload abgelehnt ({0}). Ist eine SD-Karte eingelegt?", start.text))
            }
            data.startHandshake()
            data.outputStream.use { out ->
                FileInputStream(file).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    onProgress(0, total)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        sent += n
                        onProgress(sent, total)
                    }
                    out.flush()
                }
            }
            data.close()
            val done = read(reader)
            if (done.code != 226 && done.code != 250) throw IOException(tr("Der Upload wurde nicht bestätigt ({0}).", done.text))
            try { command(writer, "QUIT") } catch (_: IOException) {}
            return remoteName
        } catch (error: SocketTimeoutException) {
            throw IOException(tr("Der Drucker antwortet nicht mehr. Prüfe WLAN und „LAN Only“-Modus."), error)
        } finally {
            try { control.close() } catch (_: IOException) {}
        }
    }

    private data class Reply(val code: Int, val text: String)

    private fun command(out: OutputStream, line: String) {
        out.write((line + "\r\n").toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun read(reader: BufferedReader): Reply {
        var line = reader.readLine() ?: throw IOException(tr("Der Drucker hat die Verbindung getrennt."))
        val code = line.take(3).toIntOrNull() ?: throw IOException(tr("Unerwartete Antwort vom Drucker: {0}", line))
        if (line.length > 3 && line[3] == '-') {
            val end = "$code "
            while (true) {
                line = reader.readLine() ?: throw IOException(tr("Der Drucker hat die Verbindung getrennt."))
                if (line.startsWith(end)) break
            }
        }
        return Reply(code, line)
    }

    private fun expect(reader: BufferedReader, vararg codes: Int): Reply {
        val reply = read(reader)
        if (reply.code !in codes) throw IOException(tr("Unerwartete Antwort vom Drucker: {0}", reply.text))
        return reply
    }

    internal fun parsePasvPort(text: String): Int {
        val nums = Regex("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").find(text)?.groupValues
            ?: throw IOException(tr("Unerwartete PASV-Antwort vom Drucker: {0}", text))
        return nums[5].toInt() * 256 + nums[6].toInt()
    }

    private fun trustAllFactory(): SSLSocketFactory {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val context = SSLContext.getInstance("TLS")
        context.init(null, trustAll, SecureRandom())
        return context.socketFactory
    }

    private fun unreachableMessage(): String =
        tr("Drucker nicht erreichbar. Prüfe die IP-Adresse, ob Handy und Drucker im selben WLAN sind und ob am Drucker „LAN Only“ aktiv ist.")
}
