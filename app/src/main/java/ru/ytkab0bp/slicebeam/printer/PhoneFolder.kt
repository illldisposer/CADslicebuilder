package ru.ytkab0bp.slicebeam.printer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import ru.ytkab0bp.slicebeam.utils.Prefs
import java.io.IOException
import java.util.Locale

/** One folder on the phone that the user shared with the app through Android's folder picker. */
internal class PhoneFolder(private val tree: Uri) {
    data class Item(val id: String, val name: String, val size: Long, val modified: Long, val folder: Boolean)

    val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    /** Sub folders first, then print files and models, newest first. */
    fun list(context: Context, parentId: String): List<Item> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_MIME_TYPE)
        val items = ArrayList<Item>()
        val cursor = context.contentResolver.query(children, columns, null, null, null) ?: throw IOException("no folder")
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(1) ?: continue
                val folder = it.getString(4) == Document.MIME_TYPE_DIR
                if (name.startsWith('.') || !folder && !isGCode(name) && !isModel(name)) continue
                items += Item(it.getString(0), name, if (it.isNull(2)) 0 else it.getLong(2), if (it.isNull(3)) 0 else it.getLong(3), folder)
            }
        }
        return items.sortedWith(compareByDescending<Item> { it.folder }.thenByDescending { it.modified }.thenBy { it.name })
    }

    fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    fun create(context: Context, parentId: String, name: String): Uri =
        DocumentsContract.createDocument(context.contentResolver, uri(parentId), "application/octet-stream", name)
            ?: throw IOException("file not created")

    fun delete(context: Context, uri: Uri): Boolean =
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)

    companion object {
        private const val PREF = "cc2_phone_folder"

        /** The uploader sends G-code only. */
        fun isGCode(name: String): Boolean =
            name.lowercase(Locale.ROOT).let { it.endsWith(".gcode") || it.endsWith(".gco") }

        /** Files that go onto the build plate. */
        fun isModel(name: String): Boolean =
            name.lowercase(Locale.ROOT).let { it.endsWith(".stl") || it.endsWith(".3mf") } && !name.endsWith(".gcode.3mf", ignoreCase = true)

        fun saved(context: Context): PhoneFolder? {
            val uri = Prefs.getPrefs()?.getString(PREF, null)?.let(Uri::parse) ?: return null
            val allowed = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
            return if (allowed) PhoneFolder(uri) else null
        }

        fun choose(context: Context, uri: Uri): PhoneFolder? = try {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            Prefs.getPrefs()?.edit()?.putString(PREF, uri.toString())?.apply()
            PhoneFolder(uri)
        } catch (_: SecurityException) {
            null
        }
    }
}
