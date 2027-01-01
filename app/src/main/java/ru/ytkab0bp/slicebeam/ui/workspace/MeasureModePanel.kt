package ru.ytkab0bp.slicebeam.ui.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.utils.Vec3d
import ru.ytkab0bp.slicebeam.view.GLView
import ru.ytkab0bp.slicebeam.view.MeasureModeEventBridge
import java.text.DecimalFormat
import kotlin.math.abs
import ru.ytkab0bp.slicebeam.render.GLRenderer
import ru.ytkab0bp.slicebeam.components.GeneratorDimensionField
import ru.ytkab0bp.slicebeam.utils.PrimitiveSpec

internal data class MeasureReadout(
    val distance: Double,
    val deltaX: Double,
    val deltaY: Double,
    val deltaZ: Double,
)

internal object MeasureReadoutLogic {
    fun fromPoints(pointA: Vec3d?, pointB: Vec3d?): MeasureReadout? {
        if (pointA == null || pointB == null) return null
        return MeasureReadout(
            distance = pointA.distance(pointB),
            deltaX = abs(pointB.x - pointA.x),
            deltaY = abs(pointB.y - pointA.y),
            deltaZ = abs(pointB.z - pointA.z),
        )
    }
}

private data class MeasurePointPair(val pointA: Vec3d?, val pointB: Vec3d?)

/** Compose measurement controls; the GL renderer remains responsible for picking points. */
@Composable
internal fun MeasureModePanel(
    glView: GLView,
    onExit: () -> Unit,
) {
    var points by remember(glView) { mutableStateOf(MeasurePointPair(null, null)) }
    var pinned by remember(glView) { mutableStateOf(glView.renderer.pinnedDimensions) }
    var editing by remember(glView) { mutableStateOf<Int?>(null) }
    fun storePinned(next: List<GLRenderer.PinnedDimension>) {
        pinned = next
        glView.queueEvent {
            glView.renderer.pinnedDimensions = next
            glView.requestRender()
        }
    }
    val currentOnExit by rememberUpdatedState(onExit)
    val numberFormat = remember { DecimalFormat("0.##") }

    DisposableEffect(glView) {
        val eventBridge = MeasureModeEventBridge { event ->
            // Renderer vectors are mutable; keep a stable snapshot for Compose state.
            points = MeasurePointPair(
                pointA = event.pointA?.let { Vec3d(it.x, it.y, it.z) },
                pointB = event.pointB?.let { Vec3d(it.x, it.y, it.z) },
            )
        }
        SliceBeam.EVENT_BUS.registerListener(eventBridge)
        onDispose { SliceBeam.EVENT_BUS.unregisterListener(eventBridge) }
    }

    val readout = MeasureReadoutLogic.fromPoints(points.pointA, points.pointB)
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
            Text(
                text = stringResource(R.string.MeasureTitle),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            MeasureValueRow(
                label = stringResource(R.string.MeasureDistance),
                value = readout?.distance,
                numberFormat = numberFormat,
            )
            MeasureValueRow(
                label = stringResource(R.string.MeasureDeltaX),
                value = readout?.deltaX,
                numberFormat = numberFormat,
            )
            MeasureValueRow(
                label = stringResource(R.string.MeasureDeltaY),
                value = readout?.deltaY,
                numberFormat = numberFormat,
            )
            MeasureValueRow(
                label = stringResource(R.string.MeasureDeltaZ),
                value = readout?.deltaZ,
                numberFormat = numberFormat,
            )

            // CADslicebuilder: keep measurements visible as dimensions on the plate.
            FilledTonalButton(
                onClick = {
                    glView.queueEvent {
                        val added = glView.renderer.pinCurrentMeasurement()
                        val next = glView.renderer.pinnedDimensions
                        glView.requestRender()
                        ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread {
                            pinned = next
                            if (!added) SliceBeam.EVENT_BUS.fireEvent(
                                ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent(R.string.DimensionNeedTwoPoints),
                            )
                        }
                    }
                },
                enabled = readout != null,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) { Text(stringResource(R.string.DimensionPin)) }
            for ((index, dimension) in pinned.withIndex()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${index + 1}: " + stringResource(R.string.MeasureValueMillimeters, numberFormat.format(dimension.length())),
                        modifier = Modifier.weight(1f),
                        fontSize = 14.sp,
                    )
                    androidx.compose.material3.TextButton(onClick = { editing = index }) {
                        Text(stringResource(R.string.DimensionEdit))
                    }
                    androidx.compose.material3.TextButton(onClick = {
                        storePinned(pinned.filterIndexed { i, _ -> i != index })
                    }) { Text(stringResource(R.string.DimensionDelete)) }
                }
            }
            if (pinned.isNotEmpty()) {
                androidx.compose.material3.TextButton(
                    onClick = { storePinned(emptyList()) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.DimensionDeleteAll)) }
            }
            editing?.let { index ->
                val dimension = pinned.getOrNull(index)
                if (dimension != null) {
                    DimensionEditDialog(
                        dimension = dimension,
                        onDismiss = { editing = null },
                        onSave = { updated ->
                            editing = null
                            storePinned(pinned.mapIndexed { i, d -> if (i == index) updated else d })
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = {
                        points = MeasurePointPair(null, null)
                        glView.queueEvent {
                            glView.renderer.clearMeasurePoints()
                            glView.requestRender()
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.ActionClear), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                Button(
                    onClick = {
                        currentOnExit()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.ActionDone), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
    }
}

@Composable
private fun MeasureValueRow(
    label: String,
    value: Double?,
    numberFormat: DecimalFormat,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        Text(
            text = value?.let { stringResource(R.string.MeasureValueMillimeters, numberFormat.format(it)) } ?: "--",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** CADslicebuilder: edit both end points of a pinned dimension in millimetres. */
@Composable
private fun DimensionEditDialog(
    dimension: GLRenderer.PinnedDimension,
    onDismiss: () -> Unit,
    onSave: (GLRenderer.PinnedDimension) -> Unit,
) {
    fun f(v: Double) = PrimitiveSpec.formatNumber(v).replace('.', ',')
    val labels = listOf(
        R.string.DimensionAX, R.string.DimensionAY, R.string.DimensionAZ,
        R.string.DimensionBX, R.string.DimensionBY, R.string.DimensionBZ,
    )
    var values by remember(dimension) {
        mutableStateOf(listOf(dimension.ax, dimension.ay, dimension.az, dimension.bx, dimension.by, dimension.bz).map(::f))
    }
    var error by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.DimensionEdit)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.DimensionEditHelp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (i in labels.indices) {
                    GeneratorDimensionField(label = labels[i], value = values[i], onValueChanged = { text ->
                        values = values.mapIndexed { j, old -> if (j == i) text else old }
                        error = false
                    })
                }
                if (error) Text(stringResource(R.string.DimensionInvalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                val parsed = values.map { PrimitiveSpec.parseMillimetres(it) }
                if (parsed.any { it == null }) {
                    error = true
                } else {
                    val v = parsed.map { it!! }
                    onSave(GLRenderer.PinnedDimension(v[0], v[1], v[2], v[3], v[4], v[5]))
                }
            }) { Text(stringResource(R.string.ActionDone)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
