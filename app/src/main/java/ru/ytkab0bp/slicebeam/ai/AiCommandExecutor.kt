package ru.ytkab0bp.slicebeam.ai

import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.render.GLRenderer
import ru.ytkab0bp.slicebeam.slic3r.BooleanOperation
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.slic3r.ModelMirrorAxis
import ru.ytkab0bp.slicebeam.slic3r.PaintSession
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.MeshSolidify
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.PrimitiveShape
import ru.ytkab0bp.slicebeam.utils.PrimitiveSpec
import ru.ytkab0bp.slicebeam.utils.PrimitiveStlWriter
import ru.ytkab0bp.slicebeam.utils.Vec3d
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

/**
 * CADslicebuilder: runs understood commands with the app's existing editing functions.
 * All edits of one request form a single history step, so one tap on Undo reverts them.
 */
object AiCommandExecutor {
    /** Result of a request, told by Cadi once everything really happened. */
    class Report(val done: Int, val failures: List<String>, val notes: List<String>, val size: String?)

    /** What lies on the plate: text for the model and, if wanted, a JPEG-ready picture. */
    class Scene(val text: String, val picture: IntArray?, val pictureSize: Int)

    private const val PICTURE = 768
    private const val MAX_INSIGHT_TRIANGLES = 300_000
    private var insightKey = ""
    private var insightText = ""
    private var insightPicture: IntArray? = null

    /** Number of objects on the bed (cheap read). */
    fun objectCount(bed: BedFragment): Int = runCatching { bed.glView?.renderer?.model?.objectsCount ?: 0 }.getOrDefault(0)

    private fun <T> onGl(bed: BedFragment, seconds: Long, block: (GLRenderer) -> T?): T? {
        val glView = bed.glView ?: return null
        var result: T? = null
        val latch = CountDownLatch(1)
        glView.queueEvent {
            try { result = block(glView.renderer) } catch (e: Throwable) { android.util.Log.w("Cadi", "GL task failed", e) }
            latch.countDown()
        }
        latch.await(seconds, TimeUnit.SECONDS)
        return result
    }

    private fun mm(d: Double) = String.format(Locale.US, "%.1f", d)

    /** Measures and recognises the plate. Blocking; call from a worker thread. */
    fun scene(bed: BedFragment, withPicture: Boolean): Scene {
        exported?.file?.parentFile?.deleteRecursively()
        exported = null
        val head = AiAppActions.profileSummary()
        val basic = onGl(bed, 20) { renderer ->
            val model = renderer.model
            val count = model?.objectsCount ?: 0
            if (model == null || count == 0) return@onGl Triple("Das Druckbett ist leer.", null as File?, "")
            val sel = renderer.selectedObjectIndices().filter { it in 0 until count }
            val primary = renderer.selectedObject.takeIf { it in sel } ?: sel.firstOrNull() ?: if (count == 1) 0 else null
            val text = buildString {
                append("Auf dem Druckbett: ")
                for (i in 0 until minOf(count, 12)) {
                    val (a, b) = bounds(model, i)
                    append("Objekt ${i + 1} „${model.getObjectName(i) ?: "ohne Namen"}“ X ${mm(b.x - a.x)} × Y ${mm(b.y - a.y)} × Z ${mm(b.z - a.z)} mm, Filament ${model.getUsedFilaments(i).joinToString("+")}")
                    val parts = model.getObjectPartCount(i)
                    if (parts > 1) append(", $parts Teile")
                    append(if (i == primary) " (ausgewählt); " else "; ")
                }
                if (count > 12) append("und ${count - 12} weitere. ")
                if (primary == null) append("Nichts ausgewählt. ")
                else {
                    val (a, b) = bounds(model, primary)
                    append("Das ausgewählte Objekt hat ${AiAppActions.layerInfo().count(b.z - a.z)} Schichten.")
                }
            }
            val key = primary?.let { "${model.key}/${model.geometryRevision}/$it" } ?: ""
            val file = if (primary != null && key != insightKey && model.getTriangleCount(primary) in 1..MAX_INSIGHT_TRIANGLES)
                runCatching { export(model, primary) }.getOrNull() else null
            Triple(text, file, key)
        } ?: return Scene("$head Das Druckbett konnte ich gerade nicht lesen.", null, PICTURE)
        val (text, file, key) = basic
        if (key != insightKey) { insightKey = ""; insightText = ""; insightPicture = null }
        if (file != null) runCatching {
            val mesh = MeshSolidify.read3mf(file)!!
            insightText = AiMeshInsight.text(AiMeshInsight.analyze(mesh.v, mesh.f))
            insightPicture = AiMeshInsight.fourViews(mesh.v, mesh.f, PICTURE)
            insightKey = key
        }.onFailure { android.util.Log.w("Cadi", "Insight failed", it) }
        file?.parentFile?.deleteRecursively()
        val seen = key.isNotEmpty() && key == insightKey
        return Scene("$head $text" + (if (seen) " Messung: $insightText." else ""), if (withPicture && seen) insightPicture else null, PICTURE)
    }

