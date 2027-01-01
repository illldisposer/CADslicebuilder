package ru.ytkab0bp.slicebeam.printer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.ytkab0bp.slicebeam.utils.GCodePicture
import ru.ytkab0bp.slicebeam.utils.GCodeTopView
import ru.ytkab0bp.slicebeam.utils.MeshPicture
import ru.ytkab0bp.slicebeam.utils.Prefs
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Pictures of the files in the explorer. One file is read at a time and the result is kept. */
internal object FilePreviews {
    private const val PREF_TILES = "file_explorer_tiles"
    private const val SIZE = 320
    private const val KEEP = 400
    private const val DRAW_LIMIT = 80L * 1024 * 1024
    private const val MODEL_LIMIT = 250L * 1024 * 1024
    /** Without a stored picture the whole mesh has to be unpacked. */
    private const val MESH_3MF_LIMIT = 15L * 1024 * 1024
    private val memory = LruCache<String, Bitmap>(60)
    private val without = HashSet<String>()
    private val turn = Mutex()

    var tiles: Boolean
        get() = Prefs.getPrefs()?.getBoolean(PREF_TILES, false) == true
        set(value) { Prefs.getPrefs()?.edit()?.putBoolean(PREF_TILES, value)?.apply() }

    fun ready(key: String): Bitmap? = memory[key]

    fun key(storage: Cc2Storage, file: Cc2File) = "${storage.media}/${file.name}/${file.size}/${file.created}"
    fun key(item: PhoneFolder.Item) = "${item.id}/${item.size}/${item.modified}"

    suspend fun ofPrinter(context: Context, storage: Cc2Storage, file: Cc2File): Bitmap? {
        if (!PhoneFolder.isGCode(file.name)) return null
        return load(context, key(storage, file)) {
            // Copies and the start of a print come first; the printer is slow with files then.
            while (Cc2Explorer.busy || Cc2Monitor.status?.phase in QUIET) delay(1_000)
            val access = Cc2Monitor.access() ?: throw IOException("not connected")
            Cc2FileTransfer.picture(access.host, access.code, storage, file.name)?.let(::decode)
        }
    }

    suspend fun ofPhone(context: Context, folder: PhoneFolder, item: PhoneFolder.Item): Bitmap? = load(context, key(item)) {
        val resolver = context.contentResolver
        val uri = folder.uri(item.id)
        if (PhoneFolder.isModel(item.name)) return@load ofModel(context, item) { resolver.openInputStream(uri) ?: throw IOException() }
        val stored = (resolver.openInputStream(uri) ?: throw IOException()).use(GCodePicture::read)?.let(::decode)
        if (stored != null || item.size > DRAW_LIMIT) return@load stored
        // No picture inside: draw the print lines from above.
        val copy = File(context.cacheDir, "file_preview.gcode")
        try {
            (resolver.openInputStream(uri) ?: throw IOException()).use { input -> copy.outputStream().use { input.copyTo(it) } }
            GCodeTopView.render(copy, SIZE)
        } finally {
            copy.delete()
        }
    }

    private fun ofModel(context: Context, item: PhoneFolder.Item, open: () -> java.io.InputStream): Bitmap? {
        if (item.size > MODEL_LIMIT) return null
        val copy = File(context.cacheDir, "file_preview.model")
        return try {
            open().use { input -> copy.outputStream().use { input.copyTo(it) } }
            if (item.name.endsWith(".stl", ignoreCase = true)) MeshPicture.stl(copy, SIZE)
            else MeshPicture.stored3mf(copy)?.let(::decode)
                ?: if (copy.length() > MESH_3MF_LIMIT) null else MeshPicture.mesh3mf(copy, SIZE)
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            Log.w("FilePreviews", "Model could not be drawn", error)
            null
        } catch (error: OutOfMemoryError) {
            null
        } finally {
            copy.delete()
        }
    }

    private suspend fun load(context: Context, key: String, read: suspend () -> Bitmap?): Bitmap? {
        memory[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            turn.withLock {
                memory[key]?.let { return@withLock it }
                if (key in without) return@withLock null
                val folder = File(context.cacheDir, "file_previews").apply { mkdirs() }
                val file = File(folder, hash(key) + ".png")
                val image = if (file.length() > 0) BitmapFactory.decodeFile(file.path) else try {
                    val found = read()
                    if (found == null) without += key
                    else {
                        file.outputStream().use { found.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        tidy(folder)
                    }
                    found
                } catch (error: IOException) {
                    // Not reachable right now: try again the next time the row appears.
                    Log.w("FilePreviews", "No preview", error)
                    null
                }
                image?.also { memory.put(key, it) }
            }
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (inSampleSize * 2) >= SIZE) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun tidy(folder: File) {
        val files = folder.listFiles() ?: return
        if (files.size > KEEP) files.sortedBy { it.lastModified() }.take(files.size - KEEP * 3 / 4).forEach { it.delete() }
    }

    private fun hash(key: String) = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    private val QUIET = setOf(Cc2Phase.HEATING, Cc2Phase.HOMING, Cc2Phase.LEVELING, Cc2Phase.PREPARING)
}
