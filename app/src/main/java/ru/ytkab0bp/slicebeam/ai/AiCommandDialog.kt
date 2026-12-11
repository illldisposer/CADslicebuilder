package ru.ytkab0bp.slicebeam.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.utils.ViewUtils

/** CADslicebuilder: text field for edit requests, preview of the understood commands, then execute. */
@Composable
internal fun AiCommandDialog(
    onDismiss: () -> Unit,
    onExecute: (List<AiCommand>) -> Unit,
) {
    val context = LocalContext.current
    var request by remember { mutableStateOf("") }
    var commands by remember { mutableStateOf<List<AiCommand>>(emptyList()) }
    var status by remember { mutableStateOf("Beispiel: „10 mm höher und mittig ein 5-mm-Loch bohren“") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1f) }
    var offerDownload by remember { mutableStateOf(false) }

    fun understand() {
        commands = emptyList()
        offerDownload = false
        val quick = AiCommandParser.parse(request)
        if (quick.isNotEmpty()) {
            commands = quick
            status = "Verstanden:"
            return
        }
        if (!AiLocalModel.isDownloaded(context)) {
            status = "Das habe ich ohne KI-Modell nicht verstanden. Für freiere Sätze das Offline-Modell laden (einmalig ca. 1,6 GB, WLAN empfohlen)."
            offerDownload = true
            return
        }
        busy = true
        status = "KI denkt nach …"
        val text = request
        Thread {
            val result = runCatching { AiLocalModel.interpret(context, text) }
            ViewUtils.postOnMainThread {
                busy = false
                result.onSuccess {
                    commands = it
                    status = if (it.isEmpty()) "Nicht verstanden. Bitte mit Maßen formulieren, z. B. „Breite auf 50 mm“." else "Verstanden:"
                }.onFailure { status = "KI-Fehler: " + (it.message ?: it.javaClass.simpleName) }
            }
        }.start()
    }

    fun download() {
        busy = true
        offerDownload = false
        progress = 0f
        status = "Lade KI-Modell …"
        Thread {
            val result = runCatching {
                AiLocalModel.download(context) { p -> ViewUtils.postOnMainThread { progress = p } }
            }
            ViewUtils.postOnMainThread {
                busy = false
                progress = -1f
                result.onSuccess {
                    status = "KI-Modell bereit."
                    understand()
                }.onFailure {
                    status = "Download fehlgeschlagen: " + (it.message ?: "") + ". Nochmal versuchen setzt fort."
                    offerDownload = true
                }
            }
        }.start()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("KI-Befehl") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = request,
                    onValueChange = { request = it; commands = emptyList() },
                    label = { Text("Was soll ich ändern?") },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(status, style = MaterialTheme.typography.bodyMedium)
                if (progress >= 0f) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(progress * 100).toInt()} %")
                }
                for (command in commands) Text("• " + command.describe())
                if (commands.isNotEmpty()) {
                    Text(
                        "Rückgängig geht danach mit dem normalen Rückgängig-Knopf.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            when {
                commands.isNotEmpty() -> TextButton(onClick = { onExecute(commands) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Ausführen")
                }
                offerDownload -> TextButton(onClick = { download() }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Modell laden")
                }
                else -> TextButton(
                    onClick = { understand() },
                    enabled = !busy && request.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Verstehen") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy || progress < 0f, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Abbrechen")
            }
        },
    )
}
