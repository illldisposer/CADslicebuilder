package ru.ytkab0bp.slicebeam.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.printer.Cc2Bridge
import ru.ytkab0bp.slicebeam.printer.Cc2Camera
import ru.ytkab0bp.slicebeam.printer.Cc2Explorer
import ru.ytkab0bp.slicebeam.printer.Cc2Monitor
import ru.ytkab0bp.slicebeam.printer.Cc2Phase
import ru.ytkab0bp.slicebeam.printer.Cc2StartPlan
import ru.ytkab0bp.slicebeam.printer.Cc2Status
import ru.ytkab0bp.slicebeam.printer.Cc2TemperaturePolicy
import ru.ytkab0bp.slicebeam.printer.Cc2Timelapse
import ru.ytkab0bp.slicebeam.printer.Cc2WindowPolicy.Window
import kotlin.math.roundToInt

/** Everything the printer connection shows: start question, print window and the small floating button. */
@Composable
internal fun PrinterOverlay() {
    if (!Cc2Monitor.configured) return
    val start = Cc2Monitor.start
    when {
        start != null -> StartDialog(start)
        Cc2Explorer.open -> FileExplorer()
        Cc2Monitor.window == Window.OPEN -> PrinterWindow()
        Cc2Monitor.window == Window.MINI -> MiniButton()
    }
}

@Composable
private fun MiniButton() {
    val status = Cc2Monitor.status ?: return
    val open = stringResource(R.string.PrinterOpenWindow)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val margin = with(density) { 12.dp.toPx() }
        var x by rememberSaveable { mutableFloatStateOf(margin) }
        var y by rememberSaveable { mutableFloatStateOf(with(density) { 150.dp.toPx() }) }
        var width by remember { mutableFloatStateOf(0f) }
        var height by remember { mutableFloatStateOf(0f) }
        val maxX = (constraints.maxWidth - width).coerceAtLeast(0f)
        val maxY = (constraints.maxHeight - height).coerceAtLeast(0f)
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset { IntOffset(x.coerceIn(0f, maxX).roundToInt(), y.coerceIn(0f, maxY).roundToInt()) }
                .pointerInput(maxX, maxY) {
                    width = size.width.toFloat()
                    height = size.height.toFloat()
                    detectDragGestures { change, drag ->
                        change.consume()
                        x = (x + drag.x).coerceIn(0f, maxX)
                        y = (y + drag.y).coerceIn(0f, maxY)
                    }
                }
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClickLabel = open) { Cc2Monitor.openWindow() }
                .heightIn(min = 48.dp),
        ) {
            // The camera stays visible while a print is running, also with the window minimized.
            val camera = cameraPicture(Cc2Monitor.cameraHost, Cc2Monitor.foreground && status.phase.active)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (camera != null) Image(
                    camera, stringResource(R.string.PrinterCamera),
                    Modifier.padding(6.dp).width(148.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)),
                    contentScale = ContentScale.Crop,
                )
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(miniText(status), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun miniText(status: Cc2Status): String = when {
    Cc2Monitor.link is Cc2Monitor.Link.Offline -> stringResource(R.string.PrinterOffline)
    status.phase == Cc2Phase.PRINTING && status.remainingSeconds > 0 ->
        stringResource(R.string.PrinterMiniProgress, status.progress, duration(status.remainingSeconds))
    status.phase == Cc2Phase.PRINTING -> "${status.progress} %"
    else -> stringResource(phaseText(status.phase))
}

@Composable
internal fun duration(seconds: Int): String {
    val minutes = (seconds + 59) / 60
    return if (minutes >= 60) stringResource(R.string.PrinterHoursMinutes, minutes / 60, minutes % 60)
    else stringResource(R.string.PrinterMinutes, minutes)
}

private fun phaseText(phase: Cc2Phase): Int = when (phase) {
    Cc2Phase.IDLE -> R.string.PrinterPhaseIdle
    Cc2Phase.BUSY -> R.string.PrinterPhaseBusy
    Cc2Phase.PREPARING -> R.string.PrinterPhasePreparing
    Cc2Phase.HEATING -> R.string.PrinterPhaseHeating
    Cc2Phase.HOMING -> R.string.PrinterPhaseHoming
    Cc2Phase.LEVELING -> R.string.PrinterPhaseLeveling
    Cc2Phase.PRINTING -> R.string.PrinterPhasePrinting
    Cc2Phase.PAUSING -> R.string.PrinterPhasePausing
    Cc2Phase.PAUSED -> R.string.PrinterPhasePaused
    Cc2Phase.RESUMING -> R.string.PrinterPhaseResuming
    Cc2Phase.STOPPING -> R.string.PrinterPhaseStopping
    Cc2Phase.STOPPED -> R.string.PrinterPhaseStopped
    Cc2Phase.FINISHED -> R.string.PrinterPhaseFinished
    Cc2Phase.EMERGENCY -> R.string.PrinterPhaseEmergency
}

private enum class Ask { NOZZLE, BED, CANCEL }

@Composable
private fun PrinterWindow() {
    val status = Cc2Monitor.status
    val active = status?.phase?.active == true
    var ask by remember { mutableStateOf<Ask?>(null) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val camera = cameraPicture(Cc2Monitor.cameraHost, Cc2Monitor.foreground)
    Dialog(
        onDismissRequest = Cc2Monitor::minimize,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (active) R.string.PrinterCurrentPrint else R.string.MenuPrinter),
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = Cc2Monitor::minimize, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (active) R.string.PrinterMinimize else R.string.PrinterClose))
                    }
                }
                CameraBox(camera, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
                    fullScreen = true
                }
                LinkLine()
                if (status != null) {
                    JobSection(status)
                    TemperatureSection(status) { ask = it }
                    ErrorLines(status)
                    ButtonSection(status) { ask = Ask.CANCEL }
                }
                Cc2Monitor.notice?.let { NoticeText(it) }
            }
        }
        if (fullScreen) Dialog(
            onDismissRequest = { fullScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) { CameraBox(camera, Modifier.fillMaxSize()) { fullScreen = false } }
        when (ask) {
            Ask.NOZZLE, Ask.BED -> if (status != null) TemperatureDialog(status, ask == Ask.NOZZLE) { ask = null }
            Ask.CANCEL -> AlertDialog(
                onDismissRequest = { ask = null },
                title = { Text(stringResource(R.string.PrinterCancelTitle)) },
                text = { Text(stringResource(R.string.PrinterCancelMessage)) },
                confirmButton = {
                    TextButton(onClick = { ask = null; Cc2Monitor.cancelPrint() }) {
                        Text(stringResource(R.string.PrinterCancelConfirm), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { ask = null }) { Text(stringResource(R.string.PrinterKeepPrinting)) }
                },
            )
            null -> Unit
        }
    }
}