    private fun tempDir() = File(SliceBeam.requireInstance().cacheDir, "ai/" + System.nanoTime()).apply { mkdirs() }

    /** Writes one object as 3MF without touching the slicer's own configuration file. */
    private fun export(model: Model, index: Int): File {
        val dir = tempDir()
        val cfg = File(dir, "cfg.ini"); val out = File(dir, "teil.3mf")
        SliceBeam.genConfigTo(cfg)
        val tmp = Model()
        try { tmp.addObject(model, index); tmp.export3mf(cfg.absolutePath, out.absolutePath) } finally { tmp.release() }
        return out
    }

    // ------------------------------------------------------------------ checks before the preview

    /** Problems the language model should fix before the user sees the preview. Blocking. */
    fun check(bed: BedFragment, commands: List<AiCommand>, onStatus: (String) -> Unit): List<String> {
        val problems = ArrayList<String>()
        val count = objectCount(bed)
        val creates = commands.any { it.createsObject }
        val undo = commands.any { it is AiCommand.Undo }
        for (c in commands) {
            when (c) {
                is AiCommand.Build -> if (c.built == null) try { c.built = build(c) } catch (e: CadError) { problems += "MODEL ${c.name}: ${e.message}" }
                is AiCommand.Script -> if (c.built == null && (count > 0 || !c.edit)) {
                    if (c.edit && undo) problems += "BLENDER_EDIT ${c.name}: UNDO geht nicht im selben Schritt. Gib jetzt nur UNDO aus und sage, dass du die neue Fassung direkt danach machst."
                    else if (c.edit && commands.any { !it.isAppAction && it !== c && it !is AiCommand.Select && !it.createsObject })
                        problems += "BLENDER_EDIT ${c.name}: Mische es nicht mit anderen Änderungen am Teil. Mache alles im Blender-Skript oder nacheinander."
                    else try { blender(bed, c, commands, onStatus) } catch (e: CadError) { problems += (if (c.edit) "BLENDER_EDIT " else "BLENDER ") + c.name + ": " + e.message }
                }
                is AiCommand.SetSetting -> AiAppActions.settingProblem(c)?.let { problems += it }
                is AiCommand.Select -> if (c.index != null && c.index > count) problems += "SELECT ${c.index}: Es gibt nur $count Objekt(e)."
                is AiCommand.ColorAll, is AiCommand.ColorSide, is AiCommand.ColorLayers, is AiCommand.ColorHeight ->
                    if (commands.none { it is AiCommand.SetSlot }) AiAppActions.colorProblem(c)?.let { problems += it }
                else -> Unit
            }
            if (count == 0 && !undo && !c.isAppAction && !c.createsObject)
                problems += if (creates) "Ein neuer Körper wird erst nach allen Änderungen eingefügt. Baue das Ergebnis komplett als MODEL." else "Das Druckbett ist leer, „${c.describe()}“ hat kein Objekt."
        }
        return problems.distinct()
    }

    /** Builds a designed model step by step on a private native model. Blocking. */
    fun build(command: AiCommand.Build): BuiltModel {
        if (command.ops.size > 80) throw CadError("zu viele Formen (höchstens 80)")
        val dir = tempDir()
        val work = Model()
        try {
            var current = -1
            for ((n, op) in command.ops.withIndex()) {
                val mesh = try { CadShapes.mesh(op) } catch (e: CadError) { throw CadError("Zeile ${n + 1} (${op.text()}): ${e.message}") }
                val file = File(dir, "form$n.stl")
                mesh.write(file)
                val b = mesh.bounds()
                if (command.ops.size == 1) return finish(command.name, dir, mesh.vertices(), mesh.indices())
                addAt(work, file, b[0], b[1], b[2])
                val added = work.objectsCount - 1
                if (current < 0) { current = added; continue }
                val r = work.booleanObjects(intArrayOf(current, added), if (op.subtract) BooleanOperation.DIFFERENCE else BooleanOperation.UNION)
                if (r < 0) throw CadError("Zeile ${n + 1} (${op.text()}): " + booleanText(r, op.subtract))
                current = r
            }
            val out = export(work, current)
            val mesh = MeshSolidify.read3mf(out) ?: throw CadError("Das Ergebnis ist leer")
            out.parentFile?.deleteRecursively()
            return finish(command.name, dir, mesh.v, mesh.f)
        } catch (e: CadError) {
            throw e
        } catch (e: Exception) {
            throw CadError("Das Modell ließ sich nicht berechnen (${e.message ?: e.javaClass.simpleName})")
        } finally {
            work.release()
        }
    }

