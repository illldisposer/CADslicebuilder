package ru.ytkab0bp.slicebeam.ai

import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.slic3r.BooleanOperation
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.slic3r.ModelMirrorAxis
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.PrimitiveShape
import ru.ytkab0bp.slicebeam.utils.PrimitiveSpec
import ru.ytkab0bp.slicebeam.utils.Vec3d
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.view.SnackbarsLayout
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * CADslicebuilder: runs understood commands with the app's existing editing functions.
 * All edits of one request form a single history step, so one tap on Undo reverts them.
 */
object AiCommandExecutor {
    fun execute(bed: BedFragment, commands: List<AiCommand>) {
        val glView = bed.glView ?: return
        val context = bed.getContext() ?: return
        val edits = commands.filter { !it.createsObject }
        val creations = commands.filter { it.createsObject }

        if (edits.isNotEmpty()) {
            val needsHole = edits.filterIsInstance<AiCommand.Hole>()
            // Hole tools are written to disk before entering the GL thread.
            IOUtils.IO_POOL.execute {
                val holeFiles = HashMap<AiCommand.Hole, File>()
                for (hole in needsHole) {
                    runCatching {
                        val dir = File(context.cacheDir, "ai/" + System.nanoTime()).apply { mkdirs() }
                        val file = File(dir, "loch.stl")
                        PrimitiveSpec(PrimitiveShape.CYLINDER, hole.diameter, 400.0).write(file)
                        holeFiles[hole] = file
                    }
                }
                glView.queueEvent {
                    val renderer = glView.renderer
                    val failures = ArrayList<String>()
                    var changed = false
                    for (command in edits) {
                        val ok = runCatching { applyOnGlThread(renderer, command, holeFiles) }.getOrDefault(false)
                        if (ok) changed = true else failures += command.describe()
                    }
                    glView.requestRender()
                    ViewUtils.postOnMainThread {
                        if (changed) bed.updateModel()
                        val message = if (failures.isEmpty()) "KI: Änderung ausgeführt"
                        else "KI: nicht möglich – " + failures.joinToString("; ")
                        SliceBeam.EVENT_BUS.fireEvent(
                            NeedSnackbarEvent(if (failures.isEmpty()) SnackbarsLayout.Type.DONE else SnackbarsLayout.Type.ERROR, message),
                        )
                    }
                }
            }
        }

        for (command in creations) {
            val spec = when (command) {
                is AiCommand.Box -> PrimitiveSpec(PrimitiveShape.BOX, command.x, command.y, command.z)
                is AiCommand.Cylinder -> PrimitiveSpec(PrimitiveShape.CYLINDER, command.diameter, command.height)
                is AiCommand.Sphere -> PrimitiveSpec(PrimitiveShape.SPHERE, command.diameter)
                else -> continue
            }
            if (spec.problem() != null) {
                SliceBeam.EVENT_BUS.fireEvent(NeedSnackbarEvent(SnackbarsLayout.Type.ERROR, "KI: Maße ungültig – " + command.describe()))
                continue
            }
            IOUtils.IO_POOL.execute {
                val dir = File(context.cacheDir, "primitives/" + System.nanoTime()).apply { mkdirs() }
                val name = when (command) {
                    is AiCommand.Box -> "Quader"
                    is AiCommand.Cylinder -> "Zylinder"
                    else -> "Kugel"
                }
                val output = File(dir, spec.fileStem(name) + ".stl")
                runCatching { spec.write(output) }.onSuccess {
                    ViewUtils.postOnMainThread { bed.loadModel(output) }
                }
            }
        }
    }