@Composable
private fun LinkLine() {
    when (val link = Cc2Monitor.link) {
        Cc2Monitor.Link.Online -> Unit
        Cc2Monitor.Link.Connecting -> Text(stringResource(R.string.PrinterConnecting))
        is Cc2Monitor.Link.Offline -> Column {
            Text(stringResource(link.message), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = Cc2Monitor::reconnect, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.PrinterRetry))
            }
        }
    }
}

@Composable
private fun JobSection(status: Cc2Status) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(phaseText(status.phase)), style = MaterialTheme.typography.titleMedium)
        if (!status.phase.active && status.phase != Cc2Phase.FINISHED && status.phase != Cc2Phase.STOPPED) return@Column
        if (status.fileName.isNotEmpty()) {
            Text(status.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { status.progress / 100f }, modifier = Modifier.fillMaxWidth())
        val parts = buildList {
            add("${status.progress} %")
            if (status.layer > 0) add(
                if (status.totalLayers > 0) stringResource(R.string.PrinterLayerOf, status.layer, status.totalLayers)
                else stringResource(R.string.PrinterLayer, status.layer),
            )
            if (status.phase.active && status.remainingSeconds > 0) {
                add(stringResource(R.string.PrinterRemaining, duration(status.remainingSeconds)))
            }
        }
        Text(parts.joinToString("  ·  "))
    }
}