    /** Lets Blender carry out a script and checks what comes back. Blocking. */
    private fun blender(bed: BedFragment, command: AiCommand.Script, all: List<AiCommand>, onStatus: (String) -> Unit) {
        val context = bed.getContext() ?: throw CadiBlender.UserError("Die App ist gerade nicht bereit.")
        val dir = tempDir()
        var part: File? = null
        var bodies = 1
        if (command.edit) {
            val wanted = all.takeWhile { it !== command }.filterIsInstance<AiCommand.Select>().lastOrNull()?.index
            val p = exported?.takeIf { it.wanted == wanted } ?: exportForBlender(bed, wanted).also { exported = it }
            command.source = p.source
            command.origin = p.origin
            bodies = p.bodies
            part = p.file
        }
        val stl = CadiBlender.run(context, command.code, part, onStatus)
        val (v, f) = AiMeshInsight.readStl(stl) ?: throw CadError("Blender hat kein lesbares Modell geliefert")
        if (!AiMeshInsight.analyze(v, f).closed) throw CadError("Das Modell ist nicht geschlossen. Einfacher aufbauen, Flächen brauchen Dicke")
        command.built = finish(command.name, dir, v, f, bodies)
    }

    private class Exported(val wanted: Int?, val source: String, val origin: DoubleArray, val bodies: Int, val file: File)

    /**
     * The part as sent to Blender, kept for the whole request: while Blender is in front this app's
     * 3D view is paused and could not hand the part out a second time.
     */
    @Volatile private var exported: Exported? = null

