package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.components.GeneratorDimensionField
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.utils.DrillKind
import ru.ytkab0bp.slicebeam.utils.DrillSpec
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.PrimitiveShape
import ru.ytkab0bp.slicebeam.utils.PrimitiveSpec
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.io.IOException

/** CADslicebuilder: asks for a basic solid, writes it as STL and adds it to the current plate. */
internal fun showPrimitiveShapeDialog(bed: BedFragment) {
    if (!bed.canShowWorkspaceComposeDialog()) return
    bed.showWorkspaceComposeDialog { dismiss ->
        PrimitiveDialog(
            onDismiss = dismiss,
            onCreate = { spec, shapeLabel ->
                dismiss()
                val cacheDir = bed.getContext()?.cacheDir
                if (cacheDir != null) {
                    IOUtils.IO_POOL.execute {
                        val directory = File(cacheDir, "primitives/" + System.currentTimeMillis())
                        val output = File(directory, spec.fileStem(shapeLabel) + ".stl")
                        try {
                            if (!directory.mkdirs() && !directory.isDirectory) {
                                throw IOException("Could not create " + directory)
                            }
                            spec.write(output)
                            ViewUtils.postOnMainThread { bed.loadModel(output) }
                        } catch (error: Exception) {
                            android.util.Log.e("PrimitiveDialog", "Could not create basic shape", error)
                            if (output.exists()) output.delete()
                            ViewUtils.postOnMainThread {
                                SliceBeam.EVENT_BUS.fireEvent(NeedSnackbarEvent(R.string.PrimitiveFailed))
                            }
                        }
                    }
                }
            },
        )
    }
}

private fun primitiveShapeLabel(shape: PrimitiveShape): Int = when (shape) {
    PrimitiveShape.BOX -> R.string.PrimitiveBox
    PrimitiveShape.CYLINDER -> R.string.PrimitiveCylinder
    PrimitiveShape.SPHERE -> R.string.PrimitiveSphere
    PrimitiveShape.CONE -> R.string.PrimitiveCone
    PrimitiveShape.TUBE -> R.string.PrimitiveTube
}

private fun primitiveFieldLabels(shape: PrimitiveShape): List<Int> = when (shape) {
    PrimitiveShape.BOX -> listOf(R.string.PrimitiveSizeX, R.string.PrimitiveSizeY, R.string.PrimitiveHeight)
    PrimitiveShape.CYLINDER -> listOf(R.string.PrimitiveDiameter, R.string.PrimitiveHeight)
    PrimitiveShape.SPHERE -> listOf(R.string.PrimitiveDiameter)
    PrimitiveShape.CONE -> listOf(
        R.string.PrimitiveBottomDiameter, R.string.PrimitiveTopDiameter, R.string.PrimitiveHeight,
    )
    PrimitiveShape.TUBE -> listOf(
        R.string.PrimitiveOuterDiameter, R.string.PrimitiveInnerDiameter, R.string.PrimitiveHeight,
    )
}

private fun primitiveDefaults(shape: PrimitiveShape): List<String> = when (shape) {
    PrimitiveShape.BOX -> listOf("20", "20", "20")
    PrimitiveShape.CYLINDER -> listOf("20", "20", "")
    PrimitiveShape.SPHERE -> listOf("20", "", "")
    PrimitiveShape.CONE -> listOf("20", "0", "20")
    PrimitiveShape.TUBE -> listOf("20", "16", "20")
}

