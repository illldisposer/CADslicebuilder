package ru.ytkab0bp.slicebeam.utils

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CADslicebuilder: keeps the last edited projects as 3MF in app storage.
 * Saved a few seconds after each model change (one file per app session, newest 20 kept).
 */
object ProjectHistory {
    private const val KEEP = 20
    private const val DELAY_MS = 4000L
    private val sessionStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    private var pending: Runnable? = null
    private val holds = java.util.concurrent.atomic.AtomicInteger(0)

    /** Slicing or sending in progress: no autosave until release(). */
    @JvmStatic fun hold() { holds.incrementAndGet() }
    @JvmStatic fun release() { if (holds.decrementAndGet() < 0) holds.set(0) }
    private fun busy() = holds.get() > 0
    private var offeredOnStart = false

    fun dir(context: Context): File = File(context.filesDir, "projects").apply { mkdirs() }

    fun list(context: Context): List<File> =
        dir(context).listFiles { f -> f.isFile && f.name.endsWith(".3mf") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun displayName(file: File): String = file.nameWithoutExtension.substringAfter("__", file.nameWithoutExtension).replace('_', ' ')

    /** Called after every model edit; debounced so slow 3MF writing does not run on each tap. */
    fun scheduleAutosave(bed: BedFragment) {
        pending?.let { ViewUtils.getUiHandler().removeCallbacks(it) }
        lateinit var task: Runnable
        task = Runnable {
            if (busy()) { pending = task; ViewUtils.postOnMainThread(task, DELAY_MS); return@Runnable }
            save(bed)
        }
        pending = task
        ViewUtils.postOnMainThread(task, DELAY_MS)
    }

    private fun save(bed: BedFragment) {
        val context = bed.getContext() ?: return
        val glView = bed.glView ?: return
        glView.queueEvent {
            runCatching {
                val model = glView.renderer.model ?: return@runCatching
                if (model.objectsCount <= 0) return@runCatching
                val rawName = model.getObjectName(0) ?: "Projekt"
                val name = rawName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").take(40).ifBlank { "Projekt" }
                val directory = dir(context)
                // One file per session: replace the previous save of this session.
                directory.listFiles { f -> f.name.startsWith(sessionStamp + "__") }?.forEach { it.delete() }
                val target = File(directory, sessionStamp + "__" + name + ".3mf")
                val temp = File(directory, "." + target.name + ".tmp")
                if (busy()) return@runCatching
                // Eigene Konfigurationsdatei: die Slice-/Sende-Konfiguration wird nie angefasst.
                val cfg = File(directory, ".autosave_config.ini")
                SliceBeam.genConfigTo(cfg)
                model.export3mf(cfg.absolutePath, temp.absolutePath)
                if (!temp.renameTo(target)) temp.delete()
                list(context).drop(KEEP).forEach { it.delete() }
            }.onFailure { android.util.Log.w("ProjectHistory", "Autosave failed", it) }
        }
    }

    /** Once per app start: offer to reopen the last project when the plate is empty. */
    fun offerLastOnStart(bed: BedFragment) {
        if (offeredOnStart) return
        offeredOnStart = true
        val context = bed.getContext() ?: return
        val last = list(context).firstOrNull() ?: return
        val glView = bed.glView ?: return
        glView.queueEvent {
            val empty = (glView.renderer.model?.objectsCount ?: 0) == 0
            if (!empty) return@queueEvent
            ViewUtils.postOnMainThread {
                val event = NeedSnackbarEvent(tr("Letztes Projekt: ") + displayName(last))
                event.buttonTitle = tr("Öffnen")
                event.buttonClick = android.view.View.OnClickListener { bed.loadModel(last, true) }
                SliceBeam.EVENT_BUS.fireEvent(event)
            }
        }
    }

    fun showDialog(bed: BedFragment) {
        if (!bed.canShowWorkspaceComposeDialog()) return
        bed.showWorkspaceComposeDialog { dismiss -> RecentProjectsDialog(bed, dismiss) }
    }
}

@Composable
private fun RecentProjectsDialog(bed: BedFragment, onDismiss: () -> Unit) {
    val context = bed.getContext() ?: return
    var files by remember { mutableStateOf(ProjectHistory.list(context)) }
    val format = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", ru.ytkab0bp.slicebeam.utils.AppLanguage.current.locale) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Letzte Projekte")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                if (files.isEmpty()) Text(tr("Noch keine Projekte gespeichert. Jede Bearbeitung wird ab jetzt automatisch gesichert."))
                for (file in files) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onDismiss(); bed.loadModel(file, true) }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(ProjectHistory.displayName(file), style = MaterialTheme.typography.bodyLarge)
                            Text(format.format(Date(file.lastModified())) + " · " + (file.length() / 1024) + " KB",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { file.delete(); files = ProjectHistory.list(context) }) { Text(tr("Löschen")) }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Schließen")) } },
    )
}