@Composable
private fun TemperatureSection(status: Cc2Status, onChange: (Ask) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TemperatureTile(R.string.PrinterNozzle, status.nozzle, status.nozzleTarget, Modifier.weight(1f)) { onChange(Ask.NOZZLE) }
        TemperatureTile(R.string.PrinterBed, status.bed, status.bedTarget, Modifier.weight(1f)) { onChange(Ask.BED) }
        TemperatureTile(R.string.PrinterChamber, status.chamber, null, Modifier.weight(1f), null)
    }
}

@Composable
private fun TemperatureTile(label: Int, current: Int?, target: Int?, modifier: Modifier, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(12.dp)
    val base = modifier.clip(shape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
    Column(
        (if (onClick != null) base.clickable(onClickLabel = stringResource(R.string.PrinterChange), onClick = onClick) else base)
            .heightIn(min = 84.dp).padding(10.dp),
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(current?.let { "$it °C" } ?: "–", style = MaterialTheme.typography.titleMedium)
        if (target != null) Text(
            if (target > 0) stringResource(R.string.PrinterTarget, target) else stringResource(R.string.PrinterTargetOff),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun TemperatureDialog(status: Cc2Status, nozzle: Boolean, onClose: () -> Unit) {
    val current = if (nozzle) status.nozzleTarget else status.bedTarget
    val printing = status.phase.active
    val allowed = Cc2TemperaturePolicy.allowed(nozzle, printing)
    var text by rememberSaveable { mutableStateOf(current.toString()) }
    val value = text.toIntOrNull()?.takeIf { it in allowed }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (nozzle) R.string.PrinterNozzle else R.string.PrinterBed)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter(Char::isDigit).take(3) },
                    singleLine = true,
                    isError = value == null,
                    label = { Text(stringResource(R.string.PrinterNewTarget, current)) },
                    supportingText = { Text(stringResource(R.string.PrinterRange, allowed.first, allowed.last)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (printing) Text(stringResource(R.string.PrinterTemperatureHint))
            }
        },
        confirmButton = {
            TextButton(
                enabled = value != null && value != current,
                onClick = { value?.let { Cc2Monitor.setTemperature(nozzle, it) }; onClose() },
            ) { Text(stringResource(R.string.PrinterApply)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun ErrorLines(status: Cc2Status) {
    if (status.errors.isNotEmpty()) Text(
        stringResource(R.string.PrinterReportsError, status.errors.joinToString()),
        color = MaterialTheme.colorScheme.error,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonSection(status: Cc2Status, onCancel: () -> Unit) {
    val ready = !Cc2Monitor.busy && Cc2Monitor.link == Cc2Monitor.Link.Online
    val tall = Modifier.heightIn(min = 48.dp)
    if (status.phase.active) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.phase == Cc2Phase.PAUSED) {
                Button(onClick = { Cc2Monitor.resume() }, enabled = ready, modifier = tall.weight(1f)) {
                    Text(stringResource(R.string.PrinterResume))
                }
            } else {
                Button(
                    onClick = { Cc2Monitor.pause() },
                    enabled = ready && status.phase == Cc2Phase.PRINTING, modifier = tall.weight(1f),
                ) { Text(stringResource(R.string.PrinterPause)) }
            }
            OutlinedButton(
                onClick = onCancel, enabled = ready && status.phase != Cc2Phase.STOPPING, modifier = tall.weight(1f),
            ) { Text(stringResource(R.string.PrinterCancel)) }
        }
    }
    if (status.phase == Cc2Phase.PRINTING) {
        Text(stringResource(R.string.PrinterSpeed), style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.PrinterSpeedSilent, R.string.PrinterSpeedNormal, R.string.PrinterSpeedSport, R.string.PrinterSpeedMax)
                .forEachIndexed { mode, label ->
                    OutlinedButton(onClick = { Cc2Monitor.setSpeed(mode) }, enabled = ready, modifier = tall) {
                        Text(stringResource(label))
                    }
                }
        }
    }
    status.light?.let { on ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.PrinterLight), Modifier.weight(1f))
            Switch(checked = on, enabled = ready, onCheckedChange = { Cc2Monitor.setLight(it) })
        }
    }
    WatchSwitches()
    if (Cc2Monitor.busy) Text(stringResource(R.string.PrinterWorking))
}

/** Message at the end of the print and time-lapse. Both keep running while the app is in the background. */
@Composable
private fun WatchSwitches() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && Cc2Monitor.notify && Cc2Monitor.status?.phase?.active == true) {
            asked = true
            askIfNeeded()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.PrinterNotifySwitch), Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = Cc2Monitor.notify, onCheckedChange = { Cc2Monitor.changeNotify(it); if (it) askIfNeeded() })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.PrinterTimelapseSwitch))
            if (Cc2Monitor.timelapse) Text(
                stringResource(R.string.PrinterTimelapseCount, Cc2Timelapse.frames),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = Cc2Monitor.timelapse, onCheckedChange = { Cc2Monitor.changeTimelapse(it); if (it) askIfNeeded() })
    }
    BridgeSwitch { askIfNeeded() }
}