/** CADslicebuilder: asks for the dimensions of a basic solid that is then added to the plate. */
@Composable
internal fun PrimitiveDialog(
    onDismiss: () -> Unit,
    onCreate: (PrimitiveSpec, String) -> Unit,
) {
    var shape by remember { mutableStateOf(PrimitiveShape.BOX) }
    var first by remember { mutableStateOf("20") }
    var second by remember { mutableStateOf("20") }
    var third by remember { mutableStateOf("20") }
    var errorRes by remember { mutableStateOf(0) }
    val shapeLabel = stringResource(primitiveShapeLabel(shape))
    val labels = primitiveFieldLabels(shape)

    fun select(next: PrimitiveShape) {
        if (next == shape) return
        val defaults = primitiveDefaults(next)
        shape = next
        first = defaults[0]
        second = defaults[1]
        third = defaults[2]
        errorRes = 0
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.PrimitiveTitle)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in listOf(PrimitiveShape.BOX, PrimitiveShape.CYLINDER, PrimitiveShape.SPHERE)) {
                        FilterChip(
                            selected = shape == option,
                            onClick = { select(option) },
                            label = { Text(stringResource(primitiveShapeLabel(option))) },
                            modifier = Modifier.weight(1f).testTag("primitive-shape-" + option.name),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in listOf(PrimitiveShape.CONE, PrimitiveShape.TUBE)) {
                        FilterChip(
                            selected = shape == option,
                            onClick = { select(option) },
                            label = { Text(stringResource(primitiveShapeLabel(option))) },
                            modifier = Modifier.weight(1f).testTag("primitive-shape-" + option.name),
                        )
                    }
                }
                GeneratorDimensionField(label = labels[0], value = first, onValueChanged = { text ->
                    first = text
                    errorRes = 0
                })
                if (labels.size > 1) {
                    GeneratorDimensionField(label = labels[1], value = second, onValueChanged = { text ->
                        second = text
                        errorRes = 0
                    })
                }
                if (labels.size > 2) {
                    GeneratorDimensionField(label = labels[2], value = third, onValueChanged = { text ->
                        third = text
                        errorRes = 0
                    })
                }
                if (errorRes != 0) {
                    Text(stringResource(errorRes), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val a = PrimitiveSpec.parseMillimetres(first)
                    val b = if (shape.fieldCount > 1) PrimitiveSpec.parseMillimetres(second) else 0.0
                    val c = if (shape.fieldCount > 2) PrimitiveSpec.parseMillimetres(third) else 0.0
                    if (a == null || b == null || c == null) {
                        errorRes = R.string.PrimitiveErrorRange
                    } else {
                        val spec = PrimitiveSpec(shape, a, b, c)
                        val problem = spec.problem()
                        if (problem == null) {
                            onCreate(spec, shapeLabel)
                        } else if (problem == PrimitiveSpec.Problem.TUBE_WALL) {
                            errorRes = R.string.PrimitiveErrorTube
                        } else {
                            errorRes = R.string.PrimitiveErrorRange
                        }
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("primitive-create"),
            ) { Text(stringResource(R.string.PrimitiveCreate)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/**
 * CADslicebuilder: hole dialog. Places a new plain hole, printed thread, tap core hole or insert
 * hole by tapping the target, and cuts or discards tools that were placed earlier.
 */
@Composable
internal fun DrillDialog(
    targetName: String?,
    pendingTools: Int,
    onDismiss: () -> Unit,
    onStart: (DrillSpec) -> Unit,
    onApply: () -> Unit,
    onDiscard: () -> Unit,
    onImportTool: () -> Unit = {},
) {
    var kind by remember { mutableStateOf(DrillKind.PLAIN) }
    var sizeIndex by remember { mutableStateOf(2) }
    var finePitch by remember { mutableStateOf(false) }
    var diameter by remember { mutableStateOf("5") }
    var pitch by remember { mutableStateOf("0,5") }
    var clearance by remember { mutableStateOf("0,2") }
    var depth by remember { mutableStateOf("10") }
    var through by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }

    fun format(value: Double): String = PrimitiveSpec.formatNumber(value).replace('.', ',')
    fun applyPreset(nextKind: DrillKind, nextSize: Int, nextFine: Boolean) {
        kind = nextKind
        sizeIndex = nextSize
        finePitch = nextFine
        showError = false
        val p = if (nextFine) DrillSpec.FINE_PITCH[nextSize] else DrillSpec.COARSE_PITCH[nextSize]
        pitch = format(p)
        when (nextKind) {
            DrillKind.TAP_CORE -> diameter = format(DrillSpec.METRIC_SIZES[nextSize] - p)
            DrillKind.INSERT -> diameter = format(DrillSpec.INSERT_HOLE[nextSize])
            else -> Unit
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.DrillTitle)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (pendingTools > 0) {
                    Text(stringResource(R.string.DrillPendingSummary, pendingTools))
                    TextButton(
                        onClick = onApply,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("drill-apply"),
                    ) { Text(stringResource(R.string.DrillApply, pendingTools)) }
                    TextButton(
                        onClick = onDiscard,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("drill-discard"),
                    ) { Text(stringResource(R.string.DrillDiscard)) }
                }
                TextButton(
                    onClick = onImportTool,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("drill-import-tool"),
                ) { Text(stringResource(R.string.DrillImportTool)) }
                if (targetName == null) {
                    Text(
                        stringResource(R.string.DrillSelectTargetHint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(R.string.DrillHelp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(stringResource(R.string.ModelBooleanTargetSummary, targetName))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((option, label) in listOf(
                            DrillKind.PLAIN to R.string.DrillKindPlain,
                            DrillKind.THREAD to R.string.DrillKindThread,
                        )) {
                            FilterChip(
                                selected = kind == option,
                                onClick = { applyPreset(option, sizeIndex, finePitch) },
                                label = { Text(stringResource(label)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((option, label) in listOf(
                            DrillKind.TAP_CORE to R.string.DrillKindTapCore,
                            DrillKind.INSERT to R.string.DrillKindInsert,
                        )) {
                            FilterChip(
                                selected = kind == option,
                                onClick = { applyPreset(option, sizeIndex, finePitch) },
                                label = { Text(stringResource(label)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (kind != DrillKind.PLAIN) {
                        Text(stringResource(R.string.DrillThreadSize), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        for (row in DrillSpec.METRIC_SIZES.indices.chunked(5)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (index in row) {
                                    FilterChip(
                                        selected = sizeIndex == index,
                                        onClick = { applyPreset(kind, index, finePitch) },
                                        label = { Text("M" + format(DrillSpec.METRIC_SIZES[index])) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                for (filler in row.size until 5) {
                                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !finePitch,
                                onClick = { applyPreset(kind, sizeIndex, false) },
                                label = { Text(stringResource(R.string.DrillPitchCoarse)) },
                                modifier = Modifier.weight(1f),
                            )
                            FilterChip(
                                selected = finePitch,
                                onClick = { applyPreset(kind, sizeIndex, true) },
                                label = { Text(stringResource(R.string.DrillPitchFine)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (kind == DrillKind.THREAD) {
                        GeneratorDimensionField(label = R.string.DrillPitch, value = pitch, onValueChanged = { text ->
                            pitch = text
                            showError = false
                        })
                        GeneratorDimensionField(label = R.string.DrillClearance, value = clearance, onValueChanged = { text ->
                            clearance = text
                            showError = false
                        })
                        if (DrillSpec.METRIC_SIZES[sizeIndex] < 4.0) {
                            Text(stringResource(R.string.DrillSmallThreadHint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        GeneratorDimensionField(label = R.string.PrimitiveDiameter, value = diameter, onValueChanged = { text ->
                            diameter = text
                            showError = false
                        })
                    }
                    FilterChip(
                        selected = through,
                        onClick = {
                            through = !through
                            showError = false
                        },
                        label = { Text(stringResource(R.string.DrillThrough)) },
                        modifier = Modifier.fillMaxWidth().testTag("drill-through"),
                    )
                    if (!through) {
                        GeneratorDimensionField(label = R.string.DrillDepth, value = depth, onValueChanged = { text ->
                            depth = text
                            showError = false
                        })
                    }
                    if (showError) {
                        Text(stringResource(R.string.DrillErrorRange), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            if (targetName != null) {
                TextButton(
                    onClick = {
                        val parsedDepth = if (through) 0.0 else PrimitiveSpec.parseMillimetres(depth)
                        val spec = if (parsedDepth == null) null else if (kind == DrillKind.THREAD) {
                            val p = PrimitiveSpec.parseMillimetres(pitch)
                            val c = PrimitiveSpec.parseMillimetres(clearance)
                            if (p == null || c == null) null else DrillSpec(
                                0.0, parsedDepth, through, kind, DrillSpec.METRIC_SIZES[sizeIndex], p, c,
                            )
                        } else {
                            PrimitiveSpec.parseMillimetres(diameter)?.let { d ->
                                DrillSpec(d, parsedDepth, through, kind, DrillSpec.METRIC_SIZES[sizeIndex])
                            }
                        }
                        if (spec != null && spec.isValid()) {
                            onStart(spec)
                        } else {
                            showError = true
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("drill-start"),
                ) { Text(stringResource(R.string.DrillStart)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
