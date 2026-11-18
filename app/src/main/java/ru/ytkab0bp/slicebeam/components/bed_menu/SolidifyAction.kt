package ru.ytkab0bp.slicebeam.components.bed_menu

import android.util.Log
import android.view.View
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.MeshSolidify
import ru.ytkab0bp.slicebeam.utils.Vec3d
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.view.SnackbarsLayout
import java.io.File

/** CADslicebuilder: "Massiv machen" rebuilds the selected object (e.g. a 3D scan) as a closed solid. */
internal object SolidifyAction {
    fun show(fragment: BedFragment, anchor: View) {
        val ctx = anchor.context
        val labels = arrayOf(
            ctx.getString(R.string.SolidifyFine),
            ctx.getString(R.string.SolidifyNormal),
            ctx.getString(R.string.SolidifyCoarse),
        )
        val sizes = doubleArrayOf(0.3, 0.5, 1.0)
        android.app.AlertDialog.Builder(ctx)
            .setTitle(R.string.SolidifyTitle)
            .setItems(labels) { _, which -> run(fragment, sizes[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun snack(type: SnackbarsLayout.Type, res: Int, vararg args: Any) {
        ViewUtils.postOnMainThread { SliceBeam.EVENT_BUS.fireEvent(NeedSnackbarEvent(type, res, *args)) }
    }

    private fun run(fragment: BedFragment, voxel: Double) {
        val glView = fragment.glView ?: return
        glView.queueEvent {
            val renderer = glView.renderer
            val snapshot = renderer.captureSelectionSnapshot() ?: return@queueEvent
            val model = snapshot.model
            val index = snapshot.primaryObject
            if (index < 0) return@queueEvent
            var name = model.getObjectName(index)?.takeIf { it.isNotBlank() } ?: "Objekt"
            name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            if (!name.endsWith(".stl", ignoreCase = true)) name += ".stl"
            val oldMin = Vec3d(); val oldMax = Vec3d()
            model.getBoundingBoxExact(index, oldMin, oldMax)
            val dir = File(SliceBeam.requireInstance().cacheDir, "solidify").apply { deleteRecursively(); mkdirs() }
            val source = File(dir, "source.3mf")
            val tmp = Model()
            try {
                tmp.addObject(model, index)
                tmp.export3mf(SliceBeam.getCurrentConfigFile().absolutePath, source.absolutePath)
            } catch (e: Exception) {
                Log.e("Solidify", "Export failed", e)
                snack(SnackbarsLayout.Type.ERROR, R.string.SolidifyFailed)
                return@queueEvent
            } finally {
                tmp.release()
            }
            snack(SnackbarsLayout.Type.INFO, R.string.SolidifyRunning)
            IOUtils.IO_POOL.execute {
                try {
                    val mesh = MeshSolidify.read3mf(source) ?: throw IllegalStateException("No mesh in export")
                    val solid = MeshSolidify.solidify(mesh, voxel) { }
                    val out = File(dir, name)
                    MeshSolidify.writeStl(solid, out)
                    glView.queueEvent {
                        if (!renderer.isSelectionSnapshotCurrent(snapshot)) {
                            snack(SnackbarsLayout.Type.WARNING, R.string.ModelSelectionChanged)
                            return@queueEvent
                        }
                        val loaded = Model(out)
                        try { model.addObject(loaded, 0) } finally { loaded.release() }
                        val added = model.objectsCount - 1
                        val newMin = Vec3d(); val newMax = Vec3d()
                        model.getBoundingBoxExact(added, newMin, newMax)
                        model.translate(added,
                            (oldMin.x + oldMax.x) / 2 - (newMin.x + newMax.x) / 2,
                            (oldMin.y + oldMax.y) / 2 - (newMin.y + newMax.y) / 2,
                            oldMin.z - newMin.z)
                        model.deleteObject(index)
                        model.resetBoundingBox()
                        renderer.setSelectedObject(-1)
                        renderer.resetGlModels()
                        glView.requestRender()
                        ViewUtils.postOnMainThread {
                            fragment.updateModel()
                            SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent())
                            SliceBeam.EVENT_BUS.fireEvent(NeedSnackbarEvent(SnackbarsLayout.Type.DONE, R.string.SolidifyDone, solid.triangleCount))
                        }
                    }
                } catch (e: Throwable) {
                    Log.e("Solidify", "Solidify failed", e)
                    snack(SnackbarsLayout.Type.ERROR, R.string.SolidifyFailed)
                }
            }
        }
    }
}
