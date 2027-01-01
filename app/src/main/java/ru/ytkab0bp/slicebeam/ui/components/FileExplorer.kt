package ru.ytkab0bp.slicebeam.ui.components

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.printer.Cc2Explorer
import ru.ytkab0bp.slicebeam.printer.Cc2Explorer.Side
import ru.ytkab0bp.slicebeam.printer.Cc2Monitor
import ru.ytkab0bp.slicebeam.printer.Cc2Storage
import ru.ytkab0bp.slicebeam.printer.FilePreviews
import ru.ytkab0bp.slicebeam.printer.PhoneFolder
import ru.ytkab0bp.slicebeam.ui.FittingText
import ru.ytkab0bp.slicebeam.utils.AppLanguage
import ru.ytkab0bp.slicebeam.utils.tr
import android.graphics.Bitmap
import java.text.DateFormat
import java.util.Date

/** Files on the printer and on the phone, with copying in both directions. */
@Composable
internal fun FileExplorer() {
    if (!Cc2Explorer.open) return
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var askDelete by remember { mutableStateOf(false) }
    var copyAfterChoice by remember { mutableStateOf(false) }
    var tiles by remember { mutableStateOf(FilePreviews.tiles) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            Cc2Explorer.folderChosen(context, uri)
            if (copyAfterChoice && Cc2Explorer.folder != null) Cc2Explorer.copyToPhone(context)
        }
        copyAfterChoice = false
    }
    val busy = Cc2Explorer.busy
    LaunchedEffect(Cc2Explorer.side) { query = "" }
    Dialog(
        onDismissRequest = {
            if (Cc2Explorer.side == Side.PHONE && Cc2Explorer.path.isNotEmpty()) Cc2Explorer.up(context) else Cc2Explorer.close()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.padding(12.dp).widthIn(max = 720.dp).fillMaxSize(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.MenuFiles), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { tiles = !tiles; FilePreviews.tiles = tiles }) {
                        Icon(
                            painterResource(if (tiles) R.drawable.list_outline_28 else R.drawable.grid_layout_outline_28),
                            tr(if (tiles) "Als Liste anzeigen" else "Große Vorschaubilder anzeigen"),
                        )
                    }
                    TextButton(onClick = Cc2Explorer::close, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.PrinterClose))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(R.string.FilesOnPrinter, Cc2Explorer.side == Side.PRINTER, !busy) { Cc2Explorer.switchTo(context, Side.PRINTER) }
                    Choice(R.string.FilesOnPhone, Cc2Explorer.side == Side.PHONE, !busy) { Cc2Explorer.switchTo(context, Side.PHONE) }
                }
                if (Cc2Explorer.side == Side.PRINTER) PrinterPlaces(busy) else PhonePlaces(busy) { picker.launch(null) }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text(stringResource(R.string.FilesSearch)) }, modifier = Modifier.fillMaxWidth(),
                )
                FileList(query.trim(), tiles, Modifier.weight(1f))
                Cc2Explorer.message?.let { MessageText(it) }
                val transfer = Cc2Explorer.transfer
                if (transfer != null) {
                    Text(
                        if (transfer.forPrint) stringResource(R.string.FilesPreparing, transfer.name)
                        else stringResource(R.string.FilesTransfer, transfer.index, transfer.count, transfer.name),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(progress = { transfer.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = Cc2Explorer::stop, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(android.R.string.cancel))
                    }
                } else Actions(
                    onCopyToPhone = {
                        if (Cc2Explorer.folder == null) {
                            copyAfterChoice = true
                            picker.launch(null)
                        } else Cc2Explorer.copyToPhone(context)
                    },
                    onDelete = { askDelete = true },
                )
            }
        }
        if (askDelete) AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(stringResource(R.string.FilesDeleteTitle)) },
            text = { Text(stringResource(R.string.FilesDeleteMessage, Cc2Explorer.selected.size)) },
            confirmButton = {
                TextButton(onClick = { askDelete = false; Cc2Explorer.deleteSelected(context) }) {
                    Text(stringResource(R.string.FilesDelete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun RowScope.Choice(label: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.weight(1f).heightIn(min = 48.dp)
    if (selected) Button(onClick = onClick, enabled = enabled, modifier = modifier) { ChoiceLabel(label) }
    else OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) { ChoiceLabel(label) }
}

@Composable
private fun ChoiceLabel(label: Int) = FittingText(
    stringResource(label), LocalContentColor.current, MaterialTheme.typography.labelLarge.fontSize,
    MaterialTheme.typography.labelLarge.lineHeight, maxLines = 1, fontWeight = MaterialTheme.typography.labelLarge.fontWeight,
)

@Composable
private fun PrinterPlaces(busy: Boolean) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(R.string.FilesInternal, Cc2Explorer.storage == Cc2Storage.LOCAL, !busy) { Cc2Explorer.switchTo(context, Cc2Storage.LOCAL) }
        Choice(R.string.FilesUsb, Cc2Explorer.storage == Cc2Storage.USB, !busy) { Cc2Explorer.switchTo(context, Cc2Storage.USB) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val disk = Cc2Explorer.disk
        Text(
            if (disk == null || Cc2Explorer.storage != Cc2Storage.LOCAL) ""
            else stringResource(R.string.FilesFree, size(disk.free), size(disk.total)),
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
        )
        ReloadButton(busy)
    }
}

@Composable
private fun PhonePlaces(busy: Boolean, onChoose: () -> Unit) {
    val context = LocalContext.current
    if (Cc2Explorer.folder == null) {
        Text(stringResource(R.string.FilesNoFolder))
        Button(onClick = onChoose, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.FilesChooseFolder))
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (Cc2Explorer.path.isNotEmpty()) {
            TextButton(onClick = { Cc2Explorer.up(context) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).weight(1f, fill = false)) {
                Text("← " + Cc2Explorer.path.last().second, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else TextButton(onClick = onChoose, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.FilesChangeFolder))
        }
        ReloadButton(busy)
    }
}

@Composable
private fun ReloadButton(busy: Boolean) {
    val context = LocalContext.current
    TextButton(
        onClick = {
            if (Cc2Monitor.link is Cc2Monitor.Link.Offline) Cc2Monitor.reconnect()
            Cc2Explorer.reload(context)
        },
        enabled = !busy && !Cc2Explorer.loading, modifier = Modifier.heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.FilesReload)) }
}

