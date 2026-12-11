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
    /** Returns texts of app actions that failed (shown/spoken by the caller). */
    /** Number of objects on the bed (cheap read). */
    fun objectCount(bed: BedFragment): Int = runCatching { bed.glView?.renderer?.model?.objectsCount ?: 0 }.getOrDefault(0)

    /** Short scene description for the language model. Blocking; call from a worker thread. */
    fun sceneInfo(bed: BedFragment): String {
        val glView = bed.glView ?: return "Auf dem Druckbett liegt nichts."
        var text = "Auf dem Druckbett liegt nichts."
        val latch = java.util.concurrent.CountDownLatch(1)
        glView.queueEvent {
            runCatching {
                val renderer = glView.renderer
                val model = renderer.model
                val count = model?.objectsCount ?: 0
                if (model != null && count > 0) {
                    val sel = renderer.selectedObjectIndices().filter { it in 0 until count }
                    val primary = renderer.selectedObject.takeIf { it in sel } ?: sel.firstOrNull() ?: if (count == 1) 0 else null
                    text = buildString {
                        append("Auf dem Druckbett liegen $count Objekt(e).")
                        if (primary == null) append(" Keins ist ausgewählt.")
                        else {
                            val mn = Vec3d(); val mx = Vec3d()
                            model.getBoundingBoxExact(primary, mn, mx)
                            append(String.format(java.util.Locale.US, " Ausgewählt: \"%s\", Größe X %.1f × Y %.1f × Z %.1f mm.",
                                model.getObjectName(primary) ?: "Objekt", abs(mx.x - mn.x), abs(mx.y - mn.y), abs(mx.z - mn.z)))
                        }
                    }
                }
            }
            latch.countDown()
        }
        latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        return text
    }

    fun execute(bed: BedFragment, commands: List<AiCommand>): List<String> {
        val appErrors = ArrayList<String>()
        for (command in commands.filter { it.isAppAction }) {
            AiAppActions.apply(bed.getContext() as? android.app.Activity, command)?.let { appErrors += it }
        }
        val glView = bed.glView ?: return appErrors
        val context = bed.getContext() ?: return appErrors
        val edits = commands.filter { !it.createsObject && !it.isAppAction }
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
                    val count = renderer.model?.objectsCount ?: 0
                    // Nichts ausgewählt, aber genau ein Objekt da: das nehmen.
                    if (count == 1 && renderer.selectedObjectIndices().isEmpty()) runCatching { renderer.setSelectedObjects(intArrayOf(0)) }
                    val reason = when {
                        count == 0 -> " (kein Objekt auf dem Bett)"
                        renderer.selectedObjectIndices().isEmpty() -> " (kein Objekt ausgewählt – tippe es an)"
                        else -> ""
                    }
                    for (command in edits) {
                        val ok = runCatching { applyOnGlThread(renderer, command, holeFiles) }.getOrDefault(false)
                        if (ok) changed = true else failures += command.describe() + reason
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
        return appErrors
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
                val (mn, mx) = bounds(model, target)
                val r = command.diameter / 2.0
                val c = Vec3d((mn.x + mx.x) / 2.0, (mn.y + mx.y) / 2.0, (mn.z + mx.z) / 2.0)
                return subtract(renderer, model, target, PrimitiveSpec(PrimitiveShape.CYLINDER, command.diameter, (mx.z - mn.z) + 2.0), c, holeFiles[command]?.parentFile)
                    .also { if (r <= 0) return false }
            }
            is AiCommand.Cutout -> {
                val target = primary ?: return false
                val (mn, mx) = bounds(model, target)
                fun span(lo: Double, hi: Double, size: Double, a: AiCommand.Anchor): Pair<Double, Double> {
                    val s = minOf(size, hi - lo + 2.0)
                    return when (a) {
                        AiCommand.Anchor.FULL -> lo - 1.0 to hi + 1.0
                        AiCommand.Anchor.MIN -> lo - 1.0 to lo + s
                        AiCommand.Anchor.MAX -> hi - s to hi + 1.0
                        AiCommand.Anchor.CENTER -> (lo + hi) / 2.0 - s / 2.0 to (lo + hi) / 2.0 + s / 2.0
                    }
                }
                val x = span(mn.x, mx.x, command.sx, if (command.sx >= 9999.0) AiCommand.Anchor.FULL else command.ax)
                val y = span(mn.y, mx.y, command.sy, if (command.sy >= 9999.0) AiCommand.Anchor.FULL else command.ay)
                val z = span(mn.z, mx.z, command.sz, if (command.sz >= 9999.0) AiCommand.Anchor.FULL else command.az)
                return subtractBox(renderer, model, target, x, y, z)
            }
            is AiCommand.CutAbove -> {
                val target = primary ?: return false
                val (mn, mx) = bounds(model, target)
                val zc = mn.z + command.mm
                if (zc <= mn.z || zc >= mx.z) return false
                return subtractBox(renderer, model, target, mn.x - 1 to mx.x + 1, mn.y - 1 to mx.y + 1, zc to mx.z + 1)
            }
            is AiCommand.StretchZ -> {
                val target = primary ?: return false
                if (command.byMm <= 0) return false
                val (mn, mx) = bounds(model, target)
                val cutZ = mn.z + (command.atMm ?: ((mx.z - mn.z) / 2.0))
                if (cutZ <= mn.z + 0.2 || cutZ >= mx.z - 0.2) return false
                val before = model.objectsCount
                if (!model.cut(target, cutZ, 0.0, 0.0, true, true)) return false
                // Find the two halves: the objects whose footprint lies inside the original one.
                val parts = (0 until model.objectsCount).filter { i ->
                    val (a, b) = bounds(model, i)
                    a.x >= mn.x - 0.5 && b.x <= mx.x + 0.5 && a.y >= mn.y - 0.5 && b.y <= mx.y + 0.5 &&
                        (b.z - a.z) < (mx.z - mn.z) - 0.1
                }.takeLast(2)
                if (model.objectsCount < before || parts.size != 2) { renderer.resetGlModels(); return true }
                val upper = parts.maxByOrNull { i -> bounds(model, i).second.z.let { top -> top } + 0.0 * i }!!
                    .let { cand -> parts.firstOrNull { i -> abs(bounds(model, i).first.z - cutZ) < 0.5 } ?: parts.maxByOrNull { bounds(model, it).first.z }!! }
                val lower = parts.first { it != upper }
                val (ua, ub) = bounds(model, upper)
                val h = ub.z - ua.z
                if (h <= 0) { renderer.resetGlModels(); return true }
                val sc = Vec3d(); model.getScale(upper, sc)
                model.scale(upper, sc.x, sc.y, sc.z * (h + command.byMm) / h)
                val (na, nb) = bounds(model, upper)
                model.translate(upper, (mn.x + mx.x) / 2 - (na.x + nb.x) / 2 + ((ua.x + ub.x) / 2 - (mn.x + mx.x) / 2),
                    (mn.y + mx.y) / 2 - (na.y + nb.y) / 2 + ((ua.y + ub.y) / 2 - (mn.y + mx.y) / 2), cutZ - na.z)
                val (la, _) = bounds(model, lower)
                if (abs(la.z - mn.z) > 0.5) model.translate(lower, 0.0, 0.0, mn.z - la.z)
                val joined = model.booleanObjects(intArrayOf(lower, upper), BooleanOperation.UNION)
                renderer.resetGlModels()
                if (joined >= 0) renderer.setSelectedObject(joined)
                return true
            }
            else -> return false
        }
    }

    private fun bounds(model: Model, i: Int): Pair<Vec3d, Vec3d> {
        val a = Vec3d(); val b = Vec3d()
        model.getBoundingBoxExact(i, a, b)
        return a to b
    }

    private fun subtractBox(
        renderer: ru.ytkab0bp.slicebeam.render.GLRenderer, model: Model, target: Int,
        x: Pair<Double, Double>, y: Pair<Double, Double>, z: Pair<Double, Double>,
    ): Boolean {
        val spec = PrimitiveSpec(PrimitiveShape.BOX,
            (x.second - x.first).coerceIn(0.2, 999.0), (y.second - y.first).coerceIn(0.2, 999.0), (z.second - z.first).coerceIn(0.2, 999.0))
        val c = Vec3d((x.first + x.second) / 2.0, (y.first + y.second) / 2.0, (z.first + z.second) / 2.0)
        return subtract(renderer, model, target, spec, c, null)
    }

    /** Adds [spec] centred at [center] and subtracts it from [target]; removes the tool again on failure. */
    private fun subtract(
        renderer: ru.ytkab0bp.slicebeam.render.GLRenderer, model: Model, target: Int,
        spec: PrimitiveSpec, center: Vec3d, dirHint: File?,
    ): Boolean {
        val dir = dirHint ?: File(ru.ytkab0bp.slicebeam.SliceBeam.requireInstance().cacheDir, "ai/" + System.nanoTime()).apply { mkdirs() }
        val file = File(dir, "werkzeug_" + System.nanoTime() + ".stl")
        spec.write(file)
        val tool = Model(file)
        try { model.addObject(tool, 0) } finally { tool.release() }
        val toolIndex = model.objectsCount - 1
        if (toolIndex == target) return false
        val (a, b) = bounds(model, toolIndex)
        model.translate(toolIndex, center.x - (a.x + b.x) / 2.0, center.y - (a.y + b.y) / 2.0, center.z - (a.z + b.z) / 2.0)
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
}