    private fun exportForBlender(bed: BedFragment, wanted: Int?): Exported {
        val source = onGl(bed, 20) { renderer ->
            val model = renderer.model ?: return@onGl null
            val selected = renderer.selectedObjectIndices().filter { it in 0 until model.objectsCount }
            val i = wanted?.minus(1) ?: renderer.selectedObject.takeIf { it in selected } ?: selected.firstOrNull() ?: if (model.objectsCount == 1) 0 else -1
            if (i !in 0 until model.objectsCount || model.getTriangleCount(i) > MAX_INSIGHT_TRIANGLES) return@onGl null
            sourceKey(model, i) to export(model, i)
        } ?: throw CadiBlender.UserError("Ich konnte das Teil nicht an Blender geben. Tippe es an, und wenn es sehr fein ist, vereinfache es vorher im Modell-Menü.")
        val mesh = try { MeshSolidify.read3mf(source.second) } finally { source.second.parentFile?.deleteRecursively() } ?: throw CadiBlender.UserError("Ich konnte das Teil nicht lesen.")
        val b = AiMeshInsight.bounds(mesh.v, mesh.f)
        val origin = doubleArrayOf((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, b[2])
        val moved = FloatArray(mesh.v.size) { (mesh.v[it] - origin[it % 3]).toFloat() }
        val file = File(tempDir(), "teil.stl")
        MeshSolidify.writeStl(MeshSolidify.Mesh(moved, mesh.f), file)
        return Exported(wanted, source.first, origin, AiMeshInsight.analyze(moved, mesh.f).bodies, file)
    }

    private fun sourceKey(model: Model, i: Int) = "${model.key}/${model.geometryRevision}/$i"

    private fun finish(title: String, dir: File, v: FloatArray, f: IntArray, maxBodies: Int = 1): BuiltModel {
        val b = AiMeshInsight.bounds(v, f)
        val sizes = doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        if (sizes.any { it > 1000 }) throw CadError("Das Modell ist größer als 1000 mm")
        val facts = AiMeshInsight.analyze(v, f)
        if (facts.bodies > maxBodies) throw CadError("Das Modell besteht aus ${facts.bodies} losen Einzelteilen – die Formen müssen sich überlappen")
        val name = title.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').ifBlank { "Modell" }
        val file = File(dir, "$name.stl")
        MeshSolidify.writeStl(MeshSolidify.Mesh(v, f), file)
        return BuiltModel(file, b.copyOf(3), sizes[0], sizes[1], sizes[2], AiMeshInsight.render(v, f, 480, 35.0, 30.0), 480)
    }

    /** Loads an STL into [model] with its bounding box starting at the given corner. */
    private fun addAt(model: Model, file: File, x: Double, y: Double, z: Double) {
        val tool = Model(file)
        try { model.addObject(tool, 0) } finally { tool.release() }
        val i = model.objectsCount - 1
        val (a, _) = bounds(model, i)
        model.translate(i, x - a.x, y - a.y, z - a.z)
    }

    private fun booleanText(code: Int, subtract: Boolean) = when (code) {
        -3 -> "Das Modell ist nicht geschlossen oder überschneidet sich selbst. Tipp: erst „Massiv machen“ im Modell-Menü"
        -7 -> "Der Schnitt trifft das Teil nicht"
        else -> if (subtract) "Der Schnitt ergibt keinen sauberen Körper" else "Die Formen lassen sich nicht sauber verbinden (sie berühren sich nur an einer Kante oder Fläche)"
    }

    // ------------------------------------------------------------------ execution

    /** Runs [commands]; [onDone] is called on the main thread when all of it has finished. */
    fun execute(bed: BedFragment, commands: List<AiCommand>, onDone: (Report) -> Unit) {
        val failures = ArrayList<String>()
        for (command in commands.filter { it.isAppAction }) {
            if (command is AiCommand.Undo) bed.undoModelEdit()
            else AiAppActions.apply(bed.getContext() as? android.app.Activity, command)?.let { failures += it }
        }
        val glView = bed.glView
        val edits = commands.filter { !it.createsObject && !it.isAppAction }.let { list ->
            // Without explicit selections, colour last: cutting afterwards would merge coloured parts.
            if (list.any { it is AiCommand.Select }) list else list.filter { !it.isColor } + list.filter { it is AiCommand.ColorAll } +
                list.filter { it is AiCommand.ColorSide } + list.filter { it is AiCommand.ColorLayers || it is AiCommand.ColorHeight }
        }
        val creations = commands.filter { it.createsObject }
        val appDone = commands.count { it.isAppAction && it !is AiCommand.Say } - failures.size
        if (glView == null || (edits.isEmpty() && creations.isEmpty())) { onDone(Report(appDone, failures, emptyList(), null)); return }

        fun create(done: Int, notes: List<String>, size: String?) {
            fun next(i: Int, ok: Int) {
                val c = creations.getOrNull(i) ?: run { onDone(Report(ok, failures, notes, size)); return }
                fun failed(text: String) { failures += text; next(i + 1, ok) }
                IOUtils.IO_POOL.execute {
                    val file = runCatching { creationFile(c) }
                    ViewUtils.postOnMainThread {
                        val f = file.getOrNull() ?: return@postOnMainThread failed(c.describe() + ": " + (file.exceptionOrNull()?.message ?: "ging nicht"))
                        bed.loadModel(f, callback = object : BedFragment.ModelLoadCallback {
                            override fun onLoaded(loadedModel: Model, firstNewObject: Int, addedObjects: Int) {
                                // The loader is still finishing; a second model may only start afterwards.
                                ViewUtils.postOnMainThread({ next(i + 1, ok + 1) }, 500)
                            }
                            override fun onFailed(error: Exception) { ViewUtils.postOnMainThread { failed(c.describe() + ": " + (error.message ?: "Laden fehlgeschlagen")) } }
                            override fun onCancelled() { ViewUtils.postOnMainThread { failed(c.describe() + ": abgebrochen") } }
                        })
                    }
                }
            }
            next(0, done)
        }
        if (edits.isEmpty()) { create(appDone, emptyList(), null); return }

        val layers = AiAppActions.layerInfo()
        glView.queueEvent {
            val run = Run(glView.renderer, layers)
            var done = 0
            for (command in edits) {
                val problem = try { run.apply(command) } catch (e: Throwable) {
                    android.util.Log.e("Cadi", "Edit failed: $command", e)
                    "unerwarteter Fehler (${e.message ?: e.javaClass.simpleName})"
                }
                if (problem == null) done++ else synchronized(failures) { failures += command.describe() + ": " + problem }
            }
            val size = runCatching { run.sizeText() }.getOrNull()
            glView.requestRender()
            ViewUtils.postOnMainThread {
                if (run.changed) {
                    bed.updateModel()
                    SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
                }
                create(appDone + done, run.notes.distinct(), size)
            }
        }
    }

    private fun creationFile(command: AiCommand): File {
        if (command is AiCommand.Script) return command.built?.file ?: throw CadError("das Modell aus Blender fehlt")
        if (command is AiCommand.Build) return (command.built ?: build(command).also { command.built = it }).file
        val (spec, name) = when (command) {
            is AiCommand.Box -> PrimitiveSpec(PrimitiveShape.BOX, command.x, command.y, command.z) to "Quader"
            is AiCommand.Cylinder -> PrimitiveSpec(PrimitiveShape.CYLINDER, command.diameter, command.height) to "Zylinder"
            is AiCommand.Sphere -> PrimitiveSpec(PrimitiveShape.SPHERE, command.diameter) to "Kugel"
            else -> throw CadError("unbekannter Körper")
        }
        if (spec.problem() != null) throw CadError("Maße ungültig (0,1 bis 1000 mm)")
        return File(tempDir(), spec.fileStem(name) + ".stl").also { spec.write(it) }
    }

    private fun bounds(model: Model, i: Int): Pair<Vec3d, Vec3d> {
        val a = Vec3d(); val b = Vec3d()
        model.getBoundingBoxExact(i, a, b)
        return a to b
    }

    /** One request's edits on the GL thread. Every method returns null on success or the reason. */
    private class Run(private val renderer: GLRenderer, private val layers: LayerInfo) {
        var changed = false
        val notes = ArrayList<String>()
        /** Original object number -> current index, because cutting re-orders the native list. */
        private val order = (0 until (renderer.model?.objectsCount ?: 0)).toMutableList()
        private var primary = -1

        fun sizeText(): String? {
            val m = renderer.model ?: return null
            if (primary !in 0 until m.objectsCount) return null
            val (a, b) = bounds(m, primary)
            return "${AiCommand.fmt(round(b.x - a.x))} × ${AiCommand.fmt(round(b.y - a.y))} × ${AiCommand.fmt(round(b.z - a.z))} mm"
        }

        private fun round(d: Double) = Math.round(d * 100) / 100.0

        fun apply(command: AiCommand): String? {
            val model = renderer.model
            val count = model?.objectsCount ?: 0
            if (model == null || count == 0) return "auf dem Bett liegt kein Objekt"
            if (renderer.isPaintMode) return "beende bitte erst den Malmodus"
            if (command is AiCommand.Select) {
                val indices = if (command.index == null) IntArray(count) { it } else intArrayOf(order.getOrNull(command.index - 1)?.takeIf { it in 0 until count } ?: return "dieses Objekt gibt es nicht")
                renderer.setSelectedObjects(indices)
                primary = indices[0]
                return null
            }
            if (count == 1 && renderer.selectedObjectIndices().isEmpty()) renderer.setSelectedObjects(intArrayOf(0))
            val selected = renderer.selectedObjectIndices().filter { it in 0 until count }
            if (selected.isEmpty()) return "es ist kein Objekt ausgewählt – tippe es an oder nenne mir die Nummer"
            primary = renderer.selectedObject.takeIf { it in selected } ?: selected.first()
            val problem = edit(model, selected, command)
            if (problem == null) changed = true
            return problem
        }

        private fun edit(model: Model, selected: List<Int>, command: AiCommand): String? {
            val t = primary
            return when (command) {
                is AiCommand.ScaleTo, is AiCommand.ScaleBy, is AiCommand.ScalePercent -> scale(model, command)
                is AiCommand.Rotate -> {
                    val r = Math.toRadians(command.degrees)
                    ok(when (command.axis) {
                        AiCommand.Axis.X -> renderer.rotateSelectedObjects(r, 0.0, 0.0)
                        AiCommand.Axis.Y -> renderer.rotateSelectedObjects(0.0, r, 0.0)
                        AiCommand.Axis.Z -> renderer.rotateSelectedObjects(0.0, 0.0, r)
                    })
                }
                is AiCommand.Move -> { renderer.translateSelectedObjects(command.dx, command.dy, command.dz); null }
                is AiCommand.Mirror -> ok(renderer.mirrorSelectedObjects(ModelMirrorAxis.valueOf(command.axis.name)))
                AiCommand.Center -> { renderer.centerSelectionOnBed(); null }
                AiCommand.AutoOrient -> {
                    for (i in selected) { model.autoOrient(i); model.ensureOnBed(i) }
                    renderer.resetGlModels(); null
                }
                AiCommand.Delete -> { ok(renderer.deleteSelectedObjects() > 0).also { order.replaceAll { -1 }; primary = -1 } }
                is AiCommand.Duplicate -> if (renderer.duplicateSelectedObjects(command.copies) > 0) null else "auf dem Bett ist nicht genug Platz"
                is AiCommand.Hole -> hole(model, t, command)
                is AiCommand.Cutout -> cutout(model, t, command)
                is AiCommand.CutAbove -> {
                    val (a, b) = bounds(model, t)
                    if (command.mm >= b.z - a.z) "das Teil ist nur ${AiCommand.fmt(round(b.z - a.z))} mm hoch"
                    else subtractBox(model, t, a.x - 1 to b.x + 1, a.y - 1 to b.y + 1, a.z + command.mm to b.z + 1)
                }
                is AiCommand.Script -> replace(model, t, command)
                is AiCommand.StretchZ -> onCopy(model) { work, offset -> stretch(work, t, command, offset) }
                is AiCommand.ColorAll -> {
                    val slot = AiAppActions.slotOf(command.color) ?: return AiAppActions.colorProblem(command.color)
                    selected.forEach { model.setUniformFilament(it, slot) }
                    renderer.resetGlModels(); null
                }
                is AiCommand.ColorLayers -> {
                    val (a, b) = bounds(model, t)
                    val h = b.z - a.z
                    val range = layers.range(command.from, command.to, h) ?: return "das Teil hat nur ${layers.count(h)} Schichten"
                    colorBand(model, t, range.first, range.second, command.color)
                }
                is AiCommand.ColorHeight -> {
                    val (a, b) = bounds(model, t)
                    if (command.fromMm >= b.z - a.z) "das Teil ist nur ${AiCommand.fmt(round(b.z - a.z))} mm hoch"
                    else colorBand(model, t, command.fromMm, minOf(command.toMm, b.z - a.z), command.color)
                }
                is AiCommand.ColorSide -> colorSide(model, t, command)
                else -> "das kann ich noch nicht"
            }
        }

        private fun ok(value: Boolean) = if (value) null else "die App hat die Änderung abgelehnt"

        private fun scale(model: Model, command: AiCommand): String? {
            val (min, max) = bounds(model, primary)
            val scale = Vec3d(); val mirror = Vec3d()
            model.getScale(primary, scale); model.getMirror(primary, mirror)
            val size = doubleArrayOf(abs(max.x - min.x), abs(max.y - min.y), abs(max.z - min.z))
            val ratio = doubleArrayOf(1.0, 1.0, 1.0)
            val longest = max(size[0], max(size[1], size[2]))
            fun set(axis: AiCommand.Axis?, f: (Double) -> Double) {
                if (axis == null) ratio.fill(f(longest) / longest) else ratio[axis.ordinal] = f(size[axis.ordinal]) / size[axis.ordinal]
            }
            when (command) {
                is AiCommand.ScaleTo -> set(command.axis) { command.mm }
                is AiCommand.ScaleBy -> set(command.axis) { it + command.mm }
                is AiCommand.ScalePercent -> set(command.axis) { it * command.percent / 100.0 }
                else -> Unit
            }
            if (ratio.any { !it.isFinite() || it <= 0.0 }) return "danach wäre nichts mehr übrig"
            return ok(renderer.scaleSelectedObjects(abs(scale.x) * ratio[0] * mirror.x, abs(scale.y) * ratio[1] * mirror.y, abs(scale.z) * ratio[2] * mirror.z))
        }

        private fun hole(model: Model, t: Int, h: AiCommand.Hole): String? {
            val (a, b) = bounds(model, t)
            val lo = doubleArrayOf(a.x, a.y, a.z); val hi = doubleArrayOf(b.x, b.y, b.z)
            val face = if (h.face == AiCommand.Face.VIEW) viewFace() else h.face
            val n = AiMeshInsight.direction(face)
            val w = n.indexOfFirst { it != 0.0 }
            val u = if (w == 0) 1 else 0; val v = if (w == 2) 1 else 2
            val cu = h.u.resolve(lo[u], hi[u]); val cv = h.v.resolve(lo[v], hi[v])
            val length = (h.depth ?: (hi[w] - lo[w] + 1.0)) + 1.0
            val top = if (n[w] > 0) hi[w] else lo[w]
            val centre = top + n[w] * (1.0 - length / 2)
            val file = File(tempDir(), "loch.stl")
            PrimitiveStlWriter.writeAxisCylinder(file, h.diameter / 2, length, n[0], n[1], n[2])
            val centres = ArrayList<Vec3d>()
            for (i in 0 until h.nu) for (j in 0 until h.nv) {
                val c = DoubleArray(3)
                c[w] = centre
                c[u] = cu + (i - (h.nu - 1) / 2.0) * h.du
                c[v] = cv + (j - (h.nv - 1) / 2.0) * h.dv
                if (c[u] <= lo[u] - h.diameter / 2 || c[u] >= hi[u] + h.diameter / 2 || c[v] <= lo[v] - h.diameter / 2 || c[v] >= hi[v] + h.diameter / 2)
                    return "das Loch läge neben dem Teil"
                centres += Vec3d(c[0], c[1], c[2])
            }
            return subtract(model, t, centres.map { file to it })
        }

        private fun cutout(model: Model, t: Int, c: AiCommand.Cutout): String? {
            val (mn, mx) = bounds(model, t)
            fun span(lo: Double, hi: Double, size: Double, a: AiCommand.Anchor, o: Double): Pair<Double, Double> = when {
                size >= 9999.0 || a == AiCommand.Anchor.FULL -> lo - 1.0 to hi + 1.0
                a == AiCommand.Anchor.MIN -> (if (o == 0.0) lo - 1.0 else lo + o) to lo + o + size
                a == AiCommand.Anchor.MAX -> hi - o - size to (if (o == 0.0) hi + 1.0 else hi - o)
                else -> (lo + hi) / 2 + o - size / 2 to (lo + hi) / 2 + o + size / 2
            }
            return subtractBox(model, t, span(mn.x, mx.x, c.sx, c.ax, c.ox), span(mn.y, mx.y, c.sy, c.ay, c.oy), span(mn.z, mx.z, c.sz, c.az, c.oz))
        }

        private fun subtractBox(model: Model, t: Int, x: Pair<Double, Double>, y: Pair<Double, Double>, z: Pair<Double, Double>): String? {
            val file = File(tempDir(), "werkzeug.stl")
            PrimitiveSpec(PrimitiveShape.BOX, (x.second - x.first).coerceIn(0.1, 999.0), (y.second - y.first).coerceIn(0.1, 999.0), (z.second - z.first).coerceIn(0.1, 999.0)).write(file)
            return subtract(model, t, listOf(file to Vec3d((x.first + x.second) / 2, (y.first + y.second) / 2, (z.first + z.second) / 2)))
        }

        /** Cuts all [tools] (STL, centre) out of object [t]; leaves the model untouched on failure. */
        private fun subtract(model: Model, t: Int, tools: List<Pair<File, Vec3d>>): String? {
            val before = model.objectsCount
            val multi = model.getUsedFilaments(t).size > 1 && model.getObjectPartCount(t) > 1
            for ((file, c) in tools) {
                val tool = Model(file)
                try { model.addObject(tool, 0) } finally { tool.release() }
                val i = model.objectsCount - 1
                val (a, b) = bounds(model, i)
                model.translate(i, c.x - (a.x + b.x) / 2, c.y - (a.y + b.y) / 2, c.z - (a.z + b.z) / 2)
            }
            val r = model.booleanObjects(intArrayOf(t) + IntArray(tools.size) { before + it }, BooleanOperation.DIFFERENCE)
            tools.map { it.first.parentFile }.distinct().forEach { it?.deleteRecursively() }
            if (r < 0) {
                while (model.objectsCount > before) model.deleteObject(model.objectsCount - 1)
                renderer.resetGlModels()
                return booleanText(r, true)
            }
            if (multi) notes += "Die Schichtfarben sind dabei zu einer Farbe verschmolzen, färb sie bitte danach neu."
            replaced(t, r)
            return null
        }

        /** Puts the version changed in Blender exactly where the part was. */
        private fun replace(model: Model, t: Int, c: AiCommand.Script): String? {
            val built = c.built ?: return "das Ergebnis aus Blender fehlt"
            if (sourceKey(model, t) != c.source) return "das Teil hat sich inzwischen geändert, sag mir bitte nochmal, was ich machen soll"
            val used = model.getUsedFilaments(t)
            if (model.hasPaint(t) || used.size > 1) notes += "Die Farben am Teil musst du danach neu setzen."
            addAt(model, built.file, c.origin[0] + built.min[0], c.origin[1] + built.min[1], c.origin[2] + built.min[2])
            val added = model.objectsCount - 1
            model.setUniformFilament(added, used.firstOrNull() ?: 1)
            if (built.min[2] < -0.01) model.ensureOnBed(added)
            model.deleteObject(t)
            replaced(t, model.objectsCount - 1)
            return null
        }

        private fun replaced(t: Int, r: Int) {
            for (i in order.indices) order[i] = if (order[i] == t) r else if (order[i] > t) order[i] - 1 else order[i]
            renderer.resetGlModels()
            renderer.setSelectedObject(r)
            primary = r
        }

        // -------------------------------------------------------------- cutting at heights

        private inner class HeightOffset(val delta: Double) : Exception()

        /** Works on a copy and swaps it in only when everything succeeded. */
        private fun onCopy(model: Model, block: (Model, Double) -> Int): String? {
            var offset = 0.0
            repeat(2) {
                val work = Model.merge(model)
                try {
                    val r = block(work, offset)
                    model.replaceContentsFrom(work)
                    replaced(primary, r)
                    return null
                } catch (e: HeightOffset) {
                    offset += e.delta
                } catch (e: CadError) {
                    return e.message
                } finally { work.release() }
            }
            return "das Teil ließ sich nicht auf dieser Höhe trennen"
        }

        /** Splits object [t] at world height [z]; returns indices of the upper and lower part, both left in place. */
        private fun cutAt(work: Model, t: Int, z: Double, offset: Double): Pair<Int, Int> {
            val (mn, mx) = bounds(work, t)
            val before = work.objectsCount
            if (!work.cut(t, z + offset, 0.0, 0.0, true, true)) throw CadError("die Engine konnte das Teil hier nicht trennen")
            if (work.objectsCount != before + 1) {
                if (offset == 0.0 && abs(mn.z) > 0.01) throw HeightOffset(-mn.z)
                throw CadError("die Engine konnte das Teil hier nicht trennen")
            }
            val up = work.objectsCount - 2; val low = up + 1
            val (la, lb) = bounds(work, low)
            val got = lb.z - la.z; val want = z - mn.z
            if (abs(got - want) > 0.02) {
                if (offset != 0.0) throw CadError("das Teil ließ sich nicht genau auf dieser Höhe trennen")
                throw HeightOffset(want - got)
            }
            work.translate(low, 0.0, 0.0, mn.z - la.z)
            val (ua, _) = bounds(work, up)
            // The native cut puts the upper part 20 mm aside and onto the bed.
            work.translate(up, -20.0, -20.0, z - ua.z)
            val (u1, u2) = bounds(work, up); val (l1, l2) = bounds(work, low)
            if (abs(minOf(u1.x, l1.x) - mn.x) > 0.05 || abs(maxOf(u2.x, l2.x) - mx.x) > 0.05 ||
                abs(minOf(u1.y, l1.y) - mn.y) > 0.05 || abs(maxOf(u2.y, l2.y) - mx.y) > 0.05 || abs(u2.z - mx.z) > 0.05
            ) throw CadError("die getrennten Teile passten nicht mehr zusammen, ich habe nichts geändert")
            return up to low
        }

        private fun stretch(work: Model, t: Int, c: AiCommand.StretchZ, offset: Double): Int {
            val (mn, mx) = bounds(work, t)
            val z = mn.z + (c.atMm ?: ((mx.z - mn.z) / 2))
            if (z <= mn.z + 0.2 || z >= mx.z - 0.2) throw CadError("diese Höhe liegt nicht im Teil")
            val (up, low) = cutAt(work, t, z, offset)
            val (a, b) = bounds(work, up)
            val s = Vec3d(); work.getScale(up, s)
            work.scale(up, abs(s.x), abs(s.y), abs(s.z) * (b.z - a.z + c.byMm) / (b.z - a.z))
            val (na, nb) = bounds(work, up)
            // Overlap a hair so the halves join into one solid.
            work.translate(up, (a.x + b.x - na.x - nb.x) / 2, (a.y + b.y - na.y - nb.y) / 2, z - 0.01 - na.z)
            val r = work.booleanObjects(intArrayOf(low, up), BooleanOperation.UNION)
            if (r < 0) throw CadError(booleanText(r, false))
            return r
        }

        /** Gives everything between two heights its own filament by splitting the object into exact parts. */
        private fun colorBand(model: Model, t: Int, from: Double, to: Double, color: AiCommand.ColorRef): String? {
            val slot = AiAppActions.slotOf(color) ?: return AiAppActions.colorProblem(color)
            if (model.hasPaint(t)) notes += "Die aufgemalten Farben an diesem Teil gingen beim Einfärben der Schichten verloren. Seiten und Schichten zusammen gehen leider nicht."
            return onCopy(model) { work, offset ->
                val (mn, mx) = bounds(work, t)
                val rest = ArrayList<Int>()
                var piece = t
                if (mn.z + to < mx.z - 1e-3) { val (up, low) = cutAt(work, piece, mn.z + to, offset); rest += up; piece = low }
                if (from > 1e-3) { val (up, low) = cutAt(work, piece, mn.z + from, offset); rest += low; piece = up }
                // The second cut removed the last object and appended two, so the first upper part keeps its index;
                // the lower part is always the last one.
                work.setUniformFilament(piece, slot)
                if (rest.isEmpty()) piece else {
                    val r = work.combineObjectsAsParts(intArrayOf(rest.last()) + rest.dropLast(1) + piece)
                    if (r < 0) throw CadError("die Schichten ließen sich nicht wieder zusammenfügen")
                    r
                }
            }
        }

        private fun viewFace(): AiCommand.Face = renderer.camera.getDirForward().let { AiMeshInsight.facing(doubleArrayOf(it.x, it.y, it.z)) }

        private fun colorSide(model: Model, t: Int, command: AiCommand.ColorSide): String? {
            val slot = AiAppActions.slotOf(command.color) ?: return AiAppActions.colorProblem(command.color)
            if (model.getObjectPartCount(t) != 1) return "das Teil besteht schon aus mehreren Farbschichten oder Einzelteilen, da kann ich keine einzelne Seite färben"
            val face = if (command.face == AiCommand.Face.VIEW) viewFace() else command.face
            val file = export(model, t)
            val mesh = try { MeshSolidify.read3mf(file) } finally { file.parentFile?.deleteRecursively() } ?: return "ich konnte das Teil nicht lesen"
            val total = mesh.f.size / 3
            if (total != model.getTriangleCount(t)) return "bei verknüpften Kopien kann ich keine einzelne Seite färben"
            val hit = AiMeshInsight.trianglesFacing(mesh.v, mesh.f, face)
            if (hit.isEmpty()) return "auf der Seite ${face.label} gibt es keine passende Fläche"
            if (hit.size.toLong() * total > 2_500_000_000L) return "das Modell hat zu viele Dreiecke dafür. Vereinfache es vorher im Modell-Menü"
            val session = PaintSession(model, t, 0)
            if (!session.isValid()) return "die Malfunktion ließ sich nicht starten"
            try {
                val v = mesh.v; val f = mesh.f
                for (i in hit) {
                    val c = DoubleArray(3) { k -> (v[f[i * 3] * 3 + k].toDouble() + v[f[i * 3 + 1] * 3 + k] + v[f[i * 3 + 2] * 3 + k]) / 3 }
                    session.bucket(c, i, slot, false, 0.0)
                }
                session.commit()
            } finally { session.end() }
            model.markStateChanged()
            renderer.resetGlModels()
            if (command.face == AiCommand.Face.VIEW) notes += "Gefärbt habe ich die Seite ${face.label}."
            return null
        }
    }
}