/** One line or tile of the list. [load] gets its picture; folders have none. */
private class Entry(
    val key: String, val name: String, val details: String, val folder: Boolean, val selected: Boolean,
    val onClick: () -> Unit, val picture: Bitmap? = null, val load: (suspend () -> Bitmap?)? = null,
)

@Composable
private fun FileList(query: String, tiles: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val date = remember(AppLanguage.current) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, AppLanguage.current.locale) }
    val onPrinter = Cc2Explorer.side == Side.PRINTER
    val storage = Cc2Explorer.storage
    val app = context.applicationContext
    val layers = stringResource(R.string.FilesLayers)
    val now = stringResource(R.string.FilesPrintingNow)
    val entries = if (onPrinter) Cc2Explorer.files.filter { it.name.contains(query, ignoreCase = true) }.map { file ->
        val details = buildList {
            if (Cc2Explorer.printing(file.name)) add(now)
            if (file.size > 0) add(Formatter.formatShortFileSize(context, file.size))
            if (file.printSeconds > 0) add(duration(file.printSeconds))
            if (file.layers > 0) add("${file.layers} $layers")
            if (file.created > 0) add(date.format(Date(file.created * 1000)))
        }
        Entry(
            file.name, file.name, details.joinToString(" · "), false, file.name in Cc2Explorer.selected, { Cc2Explorer.toggle(file.name) },
            FilePreviews.ready(FilePreviews.key(storage, file)),
        ) { FilePreviews.ofPrinter(app, storage, file) }
    } else Cc2Explorer.items.filter { it.name.contains(query, ignoreCase = true) }.map { item ->
        if (item.folder) Entry(item.id, item.name, "", true, false, { Cc2Explorer.enter(context, item) })
        else {
            val details = buildList {
                if (item.size > 0) add(Formatter.formatShortFileSize(context, item.size))
                if (item.modified > 0) add(date.format(Date(item.modified)))
            }
            val folder = Cc2Explorer.folder
            Entry(
                item.id, item.name, details.joinToString(" · "), false, item.id in Cc2Explorer.selected, { Cc2Explorer.toggle(item.id) },
                FilePreviews.ready(FilePreviews.key(item)), folder?.let { { FilePreviews.ofPhone(app, it, item) } },
            )
        }
    }
    if (entries.isEmpty()) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (Cc2Explorer.loading) Text(stringResource(R.string.FilesLoading))
            else if (onPrinter) Text(stringResource(R.string.FilesEmpty))
            else if (Cc2Explorer.folder != null) Text(tr("Hier sind keine Druckdateien oder Modelle."))
        }
        return
    }
    if (tiles) LazyVerticalGrid(
        GridCells.Adaptive(136.dp), modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { items(entries, key = { it.key }) { FileTile(it) } }
    else LazyColumn(modifier.fillMaxWidth()) { items(entries, key = { it.key }) { FileRow(it) } }
}

