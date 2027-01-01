package ru.ytkab0bp.slicebeam.backup

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.theme.ThemesRepo
import ru.ytkab0bp.slicebeam.utils.AppLanguage
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.utils.tr

/** Runs export, import and undo; the "App" screen shows [preview]. */
internal object SettingsFileController {
    var preview by mutableStateOf<List<SettingsChange>?>(null)
        private set
    /** Read in composition, so "undo" appears and disappears by itself. */
    var revision by mutableStateOf(0)
        private set

    fun write(context: Context, uri: Uri) {
        val app = context.applicationContext
        IOUtils.IO_POOL.submit {
            val message = try {
                val text = SettingsFile.export(app)
                // "wt" cuts a longer older file, otherwise its end would stay behind the new text.
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                tr("Einstellungen gespeichert.")
            } catch (error: Exception) {
                Log.e("SettingsFile", "Export failed", error)
                tr("Speichern fehlgeschlagen: {0}", error.localizedMessage ?: error)
            }
            ViewUtils.postOnMainThread { toast(app, message) }
        }
    }

    fun open(context: Context, text: String) {
        val app = context.applicationContext
        IOUtils.IO_POOL.submit {
            val result = runCatching { SettingsFile.compare(app, text) }
            ViewUtils.postOnMainThread {
                result.onSuccess {
                    if (it.isEmpty()) toast(app, tr("Die Datei enthält keine Änderungen.")) else preview = it
                }.onFailure { error ->
                    Log.w("SettingsFile", "Import failed", error)
                    toast(app, if (error is IllegalArgumentException) tr("Zeile {0} der Datei ist nicht lesbar.", error.message)
                        else tr("Die Datei konnte nicht gelesen werden."))
                }
            }
        }
    }

    fun close() { preview = null }

    fun apply(activity: Activity, changes: List<SettingsChange>) {
        preview = null
        val language = AppLanguage.current
        finish(activity, language, SettingsFile.apply(activity, changes),
            tr("{0} Änderungen übernommen.", changes.size))
    }

    fun undo(activity: Activity) {
        val language = AppLanguage.current
        finish(activity, language, SettingsFile.undo(activity), tr("Der Stand vor dem Import ist wieder da."))
    }

    private fun finish(activity: Activity, languageBefore: AppLanguage, done: Boolean, message: String) {
        revision++
        toast(activity, if (done) message else tr("Das hat nicht geklappt. Deine Einstellungen sind unverändert."))
        if (!done) return
        if (AppLanguage.current != languageBefore) {
            // The workspace does not survive a language change, so the app starts again.
            val language = AppLanguage.current
            AppLanguage.select(activity, languageBefore)
            AppLanguage.selectAndRestart(activity, language)
        } else ThemesRepo.invalidate(activity)
    }

    private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

/** Every difference with a check mark; wrong values are listed with the reason and stay out. */
@Composable
internal fun SettingsImportDialog(changes: List<SettingsChange>, onDismiss: () -> Unit, onApply: (List<SettingsChange>) -> Unit) {
    var chosen by remember(changes) { mutableStateOf(changes.indices.filter { changes[it].problem == null }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Diese Einstellungen übernehmen?")) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.65f)) {
                itemsIndexed(changes) { index, change ->
                    if (index == 0 || changes[index - 1].kind != change.kind || changes[index - 1].name != change.name ||
                        changes[index - 1].occurrence != change.occurrence) Text(
                        change.kind + if (change.name.isEmpty()) "" else ": " + change.name + if (change.variant.isEmpty()) "" else " · " + change.variant,
                        Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
                    )
                    val usable = change.problem == null
                    val toggle = { chosen = if (index in chosen) chosen - index else chosen + index }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = usable, role = Role.Checkbox, onClick = toggle),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = index in chosen, enabled = usable, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(if (change.newProfile != null) tr("Neues Profil") else change.label,
                                style = MaterialTheme.typography.bodyLarge)
                            if (change.newProfile == null && (change.old + change.new).isNotEmpty()) Text(
                                short(change.old) + " → " + short(change.new),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            change.problem?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = { onApply(chosen.sorted().map(changes::get)) }) {
                Text(tr("{0} übernehmen", chosen.size))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun short(value: String): String = value.ifEmpty { "–" }.let { if (it.length > 160) it.take(160) + " …" else it }