    private fun applyOnGlThread(
        renderer: ru.ytkab0bp.slicebeam.render.GLRenderer,
        command: AiCommand,
        holeFiles: Map<AiCommand.Hole, File>,
    ): Boolean {
        val model = renderer.model ?: return false
        val selected = renderer.selectedObjectIndices().filter { it in 0 until model.objectsCount }
        val primary = renderer.selectedObject.takeIf { it in selected } ?: selected.firstOrNull()
        when (command) {
            is AiCommand.ScaleTo, is AiCommand.ScaleBy, is AiCommand.ScalePercent -> {
                primary ?: return false
                val min = Vec3d(); val max = Vec3d(); val scale = Vec3d(); val mirror = Vec3d()
                model.getBoundingBoxExact(primary, min, max)
                model.getScale(primary, scale)
                model.getMirror(primary, mirror)
                val size = doubleArrayOf(abs(max.x - min.x), abs(max.y - min.y), abs(max.z - min.z))
                val ratio = doubleArrayOf(1.0, 1.0, 1.0)
                fun axisIndex(a: AiCommand.Axis) = a.ordinal
                when (command) {
                    is AiCommand.ScaleTo -> {
                        val a = command.axis
                        if (a == null) {
                            val longest = max(size[0], max(size[1], size[2]))
                            if (longest <= 0) return false
                            ratio.fill(command.mm / longest)
                        } else {
                            if (size[axisIndex(a)] <= 0) return false
                            ratio[axisIndex(a)] = command.mm / size[axisIndex(a)]
                        }
                    }
                    is AiCommand.ScaleBy -> {
                        val a = command.axis
                        if (a == null) {
                            val longest = max(size[0], max(size[1], size[2]))
                            if (longest <= 0) return false
                            ratio.fill((longest + command.mm) / longest)
                        } else {
                            val s = size[axisIndex(a)]
                            if (s <= 0) return false
                            ratio[axisIndex(a)] = (s + command.mm) / s
                        }
                    }
                    is AiCommand.ScalePercent -> {
                        val a = command.axis
                        if (a == null) ratio.fill(command.percent / 100.0) else ratio[axisIndex(a)] = command.percent / 100.0
                    }
                    else -> Unit
                }
                if (ratio.any { !it.isFinite() || it <= 0.0 }) return false
                return renderer.scaleSelectedObjects(
                    abs(scale.x) * ratio[0] * mirror.x,
                    abs(scale.y) * ratio[1] * mirror.y,
                    abs(scale.z) * ratio[2] * mirror.z,
                )
            }
            is AiCommand.Rotate -> {
                if (selected.isEmpty()) return false
                val r = Math.toRadians(command.degrees)
                return when (command.axis) {
                    AiCommand.Axis.X -> renderer.rotateSelectedObjects(r, 0.0, 0.0)
                    AiCommand.Axis.Y -> renderer.rotateSelectedObjects(0.0, r, 0.0)
                    AiCommand.Axis.Z -> renderer.rotateSelectedObjects(0.0, 0.0, r)
                }
            }
            is AiCommand.Move -> {
                if (selected.isEmpty()) return false
                renderer.translateSelectedObjects(command.dx, command.dy, command.dz)
                return true
            }
            is AiCommand.Mirror -> {
                if (selected.isEmpty()) return false
                return renderer.mirrorSelectedObjects(
                    when (command.axis) {
                        AiCommand.Axis.X -> ModelMirrorAxis.X
                        AiCommand.Axis.Y -> ModelMirrorAxis.Y
                        AiCommand.Axis.Z -> ModelMirrorAxis.Z
                    },
                )
            }
            AiCommand.Center -> {
                if (selected.isEmpty()) return false
                renderer.centerSelectionOnBed()
                return true
            }
            AiCommand.AutoOrient -> {
                if (selected.isEmpty()) return false
                for (index in selected) {
                    model.autoOrient(index)
                    model.ensureOnBed(index)
                }
                renderer.resetGlModels()
                return true
            }
            is AiCommand.Hole -> {
                val target = primary ?: return false
                val file = holeFiles[command] ?: return false
                val tool = Model(file)
                try {
                    model.addObject(tool, 0)
                } finally {
                    tool.release()
                }
                val toolIndex = model.objectsCount - 1
                if (toolIndex == target) return false
                val tMin = Vec3d(); val tMax = Vec3d(); val hMin = Vec3d(); val hMax = Vec3d()
                model.getBoundingBoxExact(target, tMin, tMax)
                model.getBoundingBoxExact(toolIndex, hMin, hMax)
                model.translate(
                    toolIndex,
                    (tMin.x + tMax.x) / 2.0 - (hMin.x + hMax.x) / 2.0,
                    (tMin.y + tMax.y) / 2.0 - (hMin.y + hMax.y) / 2.0,
                    (tMin.z + tMax.z) / 2.0 - (hMin.z + hMax.z) / 2.0,
                )
                val result = model.booleanObjects(intArrayOf(target, toolIndex), BooleanOperation.DIFFERENCE)
                if (result < 0) {
                    model.deleteObject(toolIndex)
                    renderer.resetGlModels()
                    return false
                }
                renderer.resetGlModels()
                renderer.setSelectedObject(result)
                return true
            }
            else -> return false
        }
    }
}