private fun Modifier.entry(entry: Entry): Modifier =
    if (entry.folder) clickable(onClick = entry.onClick)
    else toggleable(value = entry.selected, role = Role.Checkbox) { entry.onClick() }

@Composable
private fun Picture(entry: Entry, modifier: Modifier) {
    val image by produceState(entry.picture, entry.key) { if (value == null) value = entry.load?.invoke() }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val shown = image
        if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(
            painterResource(if (entry.folder) R.drawable.folder_simple_outline_28 else R.drawable.view_in_ar_24), null,
            tint = if (entry.folder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FileRow(entry: Entry) {
    Row(
        Modifier.fillMaxWidth().entry(entry).heightIn(min = 64.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Picture(entry, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (entry.details.isNotEmpty()) Text(entry.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!entry.folder) Checkbox(checked = entry.selected, onCheckedChange = null, modifier = Modifier.padding(8.dp))
    }
    HorizontalDivider()
}

@Composable
private fun FileTile(entry: Entry) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(2.dp, if (entry.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .entry(entry).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            Picture(entry, Modifier.fillMaxWidth().aspectRatio(1f))
            if (!entry.folder) Checkbox(
                checked = entry.selected, onCheckedChange = null,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(6.dp)),
            )
        }
        // The ending is the same everywhere and would only take room here.
        Text(entry.name.removeSuffix(".gcode"), style = MaterialTheme.typography.bodyMedium, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (entry.details.isNotEmpty()) Text(
            entry.details, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(onCopyToPhone: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val selected = Cc2Explorer.selected
    if (selected.isEmpty()) return
    val onPrinter = Cc2Explorer.side == Side.PRINTER
    val ready = !Cc2Explorer.loading
    val models = Cc2Explorer.chosenModels()
    val printFiles = onPrinter || Cc2Explorer.items.none { it.id in selected && PhoneFolder.isModel(it.name) }
    // Several files can be loaded together only when all of them are STL.
    val loadable = models.size == 1 || models.isNotEmpty() && Cc2Explorer.items.all { it.id !in selected || it.name.endsWith(".stl", ignoreCase = true) }
    val locked = onPrinter && selected.all(Cc2Explorer::printing)
    val tall = Modifier.heightIn(min = 48.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.FilesSelected, selected.size), style = MaterialTheme.typography.labelLarge)
        if (printFiles) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.FilesMove), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = Cc2Explorer.deleteAfter, onCheckedChange = { Cc2Explorer.deleteAfter = it })
        }
        if (!printFiles && !loadable) Text(
            tr("Druckdateien und Modelle bitte getrennt auswählen, 3MF-Dateien einzeln."), style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onPrinter) {
                Button(onClick = onCopyToPhone, enabled = ready, modifier = tall) { Text(stringResource(R.string.FilesToPhone)) }
                if (selected.size == 1) OutlinedButton(
                    onClick = { Cc2Explorer.print(context) },
                    enabled = ready && Cc2Monitor.status?.phase?.active != true, modifier = tall,
                ) { Text(stringResource(R.string.FilesPrint)) }
            } else if (loadable) {
                Button(
                    onClick = {
                        Cc2Explorer.close()
                        (context.activity() as? ru.ytkab0bp.slicebeam.MainActivity)?.openModelFiles(models)
                    },
                    enabled = ready, modifier = tall,
                ) { Text(tr("Auf die Druckplatte")) }
            } else if (printFiles) {
                Button(onClick = { Cc2Explorer.copyToPrinter(context) }, enabled = ready, modifier = tall) {
                    Text(stringResource(R.string.FilesToPrinter))
                }
            }
            OutlinedButton(onClick = onDelete, enabled = ready && !locked, modifier = tall) {
                Text(stringResource(R.string.FilesDelete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private tailrec fun android.content.Context.activity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
private fun MessageText(message: Cc2Explorer.Message) {
    val args = message.args.mapIndexed { index, value ->
        // A second argument may be a text resource itself.
        if (index == 1 && value is Int) stringResource(value) else value
    }
    Text(
        stringResource(message.text, *args.toTypedArray()),
        color = if (message.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)