/** Shows the printer to Claude through the user's own small server. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BridgeSwitch(onEnabled: () -> Unit) {
    val context = LocalContext.current
    var confirmNew by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable(Cc2Bridge.server) { mutableStateOf(Cc2Bridge.server) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    fun copy(text: String, secret: Boolean) {
        val clip = ClipData.newPlainText("CADslicebuilder", text)
        if (secret && Build.VERSION.SDK_INT >= 33) clip.description.extras =
            PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        Toast.makeText(context, R.string.PrinterBridgeCopied, Toast.LENGTH_SHORT).show()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.PrinterBridgeSwitch))
            if (Cc2Bridge.enabled) Text(
                stringResource(when {
                    Cc2Bridge.server.isEmpty() -> R.string.PrinterBridgeNoServer
                    Cc2Bridge.state == Cc2Bridge.State.WAITING -> R.string.PrinterBridgeWaiting
                    Cc2Bridge.state == Cc2Bridge.State.OK -> R.string.PrinterBridgeOk
                    Cc2Bridge.state == Cc2Bridge.State.REFUSED -> R.string.PrinterBridgeRefused
                    else -> R.string.PrinterBridgeFailed
                }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = Cc2Bridge.enabled, onCheckedChange = { Cc2Monitor.changeBridge(it); if (it) onEnabled() })
    }
    if (!Cc2Bridge.enabled) return
    Text(
        stringResource(R.string.PrinterBridgeInfo),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Cc2Bridge.GUIDE))) }
        }) { Text(stringResource(R.string.PrinterBridgeGuide)) }
        OutlinedButton(onClick = { copy(Cc2Bridge.fingerprint, false) }) { Text(stringResource(R.string.PrinterBridgeId)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = server, onValueChange = { server = it; invalid = false }, modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.PrinterBridgeServer)) }, singleLine = true, isError = invalid,
        )
        TextButton(
            enabled = server.isNotBlank() && server != Cc2Bridge.server,
            onClick = { invalid = !Cc2Monitor.changeBridgeServer(server); if (!invalid) server = Cc2Bridge.server },
        ) { Text(stringResource(android.R.string.ok)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = Cc2Bridge.address.isNotEmpty(), onClick = { copy(Cc2Bridge.address, true) }) {
            Text(stringResource(R.string.PrinterBridgeCopy))
        }
        TextButton(onClick = { confirmNew = true }) { Text(stringResource(R.string.PrinterBridgeNew)) }
    }
    if (confirmNew) AlertDialog(
        onDismissRequest = { confirmNew = false },
        text = { Text(stringResource(R.string.PrinterBridgeNewAsk)) },
        confirmButton = { TextButton(onClick = { Cc2Bridge.newKey(); confirmNew = false }) { Text(stringResource(R.string.PrinterBridgeNew)) } },
        dismissButton = { TextButton(onClick = { confirmNew = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun NoticeText(notice: Cc2Monitor.Notice) {
    val text = if (notice.detail.isEmpty()) stringResource(notice.message) else stringResource(notice.message, notice.detail)
    Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun StartDialog(request: Cc2Monitor.StartRequest) {
    var leveling by rememberSaveable { mutableStateOf(true) }
    val step = request.step
    val warning = request.slots.any { it.fit != Cc2StartPlan.Fit.OK }
    val missing = request.slots.any { it.fit == Cc2StartPlan.Fit.MISSING }
    AlertDialog(
        onDismissRequest = { if (step != Cc2Monitor.StartRequest.Step.STARTING) Cc2Monitor.dismissStart() },
        title = { Text(stringResource(R.string.PrinterStartTitle)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.PrinterStartUploaded, request.fileName))
                request.slots.forEach { slot ->
                    Text(slotText(slot), color = if (slot.fit == Cc2StartPlan.Fit.OK) Color.Unspecified else MaterialTheme.colorScheme.error)
                }
                when (step) {
                    Cc2Monitor.StartRequest.Step.CHECKING -> Text(stringResource(R.string.PrinterStartChecking))
                    Cc2Monitor.StartRequest.Step.STARTING -> Text(stringResource(R.string.PrinterStartRunning))
                    Cc2Monitor.StartRequest.Step.READY -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.PrinterStartLeveling), Modifier.weight(1f))
                            Switch(checked = leveling, onCheckedChange = { leveling = it })
                        }
                        Text(stringResource(R.string.PrinterStartPlateEmpty), fontWeight = FontWeight.Bold)
                    }
                    Cc2Monitor.StartRequest.Step.FAILED -> {
                        request.notice?.let { NoticeText(it) }
                        Text(stringResource(R.string.PrinterStartFallback))
                    }
                }
            }
        },
        confirmButton = {
            if (step == Cc2Monitor.StartRequest.Step.READY && !missing) {
                TextButton(onClick = { Cc2Monitor.confirmStart(leveling) }) {
                    Text(stringResource(if (warning) R.string.PrinterStartAnyway else R.string.PrinterStartConfirm))
                }
            } else if (step == Cc2Monitor.StartRequest.Step.FAILED) {
                TextButton(onClick = Cc2Monitor::dismissStart) { Text(stringResource(android.R.string.ok)) }
            }
        },
        dismissButton = {
            if (step == Cc2Monitor.StartRequest.Step.READY || step == Cc2Monitor.StartRequest.Step.CHECKING) {
                TextButton(onClick = Cc2Monitor::dismissStart) { Text(stringResource(R.string.PrinterStartLater)) }
            }
        },
    )
}

@Composable
private fun slotText(slot: Cc2StartPlan.Slot): String {
    val tray = slot.tray?.let { it.name.ifEmpty { it.type } }.orEmpty().ifEmpty { "?" }
    val sliced = slot.material.ifEmpty { "?" }
    return when (slot.fit) {
        Cc2StartPlan.Fit.OK -> stringResource(R.string.PrinterSlotOk, slot.tool, slot.tool + 1, tray)
        Cc2StartPlan.Fit.OTHER_MATERIAL -> stringResource(R.string.PrinterSlotOther, slot.tool, slot.tool + 1, tray, sliced)
        Cc2StartPlan.Fit.EMPTY -> stringResource(R.string.PrinterSlotEmpty, slot.tool, slot.tool + 1)
        Cc2StartPlan.Fit.MISSING -> stringResource(R.string.PrinterSlotMissing, slot.tool, slot.tool + 1)
    }
}

@Composable
private fun CameraBox(picture: ImageBitmap?, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.PrinterCamera)
    Box(modifier.background(Color.Black).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        if (picture != null) Image(picture, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text(
            stringResource(Cc2Camera.problem?.text ?: R.string.PrinterCameraWaiting),
            Modifier.padding(16.dp), color = Color.White, textAlign = TextAlign.Center,
        )
    }
}

/** Live picture from the shared camera connection; null while there is none. */
@Composable
private fun cameraPicture(host: String, enabled: Boolean): ImageBitmap? {
    DisposableEffect(host, enabled) {
        val used = enabled && host.isNotEmpty()
        if (used) Cc2Camera.acquire(host)
        onDispose { if (used) Cc2Camera.release() }
    }
    return Cc2Camera.picture
}
