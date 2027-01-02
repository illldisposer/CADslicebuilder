package ru.ytkab0bp.slicebeam.render
import android.opengl.GLES30.*
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.util.Log
import androidx.core.graphics.ColorUtils
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.config.ConfigObject
import ru.ytkab0bp.slicebeam.config.ProfileSettingsRepository
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent
import ru.ytkab0bp.slicebeam.events.ObjectSurfacePlacementTapEvent
import ru.ytkab0bp.slicebeam.events.SelectedObjectChangedEvent
import ru.ytkab0bp.slicebeam.slic3r.Bed3D
import ru.ytkab0bp.slicebeam.slic3r.BooleanOperation
import ru.ytkab0bp.slicebeam.slic3r.GCodeProcessorResult
import ru.ytkab0bp.slicebeam.slic3r.GCodeViewer
import ru.ytkab0bp.slicebeam.slic3r.GLModel
import ru.ytkab0bp.slicebeam.slic3r.GLShaderProgram
import ru.ytkab0bp.slicebeam.slic3r.GLShadersManager
import ru.ytkab0bp.slicebeam.slic3r.LargeModelPick
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.slic3r.ModelMirrorAxis
import ru.ytkab0bp.slicebeam.slic3r.ObjectBounds3D
import ru.ytkab0bp.slicebeam.slic3r.ObjectDistributionAxis
import ru.ytkab0bp.slicebeam.slic3r.ObjectGroupDistribution
import ru.ytkab0bp.slicebeam.slic3r.ObjectPlacement
import ru.ytkab0bp.slicebeam.slic3r.ObjectPlacementDelta
import ru.ytkab0bp.slicebeam.slic3r.Native
import ru.ytkab0bp.slicebeam.slic3r.PaintGroup
import ru.ytkab0bp.slicebeam.slic3r.Slic3rUtils
import ru.ytkab0bp.slicebeam.theme.ThemesRepo
import ru.ytkab0bp.slicebeam.utils.DoubleMatrix
import ru.ytkab0bp.slicebeam.utils.DrillPlacement
import ru.ytkab0bp.slicebeam.utils.DrillSpec
import ru.ytkab0bp.slicebeam.utils.FillBedPlanner
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.PrimitiveStlWriter
import ru.ytkab0bp.slicebeam.utils.Vec3d
import ru.ytkab0bp.slicebeam.utils.tr
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.view.GLView

enum class ModelAlignmentAxis { MIN_X, CENTER_X, MAX_X, MIN_Y, CENTER_Y, MAX_Y, BASE_Z, CENTER_Z, MAX_Z }
internal const val MODEL_EDIT_STALE_SELECTION = -2
internal const val MODEL_EDIT_SURFACE_NEEDS_SIMPLIFICATION = -3
internal const val MODEL_EDIT_OPERATION_FAILED = -4
internal const val MODEL_EDIT_ROLLBACK_FAILED = -5
// CADslicebuilder drill results. Native Boolean statuses (-1..-7) pass through unchanged, so these stay clear of them.
internal const val MODEL_DRILL_STALE_SELECTION = -100
internal const val MODEL_DRILL_FAILED = -101

class GLRenderer(glView:GLView):GLSurfaceView.Renderer {
var camera = Camera()
var projectionMatrix = DoubleArray(16)
private var modelMatrix = DoubleArray(16)
private var normalMatrix = DoubleArray(12)
private var outModelMatrix = DoubleArray(16)
private var cutPlaneModelMatrix = DoubleArray(16)
private var cutPlaneOutModelMatrix = DoubleArray(16)
var viewportWidth:Int = 0
var viewportHeight:Int = 0
private var cameraIsDirty = true
// Instance values, should be released
 var bed: Bed3D? = null
private var lastConfigUid:Int = 0
private var shadersManager: GLShadersManager? = null
private var backgroundModel: GLModel? = null
private var selectionModel: GLModel? = null
private var glModels = ArrayList<GLModel>()
var model:Model? = null
set(model) {
field = model
surfacePlacementTargetObject = -1
surfacePlacementSelection = null
surfaceDrillSpec = null
if (previewPaletteModel !== model) {
    previewPaletteModel = null
    previewPalette = null
}
resetGlModels()
}
// Draggable prime tower preview. Drawn in bed coordinates and committed to wipe_tower_x/y.
 private var primeTowerModel: GLModel? = null
private var currentPlateIndex = 0
private var primeTowerPreviewX = Double.NaN
private var primeTowerPreviewY = Double.NaN
private var primeTowerGrabOffsetX = Double.NaN
private var primeTowerGrabOffsetY = Double.NaN
private var primeTowerWidth = -1.0
private var primeTowerDepth = -1.0
private var primeTowerHeight = 14.0
private val primeTowerBedHits = ArrayList<GLModel.HitResult>()
// Inactive plates of a multi-plate project. Each Model is bed-local; offsets are the plate's
 // grid position relative to the active plate (which always renders at the origin). Models are
 // owned by BedFragment; only the GLModels here are owned by the renderer.
 private val inactivePlateModels = ArrayList<Model>()
private val inactivePlateGlModels = ArrayList<MutableList<GLModel>>()
private val inactivePlateOffsets = ArrayList<DoubleArray>()
private var inactivePlateSimplePreview: Boolean? = null
private val plateViewMatrix = DoubleArray(16)
var gcodeResult: GCodeProcessorResult? = null
var viewer: GCodeViewer? = null
internal var isViewerEnabled:Boolean = false
// Primary selection (drives the transform gizmo, flatten, fill-bed, duplicate).
 // selectedObjects holds the full multi-selection; when non-empty it always contains selectedObject.
 var selectedObject = -1
private val selectedObjects = LinkedHashSet<Int>()
@Volatile private var surfacePlacementTargetObject = -1
private var surfacePlacementSelection: ModelSelectionSnapshot? = null
private var surfacePlacementBooleanOperation: BooleanOperation? = null
private var surfaceDrillSpec: DrillSpec? = null
val isSurfacePlacementActive: Boolean
    get() = surfacePlacementTargetObject >= 0
private var selX:Double = 0.toDouble()
private var selY:Double = 0.toDouble()
private var selZ:Double = 0.toDouble()
private var selRotX:Double = 0.toDouble()
private var selRotY:Double = 0.toDouble()
private var selRotZ:Double = 0.toDouble()
private var selScaleX = 1.0
private var selScaleY = 1.0
private var selScaleZ = 1.0
private var selectionTransformPivot = Vec3d()
private var selectionTransformIsGroup = false
private var lastDraw:Long = 0
private lateinit var glView: GLView
private var translate = Vec3d()
private var rotate = Vec3d()
private var raycastHits = ArrayList<GLModel.HitResult>()
private var lastApproximateSurfaceWarningAt = 0L
private var bbMin = Vec3d()
private var bbMax = Vec3d()
private var isInFlattenMode:Boolean = false
private var flattenPlanes = ArrayList<GLModel>()
@get:Synchronized var isInMeasureMode = false
@Synchronized set(enabled) {
field = enabled
if (!enabled)
{
clearMeasurePoints()
}
}
@get:Synchronized @set:Synchronized var isInEmbossMode = false
@Volatile var isStandaloneTextPlacementMode = false
private var measurePointA:Vec3d? = null
private var measurePointB:Vec3d? = null
private var measurePointModel:GLModel? = null
private var cutPlaneVisible = false
private var cutPlaneZ:Float = 0.toFloat()
private var cutPlaneRotX:Float = 0.toFloat()
private var cutPlaneRotY:Float = 0.toFloat()
private var cutPlaneMin = Vec3d()
private var cutPlaneMax = Vec3d()
private var cutPlaneDirty = false
private var cutPlaneVBO = -1
private var cutPlaneVAO = -1
private var cutPlaneVertexBuffer: java.nio.FloatBuffer? = null
private val cutConnectorPreviews = java.util.HashMap<Int, MutableList<CutConnectorPreview>>()
private var cutConnectorPlacement = false
private var cutConnectorRadius = 5.0f
private var cutConnectorHeight = 10.0f
private var cutConnectorType = 0
private var cutConnectorsDirty = true
private var cutConnectorsVBO = -1
private var cutConnectorsVAO = -1
private var cutConnectorsVertexCount = 0
private var cutConnectorsVertexBuffer: java.nio.FloatBuffer? = null
private var paintGroup: PaintGroup? = null
/** Live colors of each part and the parts that have to be drawn again. */
private val paintPartOverlays = HashMap<Int, List<PaintOverlay>>()
private val paintDirtyParts = HashSet<Int>()
/** Position and normal of the last dab, so a slow swipe does not paint the same spot over and over. */
private var lastPaintDab: GLModel.HitResult? = null
@Volatile private var paintHistoryObserver: ((canUndo: Boolean, canRedo: Boolean) -> Unit)? = null
var paintObject = -1
/** Render-only base material preview while a color-paint session is still staged. */
private var paintBaseFilamentPreview: Int? = null
/** Avoid rebuilding full-mesh paint overlays for every high-frequency touch move. */
private var lastPaintOverlayRebuildAtMs = 0L
private var paintOverlayRebuildPending = false
private var paintOverlayRefreshScheduled = false
private var paintOverlayRefreshGeneration = 0L
private val PAINT_OVERLAY_PREVIEW_INTERVAL_MS = 40L
/** A size change reuses the EGL context; only a newly created context needs GL resource rebuild. */
private var surfaceNeedsResourceRebuild = true
// ---- Multi-color painting (all methods run on the GL thread) ----
 @Volatile var isPaintMode:Boolean = false
var paintFilament = 2 // 1-based palette index; 1 = base, so default to first painted color
var paintTool = PAINT_TOOL_BRUSH
var paintBrushRadius = 4.0 // mm
var heightBandWidth = 10.0 // mm
var bucketAngleThreshold = 30.0 // degrees
var isBrushSphere = false
private var paintPalette = IntArray(0)
private var previewPaletteModel: Model? = null
private var previewPalette: IntArray? = null

/** Display the colors of assigned printer gates without changing 3MF filament temperatures. GL thread only. */
fun setAssignedSlotPreview(target: Model, colors: IntArray?) {
    previewPaletteModel = target
    previewPalette = colors?.copyOf()
}
private val paintOverlays = ArrayList<PaintOverlay>()
// Persisted painting per object (built from committed mmu data), so colors stay after exiting paint mode.
 private val committedOverlays = java.util.HashMap<Int, MutableList<PaintOverlay>>()
// Cached per-frame values to avoid repeated lookups inside onDrawFrame
 private var cachedAccentColor:Int = 0
private var cachedHoverColor:Int = 0
private var cachedBgTop:Int = 0
private var cachedBgBottom:Int = 0
val isModelMultiColor:Boolean
get() {
if (this.model == null || this.model!!.pointer == 0L || this.model!!.objectsCount == 0) return false
var hasPaint = false
val activeExtruders = java.util.HashSet<Int>()
for (i in 0 until this.model!!.objectsCount)
{
if (this.model!!.hasPaint(i)) hasPaint = true
activeExtruders.addAll(this.model!!.getUsedFilaments(i).toList())
}
return hasPaint || activeExtruders.size > 1
}
val selectedObjectsCount:Int
get() {
return selectedObjects.size
}
/** Returns a stable snapshot of the current multi-selection. Must be called on the GL thread. */
fun selectedObjectIndices(): IntArray = selectedObjects.sorted().toIntArray()

/** Captures the model and selection for a delayed dialog or multi-step model edit. GL-thread only. */
internal fun captureSelectionSnapshot(allowEmptySelection: Boolean = false): ModelSelectionSnapshot? {
    val activeModel = model ?: return null
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }.toIntArray()
    val primary = selectedObject
    if ((!allowEmptySelection && indices.isEmpty()) || (indices.isNotEmpty() && primary !in indices)) return null
    return ModelSelectionSnapshot(activeModel, activeModel.geometryRevision, activeModel.objectsCount, primary, indices)
}

/** Revalidates a captured selection immediately before a delayed edit. GL-thread only. */
internal fun isSelectionSnapshotCurrent(snapshot: ModelSelectionSnapshot): Boolean = snapshot.matches(
    model,
    selectedObject,
    selectedObjectIndices(),
)

/** Revalidates model and selected objects while allowing consecutive edits to advance geometry. */
internal fun isSelectionBindingCurrent(snapshot: ModelSelectionSnapshot): Boolean =
    model === snapshot.model &&
        snapshot.model.objectsCount == snapshot.objectCount &&
        selectedObject == snapshot.primaryObject &&
        selectedObjectIndices().contentEquals(snapshot.selectedIndices)

/** Cache the common preview pivot while on the GL thread so group transforms preview as a unit. */
fun prepareSelectionTransformPreview() {
    val activeModel = model ?: run { selectionTransformIsGroup = false; return }
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    selectionTransformIsGroup = indices.size > 1
    if (indices.isEmpty()) return
    var minX = Double.POSITIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var minZ = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    var maxZ = Double.NEGATIVE_INFINITY
    for (index in indices) {
        activeModel.getBoundingBoxExact(index, bbMin, bbMax)
        minX = minOf(minX, bbMin.x); minY = minOf(minY, bbMin.y); minZ = minOf(minZ, bbMin.z)
        maxX = maxOf(maxX, bbMax.x); maxY = maxOf(maxY, bbMax.y); maxZ = maxOf(maxZ, bbMax.z)
    }
    selectionTransformPivot.set((minX + maxX) / 2.0, (minY + maxY) / 2.0, (minZ + maxZ) / 2.0)
}

/** Apply the same rotation to each selected model around the group bounds center. */
fun rotateSelectedObjects(x: Double, y: Double, z: Double): Boolean {
    val activeModel = model ?: return false
    if (!listOf(x, y, z).all(Double::isFinite)) return false
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.isEmpty()) return false
    val before = indices.associateWith { selectionObjectBounds(activeModel, it) }
    val pivot = enclosingSelectionBounds(before.values).center()
    val rotation = DoubleArray(16)
    DoubleMatrix.setIdentityM(rotation, 0)
    DoubleMatrix.rotateM(rotation, 0, Math.toDegrees(x), 1.0, 0.0, 0.0)
    DoubleMatrix.rotateM(rotation, 0, Math.toDegrees(y), 0.0, 1.0, 0.0)
    DoubleMatrix.rotateM(rotation, 0, Math.toDegrees(z), 0.0, 0.0, 1.0)
    for (index in indices) {
        val oldCenter = before.getValue(index).center()
        val relative = doubleArrayOf(oldCenter.x - pivot.x, oldCenter.y - pivot.y, oldCenter.z - pivot.z, 0.0)
        val rotated = DoubleArray(4)
        DoubleMatrix.multiplyMV(rotated, 0, rotation, 0, relative, 0)
        val desired = Vec3d(pivot.x + rotated[0], pivot.y + rotated[1], pivot.z + rotated[2])
        activeModel.rotate(index, x, y, z)
        val rotatedCenter = selectionObjectBounds(activeModel, index).center()
        activeModel.translate(index, desired.x - rotatedCenter.x, desired.y - rotatedCenter.y, desired.z - rotatedCenter.z)
        invalidateGlModel(index)
    }
    placeSelectionOnBed(activeModel, indices)
    setSelectionRotation(0.0, 0.0, 0.0)
    prepareSelectionTransformPreview()
    glView.requestRender()
    return true
}

/** Scale each selected object by the primary object's relative factor around the group center. */
fun scaleSelectedObjects(targetX: Double, targetY: Double, targetZ: Double): Boolean {
    val activeModel = model ?: return false
    if (!listOf(targetX, targetY, targetZ).all { it.isFinite() && it > 0.0 }) return false
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.isEmpty()) return false
    val primary = selectedObject.takeIf { it in indices } ?: return false
    val primaryScale = Vec3d()
    activeModel.getScale(primary, primaryScale)
    if (listOf(primaryScale.x, primaryScale.y, primaryScale.z).any { !it.isFinite() || it <= 0.0 }) return false
    val ratio = Vec3d(targetX / primaryScale.x, targetY / primaryScale.y, targetZ / primaryScale.z)
    if (listOf(ratio.x, ratio.y, ratio.z).any { !it.isFinite() || it <= 0.0 }) return false
    val before = indices.associateWith { selectionObjectBounds(activeModel, it) }
    val pivot = enclosingSelectionBounds(before.values).center()
    val targetScales = indices.associateWith { index ->
        val currentScale = Vec3d()
        activeModel.getScale(index, currentScale)
        Vec3d(currentScale.x * ratio.x, currentScale.y * ratio.y, currentScale.z * ratio.z)
    }
    // Validate the full selection before mutating any object. A bad scale must never
    // leave a partially transformed group.
    if (targetScales.values.any { scale ->
            listOf(scale.x, scale.y, scale.z).any { !it.isFinite() || it <= 0.0 }
        }) return false
    for (index in indices) {
        val oldCenter = before.getValue(index).center()
        val nextScale = targetScales.getValue(index)
        activeModel.scale(index, nextScale.x, nextScale.y, nextScale.z)
        val scaledCenter = selectionObjectBounds(activeModel, index).center()
        val desired = Vec3d(
            pivot.x + (oldCenter.x - pivot.x) * ratio.x,
            pivot.y + (oldCenter.y - pivot.y) * ratio.y,
            pivot.z + (oldCenter.z - pivot.z) * ratio.z,
        )
        activeModel.translate(index, desired.x - scaledCenter.x, desired.y - scaledCenter.y, desired.z - scaledCenter.z)
        invalidateGlModel(index)
    }
    placeSelectionOnBed(activeModel, indices)
    setSelectionScale(1.0, 1.0, 1.0)
    prepareSelectionTransformPreview()
    glView.requestRender()
    return true
}

/** Mirror each selected object in place while keeping the selection's relative placement intact. */
fun mirrorSelectedObjects(axis: ModelMirrorAxis): Boolean {
    val activeModel = model ?: return false
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.isEmpty()) return false

    // Snapshot all bounds before touching native geometry. Mirroring is centered per object,
    // so X/Y placement and group spacing remain unchanged; Z is corrected for the group as
    // a whole to keep every object's relative height intact.
    for (index in indices) {
        activeModel.mirror(index, axis)
        invalidateGlModel(index)
    }
    val mirroredBounds = indices.map { selectionObjectBounds(activeModel, it) }
    val groupMinZ = mirroredBounds.minOf { it.min.z }
    val bedZ = bed?.getVolumeMin()?.z ?: 0.0
    val deltaZ = bedZ - groupMinZ
    if (deltaZ.isFinite() && kotlin.math.abs(deltaZ) > 1e-9) {
        indices.forEach { index ->
            activeModel.translate(index, 0.0, 0.0, deltaZ)
            invalidateGlModel(index)
        }
    }
    // Let the next transform preview use the current multi-selection pivot.
    prepareSelectionTransformPreview()
    glView.requestRender()
    return true
}

/** Align the selected group to the primary object's X/Y center or Z base. GL-thread only. */
internal fun alignSelectedObjects(axis: ModelAlignmentAxis, expectedSelection: ModelSelectionSnapshot? = null): Boolean {
    val activeModel = model ?: return false
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return false
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.size < 2) return false
    val primary = selectedObject.takeIf { it in indices } ?: indices.first()
    val bounds = LinkedHashMap<Int, ObjectBounds3D>(indices.size)
    for (index in indices) {
        activeModel.getBoundingBoxExact(index, bbMin, bbMax)
        val objectBounds = ObjectBounds3D(bbMin.x, bbMin.y, bbMin.z, bbMax.x, bbMax.y, bbMax.z)
        if (ObjectPlacement.enclosing(listOf(objectBounds)) == null) return false
        bounds[index] = objectBounds
    }
    val reference = bounds[primary] ?: return false
    val target = when (axis) {
        ModelAlignmentAxis.MIN_X -> reference.minX
        ModelAlignmentAxis.CENTER_X -> (reference.minX + reference.maxX) / 2.0
        ModelAlignmentAxis.MAX_X -> reference.maxX
        ModelAlignmentAxis.MIN_Y -> reference.minY
        ModelAlignmentAxis.CENTER_Y -> (reference.minY + reference.maxY) / 2.0
        ModelAlignmentAxis.MAX_Y -> reference.maxY
        ModelAlignmentAxis.BASE_Z -> reference.minZ
        ModelAlignmentAxis.CENTER_Z -> (reference.minZ + reference.maxZ) / 2.0
        ModelAlignmentAxis.MAX_Z -> reference.maxZ
    }
    val deltas = indices.associateWith { index ->
        val item = bounds.getValue(index)
        when (axis) {
            ModelAlignmentAxis.MIN_X -> target - item.minX
            ModelAlignmentAxis.CENTER_X -> target - (item.minX + item.maxX) / 2.0
            ModelAlignmentAxis.MAX_X -> target - item.maxX
            ModelAlignmentAxis.MIN_Y -> target - item.minY
            ModelAlignmentAxis.CENTER_Y -> target - (item.minY + item.maxY) / 2.0
            ModelAlignmentAxis.MAX_Y -> target - item.maxY
            ModelAlignmentAxis.BASE_Z -> target - item.minZ
            ModelAlignmentAxis.CENTER_Z -> target - (item.minZ + item.maxZ) / 2.0
            ModelAlignmentAxis.MAX_Z -> target - item.maxZ
        }
    }
    if (deltas.values.any { !it.isFinite() }) return false
    var changed = false
    for (index in indices) {
        val delta = deltas.getValue(index)
        if (kotlin.math.abs(delta) <= 1e-9) continue
        when (axis) {
            ModelAlignmentAxis.MIN_X,
            ModelAlignmentAxis.CENTER_X -> activeModel.translate(index, delta, 0.0, 0.0)
            ModelAlignmentAxis.MAX_X -> activeModel.translate(index, delta, 0.0, 0.0)
            ModelAlignmentAxis.MIN_Y,
            ModelAlignmentAxis.CENTER_Y -> activeModel.translate(index, 0.0, delta, 0.0)
            ModelAlignmentAxis.MAX_Y -> activeModel.translate(index, 0.0, delta, 0.0)
            ModelAlignmentAxis.BASE_Z,
            ModelAlignmentAxis.CENTER_Z,
            ModelAlignmentAxis.MAX_Z -> activeModel.translate(index, 0.0, 0.0, delta)
        }
        invalidateGlModel(index)
        changed = true
    }
    if (!changed) return false
    activeModel.resetBoundingBox()
    prepareSelectionTransformPreview()
    glView.requestRender()
    return true
}

/** Distribute three or more selected objects with equal clear gaps along one axis. GL-thread only. */
internal fun distributeSelectedObjects(axis: ObjectDistributionAxis, expectedSelection: ModelSelectionSnapshot? = null): Boolean {
    val activeModel = model ?: return false
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return false
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.size < 3) return false
    val bounds = LinkedHashMap<Int, ObjectBounds3D>(indices.size)
    for (index in indices) {
        activeModel.getBoundingBoxExact(index, bbMin, bbMax)
        val item = ObjectBounds3D(bbMin.x, bbMin.y, bbMin.z, bbMax.x, bbMax.y, bbMax.z)
        if (ObjectPlacement.enclosing(listOf(item)) == null) return false
        bounds[index] = item
    }
    // Plan the entire operation before mutating native state, so invalid or crowded layouts
    // cannot leave a partially distributed selection.
    val deltas = ObjectGroupDistribution.plan(bounds, axis) ?: return false
    val changed = deltas.filterValues { delta ->
        kotlin.math.abs(delta.x) > 1e-9 || kotlin.math.abs(delta.y) > 1e-9 || kotlin.math.abs(delta.z) > 1e-9
    }
    if (changed.isEmpty()) return false
    changed.forEach { (index, delta) ->
        activeModel.translate(index, delta.x, delta.y, delta.z)
        invalidateGlModel(index)
    }
    activeModel.resetBoundingBox()
    prepareSelectionTransformPreview()
    glView.requestRender()
    return true
}

/** Auto-orient the given objects individually while keeping each object's center fixed. GL-thread only. */
/** What the last automatic orientation found, for the message afterwards. */
@Volatile internal var orientationReport: ru.ytkab0bp.slicebeam.slic3r.BestOrientation.Report? = null
    private set

/** Turns each object into the pose with the least extra filament that fits the printer, standing on the plate. */
internal fun orientObjects(activeModel: Model, indices: List<Int>, seconds: Double = 4.0): Int {
    orientationReport = null
    val bedMin = bed?.getVolumeMin() ?: return 0
    val bedMax = bed?.getVolumeMax() ?: return 0
    if (indices.isEmpty()) return 0
    orientationReport = ru.ytkab0bp.slicebeam.slic3r.BestOrientation.applyAll(activeModel, indices, bedMin, bedMax, seconds)
    indices.forEach { invalidateGlModel(it) }
    activeModel.resetBoundingBox()
    prepareSelectionTransformPreview()
    glView.requestRender()
    return indices.size
}

/** Auto-orient every selected object individually. GL-thread only. */
fun autoOrientSelectedObjects(): Int = autoOrientSelectedObjects(null)

/** Keep delayed UI actions bound to the selection they were opened for. GL-thread only. */
internal fun autoOrientSelectedObjects(expectedSelection: ModelSelectionSnapshot?): Int {
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val activeModel = model ?: return 0
    val indices = (expectedSelection?.selectedIndices?.toList() ?: selectedObjectIndices().toList())
        .filter { it in 0 until activeModel.objectsCount }
    return orientObjects(activeModel, indices)
}

/** Auto-orient every workspace object individually. GL-thread only. */
fun autoOrientAllObjects(): Int {
    val activeModel = model ?: return 0
    return orientObjects(activeModel, (0 until activeModel.objectsCount).toList())
}

private data class SelectionBounds(val min: Vec3d, val max: Vec3d) {
    fun center() = Vec3d((min.x + max.x) / 2.0, (min.y + max.y) / 2.0, (min.z + max.z) / 2.0)
}

private fun selectionObjectBounds(activeModel: Model, index: Int): SelectionBounds {
    val min = Vec3d(); val max = Vec3d()
    activeModel.getBoundingBoxExact(index, min, max)
    return SelectionBounds(min, max)
}

private fun enclosingSelectionBounds(bounds: Collection<SelectionBounds>): SelectionBounds {
    require(bounds.isNotEmpty())
    return SelectionBounds(
        Vec3d(bounds.minOf { it.min.x }, bounds.minOf { it.min.y }, bounds.minOf { it.min.z }),
        Vec3d(bounds.maxOf { it.max.x }, bounds.maxOf { it.max.y }, bounds.maxOf { it.max.z }),
    )
}

private fun placeSelectionOnBed(activeModel: Model, indices: List<Int>) {
    val group = enclosingSelectionBounds(indices.map { selectionObjectBounds(activeModel, it) })
    val bedZ = bed?.getVolumeMin()?.z ?: 0.0
    val deltaZ = bedZ - group.min.z
    if (!deltaZ.isFinite() || kotlin.math.abs(deltaZ) < 1e-9) return
    indices.forEach { index ->
        activeModel.translate(index, 0.0, 0.0, deltaZ)
        invalidateGlModel(index)
    }
}

/** Replaces the selected models by one multipart object, retaining each source volume's material. */
internal fun combineSelectedObjectsAsParts(expectedSelection: ModelSelectionSnapshot? = null): Int {
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val source = model ?: return -1
    val selectedIndices = selectedObjectIndices()
    if (selectedIndices.size < 2) return -1
    // Keep the active object as the destination object. Its object-level settings and
    // identity should lead the resulting multipart assembly, just as they do for Boolean edits.
    val primaryIndex = selectedObject.takeIf { it in selectedIndices } ?: selectedIndices.first()
    val indices = intArrayOf(primaryIndex) + selectedIndices.filter { it != primaryIndex }
    val combined = ModelEditOperation.runSafely(
        failureResult = MODEL_EDIT_OPERATION_FAILED,
        onFailure = { Log.e("GLRenderer", "Could not combine selected objects", it) },
    ) { source.combineObjectsAsParts(indices) }
    if (combined < 0) return combined
    resetGlModels()
    setSelectedObject(combined)
    return combined
}

/** Split a multipart object so the requested part becomes a normal independently editable object. */
internal fun splitObjectPartIfCurrent(
    objectIndex: Int,
    partIndex: Int,
    expectedSelection: ModelSelectionSnapshot,
): Int {
    if (!isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val activeModel = model ?: return -1
    val partCount = activeModel.getObjectPartCount(objectIndex)
    if (objectIndex !in 0 until activeModel.objectsCount || partIndex !in 0 until partCount) return -1
    val oldObjectCount = activeModel.objectsCount
    val splitCount = runCatching { activeModel.split(objectIndex) }.getOrElse { error ->
        Log.e("GLRenderer", "Could not separate multipart model part", error)
        0
    }
    if (splitCount <= 1 || partIndex >= splitCount) return 0
    // Native split appends the generated objects and then removes the original entry.
    val selectedPartIndex = oldObjectCount - 1 + partIndex
    resetGlModels()
    setSelectedObject(selectedPartIndex)
    return splitCount
}

/** Transforms one printable volume while preserving its parent object and sibling parts. GL-thread only. */
internal fun transformObjectPartIfCurrent(
    objectIndex: Int,
    partIndex: Int,
    dx: Double,
    dy: Double,
    dz: Double,
    scaleX: Double,
    scaleY: Double,
    scaleZ: Double,
    rotationXDegrees: Double = 0.0,
    rotationYDegrees: Double = 0.0,
    rotationZDegrees: Double = 0.0,
    expectedSelection: ModelSelectionSnapshot,
): Int {
    if (!isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val activeModel = model ?: return MODEL_EDIT_OPERATION_FAILED
    val result = ModelEditOperation.runSafely(
        failureResult = MODEL_EDIT_OPERATION_FAILED,
        onFailure = { Log.e("GLRenderer", "Could not transform grouped model part", it) },
    ) {
        if (activeModel.transformObjectPart(
                objectIndex, partIndex, dx, dy, dz,
                scaleX, scaleY, scaleZ,
                rotationXDegrees, rotationYDegrees, rotationZDegrees,
            )) 1
        else MODEL_EDIT_OPERATION_FAILED
    }
    if (result != 1) return result
    invalidateGlModel(objectIndex)
    activeModel.resetBoundingBox()
    setSelectedObject(objectIndex)
    prepareSelectionTransformPreview()
    glView.requestRender()
    return 1
}

/** Places the current selection on a target while keeping every model object independent. */
internal fun placeSelectedObjectsOnObject(
    targetIndex: Int,
    expectedSelection: ModelSelectionSnapshot? = null,
): Int {
    val activeModel = model ?: return -1
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val movingIndices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (movingIndices.isEmpty() || targetIndex !in 0 until activeModel.objectsCount || targetIndex in movingIndices)
        return -1

    fun bounds(index: Int): ObjectBounds3D {
        activeModel.getBoundingBoxExact(index, bbMin, bbMax)
        return ObjectBounds3D(bbMin.x, bbMin.y, bbMin.z, bbMax.x, bbMax.y, bbMax.z)
    }
    val movingBounds = ObjectPlacement.enclosing(movingIndices.map(::bounds)) ?: return -1
    val delta = ObjectPlacement.onTop(movingBounds, bounds(targetIndex)) ?: return -1

    return placeObjectsWithoutCombining(movingIndices, delta)
}

/** Start a GL-thread-only interaction that seats the selected group at a picked top-surface point. */
internal fun beginSurfacePlacement(targetIndex: Int, expectedSelection: ModelSelectionSnapshot? = null): Int {
    // A new request replaces any pending tap target, including when the new target is
    // invalid or too dense. Otherwise an old placement can remain active behind the error.
    cancelSurfacePlacement()
    val activeModel = model ?: return 0
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    if (targetIndex !in 0 until activeModel.objectsCount) return 0
    // Dense meshes use bounds-only picking to avoid building Orca's expensive native
    // face-neighbour index on a touch. Never start a surface-placement interaction unless
    // the target can provide a precise triangle hit.
    if (!LargeModelPick.canUsePreciseSurfaceTools(activeModel.getTriangleCount(targetIndex))) {
        return MODEL_EDIT_SURFACE_NEEDS_SIMPLIFICATION
    }
    val moving = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (moving.isEmpty() || targetIndex in moving || isInEmbossMode || isInMeasureMode || isPaintMode) return 0
    surfacePlacementSelection = expectedSelection ?: captureSelectionSnapshot() ?: return 0
    surfacePlacementTargetObject = targetIndex
    surfacePlacementBooleanOperation = null
    return 1
}

/** Starts a precise tap workflow that places selected tools on the selected Boolean target. */
internal fun beginSurfaceBoolean(
    targetIndex: Int,
    operation: BooleanOperation,
    expectedSelection: ModelSelectionSnapshot? = null,
): Int {
    cancelSurfacePlacement()
    val activeModel = model ?: return 0
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    if (targetIndex !in 0 until activeModel.objectsCount) return 0
    if (!LargeModelPick.canUsePreciseSurfaceTools(activeModel.getTriangleCount(targetIndex))) {
        return MODEL_EDIT_SURFACE_NEEDS_SIMPLIFICATION
    }
    val selected = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (selected.size < 2 || targetIndex !in selected || isInEmbossMode || isInMeasureMode || isPaintMode) return 0
    surfacePlacementSelection = expectedSelection ?: captureSelectionSnapshot() ?: return 0
    surfacePlacementTargetObject = targetIndex
    surfacePlacementBooleanOperation = operation
    return 1
}

internal fun cancelSurfacePlacement() {
    surfacePlacementTargetObject = -1
    surfacePlacementSelection = null
    surfacePlacementBooleanOperation = null
    surfaceDrillSpec = null
}

/** CADslicebuilder: starts a tap workflow that drills a hole into the single selected object. */
internal fun beginSurfaceDrill(
    targetIndex: Int,
    spec: DrillSpec,
    expectedSelection: ModelSelectionSnapshot? = null,
): Int {
    cancelSurfacePlacement()
    val activeModel = model ?: return 0
    if (!spec.isValid()) return 0
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    if (targetIndex !in 0 until activeModel.objectsCount) return 0
    if (!LargeModelPick.canUsePreciseSurfaceTools(activeModel.getTriangleCount(targetIndex))) {
        return MODEL_EDIT_SURFACE_NEEDS_SIMPLIFICATION
    }
    val selected = selectedObjectIndices()
    if (selected.size != 1 || selected[0] != targetIndex || isInEmbossMode || isInMeasureMode || isPaintMode) return 0
    surfacePlacementSelection = expectedSelection ?: captureSelectionSnapshot() ?: return 0
    surfacePlacementTargetObject = targetIndex
    surfacePlacementBooleanOperation = null
    surfaceDrillSpec = spec
    return 1
}

/**
 * CADslicebuilder: places a drill tool at a tapped surface point, perpendicular to that surface.
 * The tool stays a separate object so it can still be moved and rotated; [applyDrillTools] cuts it.
 * Returns the index of the tool object, [MODEL_DRILL_STALE_SELECTION] or [MODEL_DRILL_FAILED].
 */
internal fun drillTargetAtSurface(
    targetIndex: Int,
    position: Vec3d,
    normal: Vec3d,
    spec: DrillSpec,
    toolDirectory: java.io.File,
    expectedSelection: ModelSelectionSnapshot? = surfacePlacementSelection,
): Int {
    try {
        val activeModel = model ?: return MODEL_DRILL_FAILED
        if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_DRILL_STALE_SELECTION
        if (!spec.isValid() || targetIndex !in 0 until activeModel.objectsCount) return MODEL_DRILL_FAILED
        val normalLength = kotlin.math.sqrt(normal.x * normal.x + normal.y * normal.y + normal.z * normal.z)
        if (!normalLength.isFinite() || normalLength <= 1e-9) return MODEL_DRILL_FAILED
        val nx = normal.x / normalLength
        val ny = normal.y / normalLength
        val nz = normal.z / normalLength
        val min = Vec3d()
        val max = Vec3d()
        activeModel.getBoundingBoxExact(targetIndex, min, max)
        val sizeX = max.x - min.x
        val sizeY = max.y - min.y
        val sizeZ = max.z - min.z
        val diagonal = kotlin.math.sqrt(sizeX * sizeX + sizeY * sizeY + sizeZ * sizeZ)
        if (!diagonal.isFinite() || diagonal <= 0.0) return MODEL_DRILL_FAILED
        val toolHeight = DrillPlacement.toolHeight(spec, diagonal)
        val center = DrillPlacement.toolCenter(position.x, position.y, position.z, nx, ny, nz, toolHeight)
        val objectCountBefore = activeModel.objectsCount
        val directory = java.io.File(toolDirectory, "drill-tools/" + System.nanoTime())
        directory.mkdirs()
        val toolFile = java.io.File(directory, spec.toolName() + ".stl")
        var toolModel: Model? = null
        var result = MODEL_DRILL_FAILED
        try {
            if (spec.kind == ru.ytkab0bp.slicebeam.utils.DrillKind.THREAD) {
                PrimitiveStlWriter.writeAxisThread(
                    toolFile, spec.threadDiameterMm, spec.pitchMm, spec.clearanceMm, toolHeight, nx, ny, nz,
                )
            } else {
                PrimitiveStlWriter.writeAxisCylinder(toolFile, spec.diameterMm / 2.0, toolHeight, nx, ny, nz)
            }
            val loaded = Model(toolFile)
            toolModel = loaded
            if (loaded.objectsCount >= 1) {
                activeModel.addObject(loaded, 0)
                if (activeModel.objectsCount == objectCountBefore + 1) {
                    val toolIndex = objectCountBefore
                    // The importer may re-centre the mesh, so seat the tool by its bounding-box centre.
                    activeModel.getBoundingBoxExact(toolIndex, min, max)
                    activeModel.translate(
                        toolIndex,
                        center[0] - (min.x / 2.0 + max.x / 2.0),
                        center[1] - (min.y / 2.0 + max.y / 2.0),
                        center[2] - (min.z / 2.0 + max.z / 2.0),
                    )
                    result = toolIndex
                }
            }
        } catch (error: Throwable) {
            Log.e("GLRenderer", "Drill tool placement failed; model left unchanged", error)
            result = MODEL_DRILL_FAILED
        } finally {
            if (result < 0 && activeModel.objectsCount == objectCountBefore + 1) {
                runCatching { activeModel.deleteObject(objectCountBefore) }
            }
            runCatching { toolModel?.release() }
            runCatching { toolFile.delete(); directory.delete() }
        }
        if (result >= 0) {
            activeModel.resetBoundingBox()
            resetGlModels()
            setSelectedObject(result)
        }
        return result
    } finally {
        cancelSurfacePlacement()
    }
}

/** CADslicebuilder: removes all placed, not yet cut drill tools. GL thread only. */
internal fun discardDrillTools(): Int {
    val activeModel = model ?: return 0
    var removed = 0
    for (index in activeModel.objectsCount - 1 downTo 0) {
        if (DrillSpec.isToolName(activeModel.getObjectName(index))) {
            activeModel.deleteObject(index)
            removed++
        }
    }
    if (removed > 0) {
        clearSelectionForPlateSwitch()
        activeModel.resetBoundingBox()
        resetGlModels()
    }
    return removed
}

/** CADslicebuilder: number of placed drill tools that are not cut yet. GL thread only. */
internal fun pendingDrillToolCount(): Int {
    val activeModel = model ?: return 0
    return (0 until activeModel.objectsCount).count { DrillSpec.isToolName(activeModel.getObjectName(it)) }
}

/**
 * CADslicebuilder: cuts every placed drill tool out of every part it overlaps. Each part gets its
 * own copy of the tool, so separate parts (e.g. two halves) stay separate and each keeps its share
 * of the hole. Returns [tools used, first native failure (0 = none), tools left over]. GL thread only.
 */
internal fun applyDrillTools(): IntArray {
    val activeModel = model ?: return intArrayOf(0, 0, 0)
    val min = Vec3d()
    val max = Vec3d()
    fun bounds(index: Int): DoubleArray {
        activeModel.getBoundingBoxExact(index, min, max)
        return doubleArrayOf(min.x, min.y, min.z, max.x, max.y, max.z)
    }
    fun overlaps(a: DoubleArray, b: DoubleArray): Boolean =
        a[0] <= b[3] && b[0] <= a[3] && a[1] <= b[4] && b[1] <= a[4] && a[2] <= b[5] && b[2] <= a[5]
    fun key(index: Int): String {
        val box = bounds(index)
        return activeModel.getObjectName(index).orEmpty() + "|" +
            box.joinToString(",") { String.format(java.util.Locale.ROOT, "%.3f", it) }
    }
    fun isTool(index: Int) = DrillSpec.isToolName(activeModel.getObjectName(index))
    var failure = 0
    val processedTargets = HashSet<String>()
    val usedTools = HashSet<String>()
    var guard = 0
    while (guard++ < 500) {
        val count = activeModel.objectsCount
        val tools = (0 until count).filter(::isTool)
        if (tools.isEmpty()) break
        var target = -1
        var hits: List<Int> = emptyList()
        for (index in 0 until count) {
            if (isTool(index) || key(index) in processedTargets) continue
            val targetBounds = bounds(index)
            val overlapping = tools.filter { overlaps(targetBounds, bounds(it)) }
            if (overlapping.isNotEmpty()) {
                target = index
                hits = overlapping
                break
            }
        }
        if (target < 0) break
        val targetKey = key(target)
        val hitKeys = hits.map(::key)
        // Copy the tools; the native Boolean consumes its operands.
        val firstCopy = activeModel.objectsCount
        for (tool in hits) {
            val holder = Model()
            try {
                holder.addObject(activeModel, tool)
                activeModel.addObject(holder, 0)
            } finally {
                holder.release()
            }
        }
        val copies = (firstCopy until activeModel.objectsCount).toList()
        if (copies.size != hits.size) {
            for (index in copies.reversed()) runCatching { activeModel.deleteObject(index) }
            if (failure == 0) failure = MODEL_DRILL_FAILED
            processedTargets.add(targetKey)
            continue
        }
        val status = activeModel.booleanObjects((listOf(target) + copies).toIntArray(), BooleanOperation.DIFFERENCE)
        if (status >= 0) {
            usedTools.addAll(hitKeys)
            processedTargets.add(key(status))
        } else {
            if (failure == 0) failure = status
            processedTargets.add(targetKey)
            // A failed Boolean keeps its inputs; drop the copies again.
            for (index in activeModel.objectsCount - 1 downTo firstCopy) {
                runCatching { activeModel.deleteObject(index) }
            }
        }
    }
    var used = 0
    for (index in activeModel.objectsCount - 1 downTo 0) {
        if (isTool(index) && key(index) in usedTools) {
            activeModel.deleteObject(index)
            used++
        }
    }
    val remaining = pendingDrillToolCount()
    activeModel.resetBoundingBox()
    resetGlModels()
    return intArrayOf(used, failure, remaining)
}

/** Commits a surface-tap placement while keeping the moving group as one printable multipart object. */
internal fun placeSelectedObjectsOnSurface(
    targetIndex: Int,
    position: Vec3d,
    normal: Vec3d,
    expectedSelection: ModelSelectionSnapshot? = surfacePlacementSelection,
    booleanOperation: BooleanOperation? = surfacePlacementBooleanOperation,
): Int {
    return try {
        val activeModel = model ?: return -1
        if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) {
            return MODEL_EDIT_STALE_SELECTION
        }
        if (surfacePlacementBooleanOperation != booleanOperation) return MODEL_EDIT_STALE_SELECTION
        val movingIndices = selectedObjectIndices().filter {
            it in 0 until activeModel.objectsCount && (booleanOperation == null || it != targetIndex)
        }
        if (movingIndices.isEmpty() || targetIndex !in 0 until activeModel.objectsCount || targetIndex in movingIndices) {
            return -1
        }
        val min = Vec3d(); val max = Vec3d()
        fun bounds(index: Int): ObjectBounds3D {
            activeModel.getBoundingBoxExact(index, min, max)
            return ObjectBounds3D(min.x, min.y, min.z, max.x, max.y, max.z)
        }
        val movingBounds = ObjectPlacement.enclosing(movingIndices.map(::bounds)) ?: return -1
        val minimumSupportProjection = activeModel.getMinimumProjection(movingIndices.toIntArray(), normal) ?: return -1
        val delta = if (booleanOperation == null) {
            ObjectPlacement.onSurface(movingBounds, position, normal, minimumSupportProjection)
        } else {
            ObjectPlacement.forSurfaceBoolean(
                movingBounds, position, normal, minimumSupportProjection = minimumSupportProjection,
            )
        } ?: return -1
        if (booleanOperation == null) placeObjectsWithoutCombining(movingIndices, delta)
        else placeAndBooleanWithTarget(targetIndex, movingIndices, delta, booleanOperation)
    } finally {
        cancelSurfacePlacement()
    }
}

private fun placeAndBooleanWithTarget(
    targetIndex: Int,
    movingIndices: List<Int>,
    delta: ObjectPlacementDelta,
    operation: BooleanOperation,
): Int {
    val activeModel = model ?: return -1
    val result = ModelPlacementTransaction.applyAndCommit(
        items = movingIndices,
        snapshot = { index -> Vec3d().also { activeModel.getTranslation(index, it) } },
        apply = { index ->
            activeModel.translate(index, delta.x, delta.y, delta.z)
            invalidateGlModel(index)
        },
        restore = { index, before ->
            val after = Vec3d()
            activeModel.getTranslation(index, after)
            activeModel.translate(index, before.x - after.x, before.y - after.y, before.z - after.z)
            invalidateGlModel(index)
        },
        commit = { activeModel.booleanObjects((listOf(targetIndex) + movingIndices).toIntArray(), operation) },
        failureResult = MODEL_EDIT_OPERATION_FAILED,
        rollbackFailureResult = MODEL_EDIT_ROLLBACK_FAILED,
        onError = { error -> Log.e("GLRenderer", "Surface Boolean failed; tool placement rolled back", error) },
    )
    if (result < 0) return result
    resetGlModels()
    setSelectedObject(result)
    return result
}

private fun placeObjectsWithoutCombining(movingIndices: List<Int>, delta: ObjectPlacementDelta): Int {
    val activeModel = model ?: return -1

    val placed = ModelPlacementTransaction.applyAndCommit(
        items = movingIndices,
        snapshot = { index -> Vec3d().also { activeModel.getTranslation(index, it) } },
        apply = { index ->
            activeModel.translate(index, delta.x, delta.y, delta.z)
            invalidateGlModel(index)
        },
        restore = { index, before ->
            val after = Vec3d()
            activeModel.getTranslation(index, after)
            activeModel.translate(index, before.x - after.x, before.y - after.y, before.z - after.z)
            invalidateGlModel(index)
        },
        // Surface placement is only a geometric operation. Joining parts is a separate,
        // explicit user action so overlapping objects remain independently editable.
        commit = { 1 },
        failureResult = MODEL_EDIT_OPERATION_FAILED,
        rollbackFailureResult = MODEL_EDIT_ROLLBACK_FAILED,
        onError = { error -> Log.e("GLRenderer", "Could not place selected objects; placement rolled back", error) },
    )
    return placed
}

private var paintModeKind = PAINT_MODE_COLOR
private var cutConnectorTargetObjectIndex = -1
private class CutConnectorPreview {
internal lateinit var position:Vec3d
internal var radius:Float = 0.toFloat()
internal var height:Float = 0.toFloat()
internal var type:Int = 0
internal var rotX:Double = 0.toDouble()
internal var rotY:Double = 0.toDouble()
}
@Synchronized fun setCutConnectorPlacement(enabled:Boolean, targetObjectIndex:Int = -1) {
cutConnectorPlacement = enabled
cutConnectorTargetObjectIndex = if (enabled) targetObjectIndex else -1
}
@Synchronized fun setCutConnectorDefaults(radius:Float, height:Float, type:Int) {
cutConnectorRadius = Math.max(0.1f, radius)
cutConnectorHeight = Math.max(0.1f, height)
cutConnectorType = Math.max(0, Math.min(2, type))
}
@Synchronized fun clearCutConnectorsForObject(objIdx:Int) {
val list = cutConnectorPreviews.remove(objIdx)
if (list != null) cutConnectorsDirty = true
if (this.model != null && objIdx >= 0 && objIdx < this.model!!.objectsCount)
{
this.model!!.clearConnectors(objIdx)
}
}
@Synchronized fun discardCutConnectorPreviewsForObject(objIdx:Int) {
if (cutConnectorPreviews.remove(objIdx) != null) cutConnectorsDirty = true
}
@Synchronized fun commitCutConnectorsForObject(objIdx:Int) {
val pending = cutConnectorPreviews.remove(objIdx) ?: return
val activeModel = this.model
if (activeModel == null || objIdx < 0 || objIdx >= activeModel.objectsCount) {
cutConnectorsDirty = true
return
}
for (connector in pending) {
activeModel.addConnector(objIdx, connector.position, connector.radius, connector.height, connector.type, connector.rotX, connector.rotY)
}
cutConnectorsDirty = true
}
@Synchronized fun removeLastCutConnectorForObject(objIdx:Int) {
val list = cutConnectorPreviews.get(objIdx)
if (list == null || list.isEmpty()) return
val idx = list.size - 1
list.removeAt(idx)
cutConnectorsDirty = true
}
@Synchronized fun getCutConnectorCount(objIdx:Int):Int {
val list = cutConnectorPreviews.get(objIdx)
return if (list == null) 0 else list.size
}
@Synchronized fun clearAllCutConnectorPreviews() {
cutConnectorPreviews.clear()
cutConnectorsDirty = true
}
@Synchronized fun setCutPlane(z:Float, rotX:Float, rotY:Float, min:Vec3d, max:Vec3d) {
cutPlaneZ = z
cutPlaneRotX = rotX
cutPlaneRotY = rotY
cutPlaneMin.set(min.x, min.y, min.z)
cutPlaneMax.set(max.x, max.y, max.z)
cutPlaneDirty = true
}
@Synchronized fun showCutPlane(show:Boolean) {
cutPlaneVisible = show
if (!show) cutConnectorPlacement = false
}
private class PaintOverlay {
var filamentIndex = 0
internal lateinit var model:GLModel
internal var color:Int = 0
}
@Volatile var bedConfigurationFailed: Boolean = false
    private set
fun setCurrentPlateIndex(currentPlateIndex:Int) {
this.currentPlateIndex = Math.max(0, currentPlateIndex)
primeTowerPreviewX = Double.NaN
primeTowerPreviewY = Double.NaN
primeTowerGrabOffsetX = Double.NaN
primeTowerGrabOffsetY = Double.NaN
}
private fun configValue(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject, key:String, fallback:String):String {
val v = if (cfg != null) cfg.get(key) else null
return if (v != null) v else fallback
}
private fun boolConfig(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject, key:String, fallback:Boolean):Boolean {
var v = configValue(cfg, key, if (fallback) "1" else "0")
if (v == null) return fallback
v = v.trim().lowercase(java.util.Locale.US)
return "1".equals(v) || "true".equals(v) || "yes".equals(v) || "on".equals(v)
}
private fun isPrimeTowerEnabled(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject):Boolean {
if (cfg == null) return false
if (!isModelMultiColor) return false
if (cfg.has("enable_prime_tower")) return boolConfig(cfg, "enable_prime_tower", false)
return boolConfig(cfg, "wipe_tower", false)
}
private fun towerX(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject):Double {
if (!java.lang.Double.isNaN(primeTowerPreviewX)) return primeTowerPreviewX
return parseDouble(vectorValue(configValue(cfg, "wipe_tower_x", "15"), currentPlateIndex, 15.0), 15.0)
}
private fun towerY(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject):Double {
if (!java.lang.Double.isNaN(primeTowerPreviewY)) return primeTowerPreviewY
return parseDouble(vectorValue(configValue(cfg, "wipe_tower_y", "15"), currentPlateIndex, 15.0), 15.0)
}
private fun towerWidth(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject):Double {
var width = parseDouble(configValue(cfg, "prime_tower_width", "NaN"), Double.NaN)
if (java.lang.Double.isNaN(width)) width = parseDouble(configValue(cfg, "wipe_tower_width", "NaN"), 35.0)
return Math.max(8.0, Math.min(120.0, width))
}
private fun towerDepth(cfg:ru.ytkab0bp.slicebeam.config.ConfigObject, width:Double):Double {
val matrix = configValue(cfg, "flush_volumes_matrix", "")
var max = 0.0
if (matrix != null)
{
for (part in matrix.split("[,;]")) max = Math.max(max, parseDouble(part, 0.0))
}
if (max <= 0) max = 280.0
// Approximate the printed footprint length from purge volume so the visual marker responds
 // when the desktop-style flush-volume matrix is edited.
 return Math.max(width, Math.min(180.0, max / Math.max(1.0, width) * 6.0))
}
private fun raycastBed(screenX:Float, screenY:Float):Vec3d? {
if (bed == null || !bed!!.isValid()) return null
bed!!.raycaster.raycast(this, primeTowerBedHits, screenX, screenY)
if (primeTowerBedHits.isEmpty()) return null
return primeTowerBedHits.get(0).position
}
fun tryStartPrimeTowerDrag(screenX:Float, screenY:Float):Boolean {
if (isViewerEnabled || bed == null || !bed!!.isValid()) return false
val cfg = SliceBeam.buildCurrentConfigObjectOrNull() ?: return false
if (!isPrimeTowerEnabled(cfg)) return false
val p = raycastBed(screenX, screenY)
if (p == null) return false
val w = towerWidth(cfg)
val d = towerDepth(cfg, w)
val x = towerX(cfg)
val y = towerY(cfg)
if (!PrimeTowerDragLogic.containsTouchTarget(p.x, p.y, x, y, w, d)) return false
primeTowerPreviewX = x
primeTowerPreviewY = y
primeTowerGrabOffsetX = p.x - x
primeTowerGrabOffsetY = p.y - y
return true
}
fun dragPrimeTower(screenX:Float, screenY:Float):Boolean {
if (java.lang.Double.isNaN(primeTowerPreviewX) || java.lang.Double.isNaN(primeTowerPreviewY)) return false
val p = raycastBed(screenX, screenY)
if (p == null) return false
val cfg = SliceBeam.buildCurrentConfigObjectOrNull() ?: return false
val w = towerWidth(cfg)
val d = towerDepth(cfg, w)
val min = bed!!.getVolumeMin()
val max = bed!!.getVolumeMax()
val position = PrimeTowerDragLogic.position(
    pointerX = p.x,
    pointerY = p.y,
    grabOffsetX = primeTowerGrabOffsetX,
    grabOffsetY = primeTowerGrabOffsetY,
    bedMinX = min!!.x,
    bedMinY = min.y,
    bedMaxX = max!!.x,
    bedMaxY = max.y,
    towerWidth = w,
    towerDepth = d,
)
primeTowerPreviewX = position.x
primeTowerPreviewY = position.y
return true
}
fun finishPrimeTowerDrag(commit:Boolean):Boolean {
if (java.lang.Double.isNaN(primeTowerPreviewX) || java.lang.Double.isNaN(primeTowerPreviewY)) return false
if (commit)
{
val cfg = SliceBeam.buildCurrentConfigObjectOrNull() ?: run {
    primeTowerPreviewX = Double.NaN
    primeTowerPreviewY = Double.NaN
    primeTowerGrabOffsetX = Double.NaN
    primeTowerGrabOffsetY = Double.NaN
    return false
}
val xs = vectorWithValue(configValue(cfg, "wipe_tower_x", "15"), currentPlateIndex, primeTowerPreviewX)
val ys = vectorWithValue(configValue(cfg, "wipe_tower_y", "15"), currentPlateIndex, primeTowerPreviewY)
val pending = HashMap<String, String>()
pending.put("wipe_tower_x", xs)
pending.put("wipe_tower_y", ys)
ProfileSettingsRepository.setPendingValues(ConfigObject.PROFILE_LIST_PRINT, pending)
}
primeTowerPreviewX = Double.NaN
primeTowerPreviewY = Double.NaN
primeTowerGrabOffsetX = Double.NaN
primeTowerGrabOffsetY = Double.NaN
return true
}
private val afterFrameActions = ArrayList<Runnable>()
/** Register on the GL thread; delivered on the UI thread after the frame is drawn. */
fun afterNextFrame(action: Runnable) { afterFrameActions.add(action) }
private fun availableMemoryBytes(): Long {
    val manager = SliceBeam.INSTANCE?.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        ?: return 0
    return android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo).availMem
}
private fun initViewer() {
if (gcodeResult == null) return
viewer = GCodeViewer()
viewer!!.initGL()
viewer!!.setThemeColors()
val performance = Prefs.isPerformanceModeEnabled()
viewer!!.applyPerformanceMode(performance || Prefs.isLowRamDevice())
viewer!!.load(gcodeResult!!)
val preview = ru.ytkab0bp.slicebeam.slic3r.GCodePreviewPolicy.initial(
    viewer!!.getLayersCount(), performance || Prefs.isLowRamDevice(), gcodeResult!!.previewSelection,
    DevicePerformancePolicy.initialLayerBlockSize(Prefs.isLowRamDevice()),
)
gcodeResult!!.previewSelection = preview
gcodeResult!!.previewLayerCount = viewer!!.getLayersCount().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
if (viewer!!.getLayersCount() > 0) viewer!!.setLayersViewRange(preview.from.toLong() - 1, preview.to.toLong() - 1)
glView?.postInvalidate()
if (!viewer!!.isOptionVisible(GCodeViewer.OPTION_TYPE_SEAMS))
{
viewer!!.toggleOptionVisibility(GCodeViewer.OPTION_TYPE_SEAMS)
}
val sliceToolColors = gcodeResult?.previewToolColors
if (ru.ytkab0bp.slicebeam.utils.SliceFilamentColorResolver.shouldUseToolPreview(isModelMultiColor, sliceToolColors))
{
val rgb = ru.ytkab0bp.slicebeam.utils.SliceFilamentColorResolver.previewColors(
    sliceToolColors,
    ru.ytkab0bp.slicebeam.utils.Prefs.getFilamentPalette(),
)
viewer!!.setToolColors(rgb)
viewer!!.viewType = GCodeViewer.VIEW_TYPE_TOOL
if (viewer!!.hasSupports())
{
val gcodeBytes = ru.ytkab0bp.slicebeam.fragment.BedFragment.tempGCodePath.length()
if (!Prefs.isLowRamDevice() && ru.ytkab0bp.slicebeam.slic3r.SupportPreviewPolicy.fits(gcodeBytes, availableMemoryBytes()))
    viewer!!.showSupportsApart(gcodeResult!!, ru.ytkab0bp.slicebeam.slic3r.SupportPreviewColors.pick(rgb))
// Without room for the separate drawing the view by line type still tells supports from the model.
else viewer!!.viewType = GCodeViewer.VIEW_TYPE_FEATURE
}
}
else
{
viewer!!.viewType = GCodeViewer.VIEW_TYPE_FEATURE
}
}
fun setGCodeViewer(result:GCodeProcessorResult?) {
this.isViewerEnabled = result != null
if (result !== this.gcodeResult)
{
if (result != null) {
    // Retain the editable model, but release its rebuildable GPU meshes before
    // allocating the G-code viewer. Inactive-plate metadata stays available.
    clearAllCommittedOverlays()
    for (mesh in glModels) mesh.release()
    glModels.clear()
    for (meshes in inactivePlateGlModels) {
        for (mesh in meshes) mesh.release()
        meshes.clear()
    }
}
if (viewer != null)
{
viewer!!.release()
viewer = null
}
}
this.gcodeResult = result
}
@Synchronized fun clearMeasurePoints() {
measurePointA = null
measurePointB = null
}

/** CADslicebuilder: a measurement that stays visible on the plate. Coordinates in mm. */
class PinnedDimension(val ax: Double, val ay: Double, val az: Double, val bx: Double, val by: Double, val bz: Double) {
    fun length(): Double {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        return kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    }
}

// ---- CADslicebuilder: bed ruler (frame, 10/50 mm grid, edge scale, purge zone) and out-of-bed tint ----

/** Printable rectangle and the brim/skirt margin of the current profile, cached per config change. */
private class BedRulerInfo(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double, val margin: Double)

private var bedRulerUid = Long.MIN_VALUE
private var bedRulerInfo: BedRulerInfo? = null
private var bedRulerBuffer: java.nio.FloatBuffer? = null
private var bedRulerSegments = IntArray(0) // vertex counts: grid10, grid50, ticks, frame, purge
@Volatile var bedRulerLabels: List<DimensionLabel> = emptyList()
private var outOfBedFlags = BooleanArray(0)
private val outOfBedMin = Vec3d()
private val outOfBedMax = Vec3d()

private fun refreshBedRulerInfo() {
    val uid = SliceBeam.CONFIG_UID.toLong()
    if (uid == bedRulerUid) return
    bedRulerUid = uid
    bedRulerInfo = null
    bedRulerBuffer = null
    try {
        val cfg = SliceBeam.buildCurrentConfigObjectOrNull() ?: run { bedRulerUid = Long.MIN_VALUE; return }
        val shape = cfg.get("bed_shape") ?: cfg.get("printable_area")
        val points = shape?.split(',')?.mapNotNull { token ->
            val parts = token.trim().split('x', 'X')
            if (parts.size != 2) null else {
                val x = parts[0].trim().toDoubleOrNull(); val y = parts[1].trim().toDoubleOrNull()
                if (x == null || y == null) null else x to y
            }
        } ?: emptyList()
        if (points.size < 3) return
        val brimOn = cfg.get("brim_type") != "no_brim"
        val brim = if (brimOn) (cfg.get("brim_width")?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
        val skirtLoops = cfg.get("skirt_loops")?.toIntOrNull() ?: 0
        val skirt = if (skirtLoops > 0) (cfg.get("skirt_distance")?.toDoubleOrNull() ?: 0.0) + skirtLoops * 0.45 else 0.0
        val info = BedRulerInfo(points.minOf { it.first }, points.minOf { it.second },
            points.maxOf { it.first }, points.maxOf { it.second }, maxOf(brim, skirt))
        if (info.maxX - info.minX < 1 || info.maxY - info.minY < 1) return
        bedRulerInfo = info
        buildBedRulerBuffer(info)
    } catch (e: Exception) {
        Log.e("GLRenderer", "Bed ruler config failed", e)
    }
}

private fun buildBedRulerBuffer(b: BedRulerInfo) {
    val z = 0.03f
    val grid10 = ArrayList<Float>(); val grid50 = ArrayList<Float>(); val ticks = ArrayList<Float>()
    val frame = ArrayList<Float>(); val purge = ArrayList<Float>()
    fun line(list: ArrayList<Float>, x1: Double, y1: Double, x2: Double, y2: Double) {
        list.add(x1.toFloat()); list.add(y1.toFloat()); list.add(z)
        list.add(x2.toFloat()); list.add(y2.toFloat()); list.add(z)
    }
    var v = Math.ceil(b.minX / 10.0) * 10.0
    while (v <= b.maxX + 1e-6) {
        val major = Math.round(v) % 50L == 0L
        line(if (major) grid50 else grid10, v, b.minY, v, b.maxY)
        line(ticks, v, b.minY, v, b.minY - if (major) 6.0 else 3.0)
        v += 10.0
    }
    v = Math.ceil(b.minY / 10.0) * 10.0
    while (v <= b.maxY + 1e-6) {
        val major = Math.round(v) % 50L == 0L
        line(if (major) grid50 else grid10, b.minX, v, b.maxX, v)
        line(ticks, b.minX, v, b.minX - if (major) 6.0 else 3.0, v)
        v += 10.0
    }
    line(frame, b.minX, b.minY, b.maxX, b.minY); line(frame, b.maxX, b.minY, b.maxX, b.maxY)
    line(frame, b.maxX, b.maxY, b.minX, b.maxY); line(frame, b.minX, b.maxY, b.minX, b.minY)
    // Purge line zone along the front edge (start G-code primes there).
    var p = 0.0
    while (p <= 4.0) { line(purge, b.minX, b.minY + p, b.maxX, b.minY + p); p += 1.0 }
    val all = grid10 + grid50 + ticks + frame + purge
    bedRulerSegments = intArrayOf(grid10.size / 3, grid50.size / 3, ticks.size / 3, frame.size / 3, purge.size / 3)
    val buffer = java.nio.ByteBuffer.allocateDirect(all.size * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
    buffer.put(all.toFloatArray()).position(0)
    bedRulerBuffer = buffer
}

/** True when object [i] plus the profile's brim/skirt margin leaves the printable area (edit mode only). */
private fun isObjectOutOfBed(i: Int): Boolean = i < outOfBedFlags.size && outOfBedFlags[i]

private fun updateOutOfBedFlags() {
    val b = bedRulerInfo
    val m = model
    if (b == null || m == null || isViewerEnabled) { outOfBedFlags = BooleanArray(0); return }
    val count = m.objectsCount
    val flags = BooleanArray(count)
    val tol = 0.5
    for (i in 0 until count) {
        try {
            m.getBoundingBoxApprox(i, outOfBedMin, outOfBedMax)
            flags[i] = outOfBedMin.x - b.margin < b.minX - tol || outOfBedMax.x + b.margin > b.maxX + tol ||
                outOfBedMin.y - b.margin < b.minY - tol || outOfBedMax.y + b.margin > b.maxY + tol
        } catch (_: Exception) { flags[i] = false }
    }
    outOfBedFlags = flags
}

private fun drawBedRuler(viewMatrix: DoubleArray) {
    refreshBedRulerInfo()
    updateOutOfBedFlags()
    val b = bedRulerInfo
    val buffer = bedRulerBuffer
    if (b == null || buffer == null || shadersManager == null) {
        if (bedRulerLabels.isNotEmpty()) { bedRulerLabels = emptyList(); glView.postInvalidate() }
        return
    }
    val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
    flat.startUsing()
    flat.setUniformMatrix4fv("view_model_matrix", viewMatrix)
    flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
    glEnable(GL_BLEND)
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    val posLoc = flat.getAttribLocation("position")
    glEnableVertexAttribArray(posLoc)
    glVertexAttribPointer(posLoc, 3, GL_FLOAT, false, 0, buffer)
    val colors = arrayOf(
        floatArrayOf(1f, 1f, 1f, 0.10f),      // 10 mm grid
        floatArrayOf(1f, 1f, 1f, 0.32f),      // 50 mm grid
        floatArrayOf(1f, 1f, 1f, 0.75f),      // edge scale ticks
        floatArrayOf(0.95f, 0.2f, 0.2f, 1f),  // printable frame
        floatArrayOf(1f, 0.6f, 0.1f, 0.35f),  // purge zone
    )
    val widths = floatArrayOf(1f, 1.5f, 1.5f, 2.5f, 1f)
    var first = 0
    for (s in bedRulerSegments.indices) {
        val n = bedRulerSegments[s]
        if (n > 0) {
            val c = colors[s]
            flat.setUniform4f("uniform_color", c[0], c[1], c[2], c[3])
            glLineWidth(ViewUtils.dp(widths[s]).toFloat())
            glDrawArrays(GL_LINES, first, n)
        }
        first += n
    }
    glDisableVertexAttribArray(posLoc)
    glDisable(GL_BLEND)
    flat.stopUsing()

    // Edge labels every 50 mm plus the exact end size, projected for the GLView overlay.
    val viewProjection = DoubleArray(16)
    DoubleMatrix.multiplyMM(viewProjection, 0, projectionMatrix, 0, viewMatrix, 0)
    val point = DoubleArray(4)
    val clip = DoubleArray(4)
    val labels = ArrayList<DimensionLabel>()
    fun label(x: Double, y: Double, text: String) {
        point[0] = x; point[1] = y; point[2] = 0.0; point[3] = 1.0
        DoubleMatrix.multiplyMV(clip, 0, viewProjection, 0, point, 0)
        if (clip[3] <= 1e-9) return
        val sx = ((clip[0] / clip[3]) * 0.5 + 0.5) * viewportWidth
        val sy = (1.0 - ((clip[1] / clip[3]) * 0.5 + 0.5)) * viewportHeight
        labels.add(DimensionLabel(sx.toFloat(), sy.toFloat(), text))
    }
    fun fmt(v: Double) = if (Math.abs(v - Math.round(v)) < 0.05) Math.round(v).toString()
        else String.format(java.util.Locale.GERMANY, "%.1f", v)
    var v = Math.ceil(b.minX / 50.0) * 50.0
    while (v < b.maxX - 15) { label(v, b.minY - 11, fmt(v)); v += 50.0 }
    label(b.maxX, b.minY - 11, "X " + fmt(b.maxX))
    v = Math.ceil(b.minY / 50.0) * 50.0
    while (v < b.maxY - 15) { label(b.minX - 13, v, fmt(v)); v += 50.0 }
    label(b.minX - 13, b.maxY, "Y " + fmt(b.maxY))
    label((b.minX + b.maxX) / 2, b.maxY + 9, fmt(b.maxX - b.minX) + " × " + fmt(b.maxY - b.minY) + " mm")
    val previous = bedRulerLabels
    val changed = previous.size != labels.size || previous.indices.any {
        kotlin.math.abs(previous[it].x - labels[it].x) > 0.5f || kotlin.math.abs(previous[it].y - labels[it].y) > 0.5f ||
            previous[it].text != labels[it].text
    }
    if (changed) { bedRulerLabels = labels; glView.postInvalidate() }
}

/** On-screen label of a pinned dimension, produced on the GL thread for the overlay. */
class DimensionLabel(val x: Float, val y: Float, val text: String)

@Volatile var pinnedDimensions: List<PinnedDimension> = emptyList()
@Volatile var dimensionLabels: List<DimensionLabel> = emptyList()
private var pinnedDimensionPointModel: GLModel? = null

/** Pins the current two measure points as a permanent dimension. Returns false without two points. */
@Synchronized fun pinCurrentMeasurement(): Boolean {
    val a = measurePointA ?: return false
    val b = measurePointB ?: return false
    pinnedDimensions = pinnedDimensions + PinnedDimension(a.x, a.y, a.z, b.x, b.y, b.z)
    return true
}

private fun drawPinnedDimensions() {
    val dimensions = pinnedDimensions
    if (dimensions.isEmpty()) {
        if (dimensionLabels.isNotEmpty()) {
            dimensionLabels = emptyList()
            glView.postInvalidate()
        }
        return
    }
    val vertices = FloatArray(dimensions.size * 6)
    for ((i, d) in dimensions.withIndex()) {
        val o = i * 6
        vertices[o] = d.ax.toFloat(); vertices[o + 1] = d.ay.toFloat(); vertices[o + 2] = d.az.toFloat()
        vertices[o + 3] = d.bx.toFloat(); vertices[o + 4] = d.by.toFloat(); vertices[o + 5] = d.bz.toFloat()
    }
    val buffer = java.nio.ByteBuffer.allocateDirect(vertices.size * 4)
        .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
    buffer.put(vertices).position(0)
    val viewMatrix = camera.getViewModelMatrix()
    val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
    val depth = glIsEnabled(GL_DEPTH_TEST)
    glDisable(GL_DEPTH_TEST)
    flat.startUsing()
    flat.setUniformMatrix4fv("view_model_matrix", viewMatrix)
    flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
    flat.setUniform4f("uniform_color", 1.0f, 0.78f, 0.1f, 1.0f)
    glLineWidth((ViewUtils.dp(3.0f)).toFloat())
    val posLoc = flat.getAttribLocation("position")
    glEnableVertexAttribArray(posLoc)
    glVertexAttribPointer(posLoc, 3, GL_FLOAT, false, 0, buffer)
    glDrawArrays(GL_LINES, 0, dimensions.size * 2)
    glDisableVertexAttribArray(posLoc)
    flat.stopUsing()
    if (depth) glEnable(GL_DEPTH_TEST)

    if (pinnedDimensionPointModel == null) {
        pinnedDimensionPointModel = GLModel()
        pinnedDimensionPointModel!!.initBox(1.6f, 1.6f, 1.6f)
    }
    val shader = shadersManager!!.get(GLShadersManager.SHADER_GOURAUD_LIGHT)
    shader.startUsing()
    shader.setUniform("emission_factor", 0.6f)
    shader.setUniformMatrix4fv("projection_matrix", projectionMatrix)
    shader.setUniform("volume_mirrored", false)
    for (d in dimensions) {
        for (end in 0..1) {
            DoubleMatrix.setIdentityM(modelMatrix, 0)
            if (end == 0) DoubleMatrix.translateM(modelMatrix, 0, d.ax - 0.8, d.ay - 0.8, d.az - 0.8)
            else DoubleMatrix.translateM(modelMatrix, 0, d.bx - 0.8, d.by - 0.8, d.bz - 0.8)
            DoubleMatrix.multiplyMM(outModelMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            shader.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
            Slic3rUtils.calcViewNormalMatrix(viewMatrix, modelMatrix, normalMatrix)
            shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
            pinnedDimensionPointModel!!.setColor(Color.rgb(255, 199, 26))
            pinnedDimensionPointModel!!.render()
        }
    }
    shader.stopUsing()

    // Project the midpoints for the text overlay drawn by GLView.
    val viewProjection = DoubleArray(16)
    DoubleMatrix.multiplyMM(viewProjection, 0, projectionMatrix, 0, viewMatrix, 0)
    val point = DoubleArray(4)
    val clip = DoubleArray(4)
    val labels = ArrayList<DimensionLabel>(dimensions.size)
    for ((i, d) in dimensions.withIndex()) {
        point[0] = (d.ax + d.bx) / 2.0; point[1] = (d.ay + d.by) / 2.0; point[2] = (d.az + d.bz) / 2.0; point[3] = 1.0
        DoubleMatrix.multiplyMV(clip, 0, viewProjection, 0, point, 0)
        if (clip[3] <= 1e-9) continue
        val sx = ((clip[0] / clip[3]) * 0.5 + 0.5) * viewportWidth
        val sy = (1.0 - ((clip[1] / clip[3]) * 0.5 + 0.5)) * viewportHeight
        labels.add(DimensionLabel(sx.toFloat(), sy.toFloat(),
            "${i + 1}: " + String.format(java.util.Locale.GERMANY, "%.2f mm", d.length())))
    }
    val previous = dimensionLabels
    val changed = previous.size != labels.size || previous.indices.any {
        previous[it].text != labels[it].text ||
            kotlin.math.abs(previous[it].x - labels[it].x) > 0.5f || kotlin.math.abs(previous[it].y - labels[it].y) > 0.5f
    }
    if (changed) {
        dimensionLabels = labels
        glView.postInvalidate()
    }
}
init{
this.glView = glView
}
override fun onSurfaceCreated(gl:GL10, config:EGLConfig) {
surfaceNeedsResourceRebuild = true
}
override fun onSurfaceChanged(gl:GL10, width:Int, height:Int) {
if (width <= 0 || height <= 0) return
// Opening the docked paint panel reduces the GL surface while preserving the camera
// zoom. At a zoom above the bed-fit level that can crop the plate even though the new
// orthographic projection is otherwise fitted correctly. Refit on a shrinking paint
// viewport; the user can still zoom in again after the dock has settled.
val paintViewportShrank = isPaintMode && viewportWidth > 0 && viewportHeight > 0 &&
    (width < viewportWidth || height < viewportHeight)
viewportWidth = width
viewportHeight = height
if (bed != null && surfaceNeedsResourceRebuild) onDestroy()
if (bed == null) onCreate()
surfaceNeedsResourceRebuild = false
glViewport(0, 0, width, height)
if (paintViewportShrank && camera.zoom > 1f) camera.zoom = 1f
updateProjection()
}
fun updateProjection() {
if (bed == null || !bed!!.isValid()) return
// Any external camera position change comes through here â€” invalidate cached view matrix.
 camera.invalidate()
val aspectRatio = viewportWidth.toFloat() / viewportHeight
val invZoom = 1f / camera.zoom
if (Prefs.isOrthoProjectionEnabled())
{
val min = bed!!.getVolumeMin()!!
val max = bed!!.getVolumeMax()!!
// Fit the actual projected bed corners. The GL viewport gets shorter when a paint
// dock opens; deriving scale only from the plate's XY diagonal kept the previous zoom
// and clipped the plate on those narrow viewports.
val viewMatrix = camera.getViewModelMatrix()
var projectedHalfWidth = 0.0
var projectedHalfHeight = 0.0
for (x in doubleArrayOf(min.x, max.x)) {
    for (y in doubleArrayOf(min.y, max.y)) {
        val corner = doubleArrayOf(x, y, min.z, 1.0)
        val inView = DoubleArray(4)
        DoubleMatrix.multiplyMV(inView, 0, viewMatrix, 0, corner, 0)
        projectedHalfWidth = maxOf(projectedHalfWidth, kotlin.math.abs(inView[0]))
        projectedHalfHeight = maxOf(projectedHalfHeight, kotlin.math.abs(inView[1]))
    }
}
val (halfWidth, halfHeight) = BuildPlateProjectionFit.halfExtents(
    projectedHalfWidth, projectedHalfHeight, aspectRatio.toDouble(), camera.zoom.toDouble(),
)
DoubleMatrix.orthoM(projectionMatrix, 0, -halfWidth, halfWidth, -halfHeight, halfHeight,
    NEAR_PLANE.toDouble(), FAR_PLANE.toDouble())
}
else
{
val aspectCorrection = if (viewportWidth > viewportHeight) 1.0 / aspectRatio.toDouble() else 1.0
DoubleMatrix.perspectiveM(projectionMatrix, 0, FOV.toDouble() * invZoom.toDouble() * aspectCorrection, aspectRatio.toDouble(), NEAR_PLANE.toDouble(), FAR_PLANE.toDouble())
}
}
@JvmOverloads fun setSelectedObject(selectedObject:Int, showActionBar:Boolean = true):Boolean {
if (this.model == null && selectedObject != -1) return false
if (this.model != null && (selectedObject < -1 || selectedObject >= this.model!!.objectsCount)) return false
val sameSingle = (this.selectedObject == selectedObject
&& selectedObjects.size == (if (selectedObject == -1) 0 else 1)
&& (selectedObject == -1 || selectedObjects.contains(selectedObject)))
if (sameSingle) return false
this.selectedObject = selectedObject
selectedObjects.clear()
if (selectedObject != -1) selectedObjects.add(selectedObject)
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent(showActionBar))
return true
}
fun isSelected(i:Int):Boolean {
return selectedObjects.contains(i)
}
/** Replace the active selection with a validated group from the object list. */
 fun setSelectedObjects(indices: IntArray): Boolean {
    val activeModel = model ?: return false
    val normalized = indices.toSortedSet()
    if (normalized.size != indices.size || normalized.any { it !in 0 until activeModel.objectsCount }) return false
    val primary = selectedObject.takeIf { it in normalized } ?: normalized.firstOrNull() ?: -1
    if (selectedObject == primary && selectedObjects == normalized) return false
    selectedObject = primary
    selectedObjects.clear()
    selectedObjects.addAll(normalized)
    selZ = 0.0
    selY = selZ
    selX = selY
    selRotZ = 0.0
    selRotY = selRotZ
    selRotX = selRotY
    selScaleZ = 1.0
    selScaleY = selScaleZ
    selScaleX = selScaleY
    SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
    return true
 }
/** Clear object-specific controls before replacing the active build-plate model. */
fun clearSelectionForPlateSwitch() {
val selection = ObjectTapSelectionPolicy.clearForPlateSwitch(selectedObject, selectedObjects)
selectedObject = selection.primaryIndex
selectedObjects.clear()
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent(showActionBar = false))
}
/**
 * Make {@code i} the primary (gizmo) object when a drag begins. If {@code i} is already part of a
 * multi-selection, the whole selection is preserved so the drag moves the entire group; otherwise
 * this collapses to a single selection like a normal tap.
 */
 fun focusForDrag(i:Int):Boolean {
if (this.model == null || i < 0 || i >= this.model!!.objectsCount) return false
if (selectedObjects.size > 1 && selectedObjects.contains(i))
{
val changed = selectedObject != i
selectedObject = i
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
if (changed) SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent(showActionBar = false))
return true
}
return setSelectedObject(i, showActionBar = false)
}
/** Select every object on the bed. The first object becomes the primary (gizmo) selection. */
 fun selectAllObjects():Boolean {
if (this.model == null || this.model!!.objectsCount == 0) return false
selectedObjects.clear()
for (i in 0 until this.model!!.objectsCount) selectedObjects.add(i)
selectedObject = 0
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
return true
}
fun invalidateGlModel(i:Int) {
if (this.model == null) return
if (i < glModels.size)
{
val glModel = glModels.get(i)
glModel.reset()
initObjectPreview(glModel, i)
}
invalidateCommittedOverlays(i)
}
private fun initObjectPreview(glModel: GLModel, index: Int) {
    val source = model ?: return
    val budget = DevicePerformancePolicy.activePreviewTriangleBudget(
        Prefs.isPerformanceModeEnabled(), Prefs.isLowRamDevice()
    )
    // Painted facets require the exact surface for color placement and touch tools.
    if (budget != null && source.getTriangleCount(index) > budget && !source.hasPaint(index) &&
        !(isPaintMode && paintObject == index)) {
        glModel.initPreviewFrom(source, index, budget)
    } else {
        glModel.initFrom(source, index)
    }
}
fun invalidateSelectionObject() {
if (selectionModel != null)
{
selectionModel!!.reset()
}
}
fun resetGlModels() {
if (this.model == null) return
clearAllCommittedOverlays()
while (glModels.size > this.model!!.objectsCount) glModels.removeAt(glModels.lastIndex).release()
for (i in 0 until this.model!!.objectsCount)
{
if (i >= glModels.size) continue
val glModel = glModels.get(i)
glModel.reset()
initObjectPreview(glModel, i)
}
}
/** Release mesh buffers that can be rebuilt from the retained native model. */
 fun releaseMeshResources() {
for (glModel in glModels) glModel.release()
glModels.clear()
for (plateModels in inactivePlateGlModels)
{
for (glModel in plateModels) glModel.release()
plateModels.clear()
}
// Keep plate references and offsets: returning from a picker must rebuild the
// cheap GPU meshes without losing the other plates from the viewport.
}
/**
 * Replace the set of inactive plates shown around the active one. Must be called on the
 * GL thread. Pass empty lists (or null) to clear. GLModels are built lazily during draw.
 */
 fun setInactivePlates(models:List<Model>, offsets:List<DoubleArray>) {
for (list in inactivePlateGlModels)
{
for (gm in list) gm.release()
}
inactivePlateGlModels.clear()
inactivePlateModels.clear()
inactivePlateOffsets.clear()
inactivePlateSimplePreview = null
if (models == null || offsets == null) return
var p = 0
while (p < models.size && p < offsets.size)
{
if (models.get(p) == null) {
p++
continue
}
inactivePlateModels.add(models.get(p))
inactivePlateOffsets.add(offsets.get(p))
inactivePlateGlModels.add(ArrayList())
p++
}
}
fun invalidateFlattenMode():Boolean {
if (isInFlattenMode)
{
setInFlattenMode(true)
return true
}
return false
}
fun resetFlattenMode():Boolean {
if (isInFlattenMode)
{
setInFlattenMode(false)
return true
}
return false
}
fun setInFlattenMode(inFlattenMode:Boolean) {
isInFlattenMode = inFlattenMode
var i = 0
val c = flattenPlanes.size
while (i < c)
{
flattenPlanes.get(i).release()
i++
}
flattenPlanes.clear()
if (isInFlattenMode)
{
val planes = this.model!!.createFlattenPlanes(selectedObject)
flattenPlanes.addAll(planes)
}
}
override fun onDrawFrame(gl:GL10) {
if (backgroundModel == null) return // Not initialized yet
val dt = Math.min(System.currentTimeMillis() - lastDraw, 16)
lastDraw = System.currentTimeMillis()
// Fetch view matrix once per frame â€” getViewModelMatrix() is lazy/cached in Camera
 val viewMatrix = camera.getViewModelMatrix()
glEnable(GL_CULL_FACE)
glCullFace(GL_BACK)
glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
glDisable(GL_DEPTH_TEST)
var shader = shadersManager!!.get(GLShadersManager.SHADER_BACKGROUND)
shader.startUsing()
shader.setUniformColor("top_color", cachedBgTop)
shader.setUniformColor("bottom_color", cachedBgBottom)
backgroundModel!!.render()
shader.stopUsing()
glEnable(GL_DEPTH_TEST)
val bottom = if (Prefs.isOrthoProjectionEnabled()) camera.getDirForward().z > 0 else camera.getDirToBed().z > 0
if (lastConfigUid != SliceBeam.CONFIG_UID)
{
configureBed()
}
if (bed!!.isValid())
{
bed!!.render(shadersManager!!, bottom, viewMatrix, projectionMatrix, 1f / camera.zoom)
drawBedRuler(viewMatrix)
// Multi-plate grid: draw the other plates' beds at their offsets (edit mode only).
 if (viewer == null && !isViewerEnabled)
{
for (p in 0 until inactivePlateOffsets.size)
{
val off = inactivePlateOffsets.get(p)
System.arraycopy(viewMatrix, 0, plateViewMatrix, 0, 16)
DoubleMatrix.translateM(plateViewMatrix, 0, (off[0]).toDouble(), (off[1]).toDouble(), (0).toDouble())
bed!!.render(shadersManager!!, bottom, plateViewMatrix, projectionMatrix, 1f / camera.zoom, false)
}
}
}
drawPrimeTowerPreview(viewMatrix)
drawMeasurePoints()
drawPinnedDimensions()
if (isViewerEnabled)
{
if (viewer == null)
{
initViewer()
}
if (viewer != null)
{
viewer!!.render(viewMatrix, projectionMatrix)
}
}
// Models on inactive plates: plain dimmed render, no selection/paint/gizmo handling.
 if (viewer == null && !isViewerEnabled && !inactivePlateModels.isEmpty())
{
val simplePreview = DevicePerformancePolicy.useSimpleInactivePlatePreview(
    Prefs.isPerformanceModeEnabled(), Prefs.isLowRamDevice()
)
if (inactivePlateSimplePreview != simplePreview) {
    for (models in inactivePlateGlModels) {
        for (mesh in models) mesh.release()
        models.clear()
    }
    inactivePlateSimplePreview = simplePreview
}
shader = shadersManager!!.get(GLShadersManager.SHADER_GOURAUD_LIGHT)
shader.startUsing()
shader.setUniform("emission_factor", 0.05f)
shader.setUniformMatrix4fv("projection_matrix", projectionMatrix)
val palette = if (isPaintMode) paintPalette else Prefs.getFilamentPalette()
val inactiveColor = ColorUtils.blendARGB(if (palette.size > 0) palette[0] else cachedAccentColor, Color.GRAY, 0.45f)
for (p in 0 until inactivePlateModels.size)
{
val m = inactivePlateModels.get(p)
val off = inactivePlateOffsets.get(p)
val list = inactivePlateGlModels.get(p)
System.arraycopy(viewMatrix, 0, plateViewMatrix, 0, 16)
DoubleMatrix.translateM(plateViewMatrix, 0, (off[0]).toDouble(), (off[1]).toDouble(), (0).toDouble())
shader.setUniformMatrix4fv("view_model_matrix", plateViewMatrix)
DoubleMatrix.setIdentityM(modelMatrix, 0)
Slic3rUtils.calcViewNormalMatrix(plateViewMatrix, modelMatrix, normalMatrix)
shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
for (i in 0 until m.objectsCount)
{
val left = m.isLeftHanded(i)
if (left) glFrontFace(GL_CW)
shader.setUniform("volume_mirrored", left)
while (list.size <= i)
{
val gm = GLModel()
if (simplePreview) gm.initBoundingBox(m, list.size) else gm.initFrom(m, list.size)
list.add(gm)
}
val gm = list.get(i)
gm.setColor(inactiveColor)
gm.render()
if (left) glFrontFace(GL_CCW)
}
}
shader.stopUsing()
}
if (viewer == null && this.model != null)
{
shader = shadersManager!!.get(GLShadersManager.SHADER_GOURAUD_LIGHT)
shader.startUsing()
val color = cachedAccentColor
val hoverColor = cachedHoverColor
if (!isPaintMode) {
val currentPalette = if (previewPaletteModel === model) previewPalette ?: Prefs.getFilamentPalette()
    else Prefs.getFilamentPalette()
if (!paintPalette.contentEquals(currentPalette)) {
    paintPalette = currentPalette
    // Recolor cached geometry when the temporary 3MF palette arrives after mesh loading.
    // Rebuilding every triangle just to change a color freezes large assemblies.
    for (overlays in committedOverlays.values) for (overlay in overlays)
        overlay.color = currentPalette.getOrNull(overlay.filamentIndex) ?: fallbackFilamentColor(overlay.filamentIndex)
}
}
for (i in 0 until this.model!!.objectsCount)
{
val left = this.model!!.isLeftHanded(i)
if (left)
{
glFrontFace(GL_CW)
}
val selected = selectedObjects.contains(i)
val primary = i == selectedObject
shader.setUniform("emission_factor", 0.05f)
DoubleMatrix.setIdentityM(modelMatrix, 0)
if (selected)
{
// Live move delta applies to the whole selection (group move).
 DoubleMatrix.translateM(modelMatrix, 0, selX, selY, selZ)
// A multi-selection previews rotation/scale around its shared bounds center.
 if (selectionTransformIsGroup)
{
DoubleMatrix.translateM(modelMatrix, 0, selectionTransformPivot.x, selectionTransformPivot.y, selectionTransformPivot.z)
DoubleMatrix.rotateM(modelMatrix, 0, selRotX, (1).toDouble(), (0).toDouble(), (0).toDouble())
DoubleMatrix.rotateM(modelMatrix, 0, selRotY, (0).toDouble(), (1).toDouble(), (0).toDouble())
DoubleMatrix.rotateM(modelMatrix, 0, selRotZ, (0).toDouble(), (0).toDouble(), (1).toDouble())
DoubleMatrix.scaleM(modelMatrix, 0, selScaleX, selScaleY, selScaleZ)
DoubleMatrix.translateM(modelMatrix, 0, -selectionTransformPivot.x, -selectionTransformPivot.y, -selectionTransformPivot.z)
}
// Single-object preview remains around the object's existing origin.
else if (primary)
{
this.model!!.getTranslation(i, translate)
this.model!!.getRotation(i, rotate)
DoubleMatrix.translateM(modelMatrix, 0, translate.x, translate.y, translate.z)
DoubleMatrix.rotateM(modelMatrix, 0, selRotX, (1).toDouble(), (0).toDouble(), (0).toDouble())
DoubleMatrix.rotateM(modelMatrix, 0, selRotY, (0).toDouble(), (1).toDouble(), (0).toDouble())
DoubleMatrix.rotateM(modelMatrix, 0, selRotZ, (0).toDouble(), (0).toDouble(), (1).toDouble())
DoubleMatrix.scaleM(modelMatrix, 0, selScaleX, selScaleY, selScaleZ)
DoubleMatrix.translateM(modelMatrix, 0, -translate.x, -translate.y, -translate.z)
}
}
DoubleMatrix.multiplyMM(outModelMatrix, 0, viewMatrix, 0, modelMatrix, 0)
shader.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
shader.setUniformMatrix4fv("projection_matrix", projectionMatrix)
Slic3rUtils.calcViewNormalMatrix(viewMatrix, modelMatrix, normalMatrix)
shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
shader.setUniform("volume_mirrored", left)
if (glModels.size < i + 1)
{
val glModel = GLModel()
initObjectPreview(glModel, i)
glModels.add(glModel)
}
val glModel = glModels.get(i)
val hovering = glModel.isHovering || selected
// FIXME: Render is lagging out with hover progress
// if (hovering && glModel.hoverProgress < 1) {
// glModel.hoverProgress = Math.min(glModel.hoverProgress + dt / 50f, 1);
// glView!!.queueEvent(() -> glView!!.requestRender());
// } else if (!hovering && glModel.hoverProgress > 0) {
// glModel.hoverProgress = Math.max(glModel.hoverProgress - dt / 50f, 0);
// glView!!.queueEvent(() -> glView!!.requestRender());
// }
 val paintingThis = isPaintMode && i == paintObject
// While painting, show the live session overlays; otherwise the persisted committed ones.
 val overlays = if (paintingThis) paintOverlays else getCommittedOverlays(i)
val baseFilament = ((if (paintingThis) paintBaseFilamentPreview else null)
    ?: this.model!!.getUsedFilaments(i).firstOrNull()
    ?: 1) - 1
val baseColor = paintPalette.getOrNull(baseFilament) ?: color
val shownColor = if (isObjectOutOfBed(i)) ColorUtils.blendARGB(baseColor, Color.RED, 0.65f) else baseColor
glModel.setColor(ColorUtils.blendARGB(shownColor, Color.WHITE, if (hovering) 0.4f else 0f))
glModel.render()
if (!overlays.isEmpty())
{
// Painted facets share the object's surface; offset to avoid z-fighting.
 glEnable(GL_POLYGON_OFFSET_FILL)
glPolygonOffset(-1f, -1f)
for (o in overlays)
{
o.model.setColor(ColorUtils.blendARGB(o.color, Color.WHITE, if (hovering) 0.4f else 0f))
o.model.render()
}
glPolygonOffset(0f, 0f)
glDisable(GL_POLYGON_OFFSET_FILL)
}
if (left)
{
glFrontFace(GL_CCW)
}
if (selected)
{
shader.stopUsing()
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
glLineWidth((ViewUtils.dp(1.5f)).toFloat())
flat.startUsing()
flat.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
if (selectionModel == null)
{
selectionModel = GLModel()
}
selectionModel!!.initBoundingBox(this.model!!, i)
selectionModel!!.setColor(hoverColor)
selectionModel!!.render()
flat.stopUsing()
if (i == selectedObject && cutPlaneVisible)
{
drawCutPlane()
drawCutConnectors()
}
shader.startUsing()
}
if (isInFlattenMode)
{
shader.stopUsing()
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
flat.startUsing()
glEnable(GL_BLEND)
flat.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
for (plane in flattenPlanes)
{
val hoveringPlane = plane.isHovering
val clr = ColorUtils.blendARGB(hoverColor, color, (if (hoveringPlane) 1 else 0).toFloat())
plane.setColor(ColorUtils.setAlphaComponent(clr, ((Color.alpha(clr) * 0.75f)).toInt()))
plane.render()
}
glDisable(GL_BLEND)
flat.stopUsing()
shader.startUsing()
}
}
shader.stopUsing()
}
glDisable(GL_DEPTH_TEST)
glDisable(GL_CULL_FACE)
if (afterFrameActions.isNotEmpty()) {
    val ready = afterFrameActions.toList()
    afterFrameActions.clear()
    for (action in ready) glView?.postOnAnimation(action)
}
}
private fun rotatedCutPlaneVector(x:Double, y:Double, z:Double, rotX:Double, rotY:Double):Vec3d {
val m = DoubleArray(16)
val `in` = doubleArrayOf(x, y, z, 0.0)
val out = DoubleArray(4)
DoubleMatrix.setIdentityM(m, 0)
DoubleMatrix.rotateM(m, 0, Math.toDegrees(rotY), 0.0, 1.0, 0.0)
DoubleMatrix.rotateM(m, 0, Math.toDegrees(rotX), 1.0, 0.0, 0.0)
DoubleMatrix.multiplyMV(out, 0, m, 0, `in`, 0)
return Vec3d(out[0], out[1], out[2]).normalize()
}
private fun raycastCutPlane(x:Float, y:Float):Vec3d? {
val z:Float
val rotX:Float
val rotY:Float
val min = Vec3d()
val max = Vec3d()
synchronized (this) {
if (!cutPlaneVisible) return null
z = cutPlaneZ
rotX = cutPlaneRotX
rotY = cutPlaneRotY
min.set(cutPlaneMin.x, cutPlaneMin.y, cutPlaneMin.z)
max.set(cutPlaneMax.x, cutPlaneMax.y, cutPlaneMax.z)
}
val point = Slic3rUtils.unproject(camera.getViewModelMatrix(), projectionMatrix, viewportWidth, viewportHeight, (x).toDouble(), (y).toDouble())
var direction = camera.getDirForward().clone()
if (!Prefs.isOrthoProjectionEnabled())
{
direction = point.clone().add(camera.position.clone().negate()).normalize()
}
val planePoint = Vec3d((min.x + max.x) / 2, (min.y + max.y) / 2, (z).toDouble())
val normal = rotatedCutPlaneVector(0.0, 0.0, 1.0, rotX.toDouble(), rotY.toDouble())
val denom = normal.x * direction.x + normal.y * direction.y + normal.z * direction.z
if (Math.abs(denom) < 1e-8) return null
val t = ((planePoint.x - point.x) * normal.x + (planePoint.y - point.y) * normal.y + (planePoint.z - point.z) * normal.z) / denom
if (t < 0) return null
val hit = point.clone().add(direction.clone().multiply(t))
val cutMatrix = DoubleArray(16)
val inverse = DoubleArray(16)
val local = DoubleArray(4)
DoubleMatrix.setIdentityM(cutMatrix, 0)
DoubleMatrix.translateM(cutMatrix, 0, planePoint.x, planePoint.y, planePoint.z)
DoubleMatrix.rotateM(cutMatrix, 0, Math.toDegrees((rotY).toDouble()), 0.0, 1.0, 0.0)
DoubleMatrix.rotateM(cutMatrix, 0, Math.toDegrees((rotX).toDouble()), 1.0, 0.0, 0.0)
if (!DoubleMatrix.invertM(inverse, 0, cutMatrix, 0)) return null
DoubleMatrix.multiplyMV(local, 0, inverse, 0, doubleArrayOf(hit.x, hit.y, hit.z, 1.0), 0)
val half = cutPlaneHalfSize(min, max, rotX, rotY)
if (Math.abs(local[0]) > half[0] || Math.abs(local[1]) > half[1]) return null
return hit
}
/** Half width and depth of the shown plane around the middle of the object, in mm. */
private fun cutPlaneHalfSize(min: Vec3d, max: Vec3d, rotX: Float, rotY: Float): DoubleArray {
    val padding = 20.0
    val width = max.x - min.x
    val depth = max.y - min.y
    if (rotX == 0f && rotY == 0f) return doubleArrayOf(width / 2 + padding, depth / 2 + padding)
    val height = max.z - min.z
    val half = Math.sqrt(width * width + depth * depth + height * height) / 2 + padding
    return doubleArrayOf(half, half)
}
private fun tryAddCutConnector(x:Float, y:Float):Boolean {
val enabled:Boolean
val radius:Float
val height:Float
val type:Int
val targetObjectIndex:Int
synchronized (this) {
enabled = cutConnectorPlacement
radius = cutConnectorRadius
height = cutConnectorHeight
type = cutConnectorType
targetObjectIndex = cutConnectorTargetObjectIndex
}
val activeModel = this.model
if (!enabled || activeModel == null || targetObjectIndex < 0 || targetObjectIndex >= activeModel.objectsCount) return false
val hit = raycastCutPlane(x, y)
if (hit == null) return false
val preview = CutConnectorPreview()
preview.position = hit
preview.radius = radius
preview.height = height
preview.type = type
preview.rotX = cutPlaneRotX.toDouble()
preview.rotY = cutPlaneRotY.toDouble()
synchronized (this) {
var list = cutConnectorPreviews.get(targetObjectIndex)
if (list == null)
{
list = ArrayList()
cutConnectorPreviews.put(targetObjectIndex, list)
}
list.add(preview)
cutConnectorsDirty = true
}
return true
}
private fun addLine(vertices:MutableList<Float>, a:Vec3d, b:Vec3d) {
vertices.add((a.x).toFloat())
vertices.add((a.y).toFloat())
vertices.add((a.z).toFloat())
vertices.add((b.x).toFloat())
vertices.add((b.y).toFloat())
vertices.add((b.z).toFloat())
}
private fun drawCutConnectors() {
var previews:List<CutConnectorPreview> = emptyList()
val dirty:Boolean
synchronized (this) {
val displayObject = if (cutConnectorPlacement) cutConnectorTargetObjectIndex else selectedObject
val current = cutConnectorPreviews.get(displayObject)
if (current == null || current.isEmpty()) return
previews = ArrayList(current)
dirty = cutConnectorsDirty
cutConnectorsDirty = false
}
if (dirty || cutConnectorsVBO == -1 || cutConnectorsVAO == -1)
{
val vertices = ArrayList<Float>()
val segments = 32
for (c in previews)
{
val bx = rotatedCutPlaneVector(1.0, 0.0, 0.0, c.rotX, c.rotY)
val by = rotatedCutPlaneVector(0.0, 1.0, 0.0, c.rotX, c.rotY)
val bn = rotatedCutPlaneVector(0.0, 0.0, 1.0, c.rotX, c.rotY)
val half = bn.clone().multiply(c.height * 0.5)
val bottomCenter = c.position.clone().add(half.clone().negate())
val topCenter = c.position.clone().add(half)
var firstBottom:Vec3d? = null
var firstTop:Vec3d? = null
var prevBottom:Vec3d? = null
var prevTop:Vec3d? = null
for (s in 0..segments)
{
val a = 2.0 * Math.PI * s / segments
val radial = bx.clone().multiply(Math.cos(a) * c.radius).add(by.clone().multiply(Math.sin(a) * c.radius))
val bottom = bottomCenter.clone().add(radial)
val top = topCenter.clone().add(radial.clone())
if (s == 0)
{
firstBottom = bottom
firstTop = top
}
else
{
addLine(vertices, prevBottom!!, bottom)
addLine(vertices, prevTop!!, top)
if (s % 8 == 0) addLine(vertices, bottom, top)
}
prevBottom = bottom
prevTop = top
}
if (firstBottom != null && firstTop != null)
{
addLine(vertices, firstBottom!!, firstTop!!)
addLine(vertices, c.position.clone().add(bx.clone().multiply(-c.radius.toDouble())), c.position.clone().add(bx.clone().multiply(c.radius.toDouble())))
addLine(vertices, c.position.clone().add(by.clone().multiply(-c.radius.toDouble())), c.position.clone().add(by.clone().multiply(c.radius.toDouble())))
}
}
cutConnectorsVertexCount = vertices.size / 3
if (cutConnectorsVertexCount == 0) return
if (cutConnectorsVertexBuffer == null || cutConnectorsVertexBuffer!!.capacity() < vertices.size)
{
val bb = java.nio.ByteBuffer.allocateDirect(vertices.size * 4)
bb.order(java.nio.ByteOrder.nativeOrder())
cutConnectorsVertexBuffer = bb.asFloatBuffer()
}
cutConnectorsVertexBuffer!!.clear()
for (f in vertices) cutConnectorsVertexBuffer!!.put(f)
cutConnectorsVertexBuffer!!.position(0)
if (cutConnectorsVBO == -1)
{
val buffers = IntArray(1)
glGenBuffers(1, buffers, 0)
cutConnectorsVBO = buffers[0]
}
glBindBuffer(GL_ARRAY_BUFFER, cutConnectorsVBO)
glBufferData(GL_ARRAY_BUFFER, vertices.size * 4, cutConnectorsVertexBuffer, GL_STATIC_DRAW)
glBindBuffer(GL_ARRAY_BUFFER, 0)
if (cutConnectorsVAO == -1)
{
val vaos = IntArray(1)
glGenVertexArrays(1, vaos, 0)
cutConnectorsVAO = vaos[0]
}
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
val posLoc = flat.getAttribLocation("v_position")
glBindVertexArray(cutConnectorsVAO)
glBindBuffer(GL_ARRAY_BUFFER, cutConnectorsVBO)
glEnableVertexAttribArray(posLoc)
glVertexAttribPointer(posLoc, 3, GL_FLOAT, false, 3 * 4, 0)
glBindVertexArray(0)
glBindBuffer(GL_ARRAY_BUFFER, 0)
}
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
flat.startUsing()
flat.setUniformMatrix4fv("view_model_matrix", camera.getViewModelMatrix())
flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
flat.setUniform4f("uniform_color", 1.0f, 0.65f, 0.10f, 0.95f)
glLineWidth((ViewUtils.dp(2.0f)).toFloat())
glBindVertexArray(cutConnectorsVAO)
glDrawArrays(GL_LINES, 0, cutConnectorsVertexCount)
glBindVertexArray(0)
flat.stopUsing()
}
private fun drawCutPlane() {
val z:Float
val rotX:Float
val rotY:Float
val min = Vec3d()
val max = Vec3d()
val dirty:Boolean
synchronized (this) {
z = cutPlaneZ
rotX = cutPlaneRotX
rotY = cutPlaneRotY
min.set(cutPlaneMin.x, cutPlaneMin.y, cutPlaneMin.z)
max.set(cutPlaneMax.x, cutPlaneMax.y, cutPlaneMax.z)
dirty = cutPlaneDirty
cutPlaneDirty = false
}
if (dirty || cutPlaneVBO == -1 || cutPlaneVAO == -1)
{
val half = cutPlaneHalfSize(min, max, rotX, rotY)
val minX = -half[0].toFloat()
val maxX = half[0].toFloat()
val minY = -half[1].toFloat()
val maxY = half[1].toFloat()
val vertices = floatArrayOf(minX, minY, 0.0f, maxX, minY, 0.0f, maxX, maxY, 0.0f, minX, maxY, 0.0f)
if (cutPlaneVertexBuffer == null)
{
val bb = java.nio.ByteBuffer.allocateDirect(vertices.size * 4)
bb.order(java.nio.ByteOrder.nativeOrder())
cutPlaneVertexBuffer = bb.asFloatBuffer()
}
cutPlaneVertexBuffer!!.clear()
cutPlaneVertexBuffer!!.put(vertices)
cutPlaneVertexBuffer!!.position(0)
if (cutPlaneVBO == -1)
{
val buffers = IntArray(1)
glGenBuffers(1, buffers, 0)
cutPlaneVBO = buffers[0]
}
glBindBuffer(GL_ARRAY_BUFFER, cutPlaneVBO)
glBufferData(GL_ARRAY_BUFFER, vertices.size * 4, cutPlaneVertexBuffer, GL_STATIC_DRAW)
glBindBuffer(GL_ARRAY_BUFFER, 0)
if (cutPlaneVAO == -1)
{
val vaos = IntArray(1)
glGenVertexArrays(1, vaos, 0)
cutPlaneVAO = vaos[0]
}
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
val posLoc = flat.getAttribLocation("v_position")
glBindVertexArray(cutPlaneVAO)
glBindBuffer(GL_ARRAY_BUFFER, cutPlaneVBO)
glEnableVertexAttribArray(posLoc)
glVertexAttribPointer(posLoc, 3, GL_FLOAT, false, 3 * 4, 0)
glBindVertexArray(0)
glBindBuffer(GL_ARRAY_BUFFER, 0)
}
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
flat.startUsing()
System.arraycopy(modelMatrix, 0, cutPlaneModelMatrix, 0, 16)
// The plane turns around the middle of the object, exactly like the cut in Model.cutAround.
DoubleMatrix.translateM(cutPlaneModelMatrix, 0, (min.x + max.x) / 2, (min.y + max.y) / 2, (z).toDouble())
DoubleMatrix.rotateM(cutPlaneModelMatrix, 0, Math.toDegrees((rotY).toDouble()), 0.0, 1.0, 0.0)
DoubleMatrix.rotateM(cutPlaneModelMatrix, 0, Math.toDegrees((rotX).toDouble()), 1.0, 0.0, 0.0)
val viewMatrix = camera.getViewModelMatrix()
DoubleMatrix.multiplyMM(cutPlaneOutModelMatrix, 0, viewMatrix, 0, cutPlaneModelMatrix, 0)
flat.setUniformMatrix4fv("view_model_matrix", cutPlaneOutModelMatrix)
flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
flat.setUniform4f("uniform_color", 1.0f, 1.0f, 1.0f, 0.3f)
val blendEnabled = glIsEnabled(GL_BLEND)
glEnable(GL_BLEND)
glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
glDepthMask(false)
val cullEnabled = glIsEnabled(GL_CULL_FACE)
glDisable(GL_CULL_FACE)
glBindVertexArray(cutPlaneVAO)
glDrawArrays(GL_TRIANGLE_FAN, 0, 4)
glBindVertexArray(0)
glDepthMask(true)
if (!blendEnabled)
{
glDisable(GL_BLEND)
}
if (cullEnabled)
{
glEnable(GL_CULL_FACE)
}
flat.stopUsing()
}
private fun drawPrimeTowerPreview(viewMatrix:DoubleArray) {
if (isViewerEnabled || bed == null || !bed!!.isValid()) return
val cfg = SliceBeam.buildCurrentConfigObjectOrNull() ?: return
if (!isPrimeTowerEnabled(cfg)) return
val x = towerX(cfg)
val y = towerY(cfg)
val w = towerWidth(cfg)
val d = towerDepth(cfg, w)
val h = primeTowerHeight
if (primeTowerModel == null)
{
primeTowerModel = GLModel()
}
if (!primeTowerModel!!.isInitialized() || Math.abs(primeTowerWidth - w) > 0.01 || Math.abs(primeTowerDepth - d) > 0.01)
{
primeTowerModel!!.reset()
primeTowerModel!!.initBox(w.toFloat(), d.toFloat(), h.toFloat())
primeTowerWidth = w
primeTowerDepth = d
}
var shader = shadersManager!!.get(GLShadersManager.SHADER_GOURAUD_LIGHT)
shader.startUsing()
shader.setUniform("emission_factor", 0.45f)
shader.setUniformMatrix4fv("projection_matrix", projectionMatrix)
DoubleMatrix.setIdentityM(modelMatrix, 0)
DoubleMatrix.translateM(modelMatrix, 0, x, y, (0).toDouble())
DoubleMatrix.multiplyMM(outModelMatrix, 0, viewMatrix, 0, modelMatrix, 0)
shader.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
Slic3rUtils.calcViewNormalMatrix(viewMatrix, modelMatrix, normalMatrix)
shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
shader.setUniform("volume_mirrored", false)
val blend = glIsEnabled(GL_BLEND)
glEnable(GL_BLEND)
glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
primeTowerModel!!.setColor(ColorUtils.setAlphaComponent(Color.YELLOW, if (java.lang.Double.isNaN(primeTowerPreviewX)) 150 else 225))
primeTowerModel!!.render()
if (!blend) glDisable(GL_BLEND)
shader.stopUsing()
}
private fun drawMeasurePoints() {
if (!this.isInMeasureMode) return
if (measurePointModel == null)
{
measurePointModel = GLModel()
measurePointModel!!.initBox(3.0f, 3.0f, 3.0f)
}
val viewMatrix = camera.getViewModelMatrix()
var shader = shadersManager!!.get(GLShadersManager.SHADER_GOURAUD_LIGHT)
shader.startUsing()
shader.setUniform("emission_factor", 0.6f)
shader.setUniformMatrix4fv("projection_matrix", projectionMatrix)
shader.setUniform("volume_mirrored", false)
val blend = glIsEnabled(GL_BLEND)
glEnable(GL_BLEND)
glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
if (measurePointA != null)
{
DoubleMatrix.setIdentityM(modelMatrix, 0)
DoubleMatrix.translateM(modelMatrix, 0, measurePointA!!.x - 1.5, measurePointA!!.y - 1.5, measurePointA!!.z - 1.5)
DoubleMatrix.multiplyMM(outModelMatrix, 0, viewMatrix, 0, modelMatrix, 0)
shader.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
Slic3rUtils.calcViewNormalMatrix(viewMatrix, modelMatrix, normalMatrix)
shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
measurePointModel!!.setColor(Color.RED)
measurePointModel!!.render()
}
if (measurePointB != null)
{
DoubleMatrix.setIdentityM(modelMatrix, 0)
DoubleMatrix.translateM(modelMatrix, 0, measurePointB!!.x - 1.5, measurePointB!!.y - 1.5, measurePointB!!.z - 1.5)
DoubleMatrix.multiplyMM(outModelMatrix, 0, viewMatrix, 0, modelMatrix, 0)
shader.setUniformMatrix4fv("view_model_matrix", outModelMatrix)
Slic3rUtils.calcViewNormalMatrix(viewMatrix, modelMatrix, normalMatrix)
shader.setUniformMatrix3fv("view_normal_matrix", normalMatrix)
measurePointModel!!.setColor(Color.GREEN)
measurePointModel!!.render()
}
if (!blend) glDisable(GL_BLEND)
shader.stopUsing()
if (measurePointA != null && measurePointB != null)
{
val lineVertices = floatArrayOf((measurePointA!!.x).toFloat(), (measurePointA!!.y).toFloat(), (measurePointA!!.z).toFloat(), (measurePointB!!.x).toFloat(), (measurePointB!!.y).toFloat(), (measurePointB!!.z).toFloat())
val buffer = java.nio.ByteBuffer.allocateDirect(lineVertices.size * 4)
.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
buffer.put(lineVertices).position(0)
val flat = shadersManager!!.get(GLShadersManager.SHADER_FLAT)
flat.startUsing()
flat.setUniformMatrix4fv("view_model_matrix", camera.getViewModelMatrix())
flat.setUniformMatrix4fv("projection_matrix", projectionMatrix)
flat.setUniform4f("uniform_color", 0.0f, 0.8f, 1.0f, 1.0f)
glLineWidth((ViewUtils.dp(4.0f)).toFloat())
val posLoc = flat.getAttribLocation("position")
glEnableVertexAttribArray(posLoc)
glVertexAttribPointer(posLoc, 3, GL_FLOAT, false, 0, buffer)
glDrawArrays(GL_LINES, 0, 2)
glDisableVertexAttribArray(posLoc)
flat.stopUsing()
}
}
fun deleteObject(i:Int):Boolean {
if (this.model == null) return false
ru.ytkab0bp.slicebeam.utils.DebugUtils.assertTrue(i >= 0 && i < this.model!!.objectsCount)
this.model!!.deleteObject(i)
if (glModels.size > i)
{
glModels.removeAt(i).release()
}
// Keep the multi-selection consistent: drop the deleted index and shift higher ones down.
 val shifted = LinkedHashSet<Int>()
for (idx in selectedObjects)
{
if (idx == i) continue
shifted.add(if (idx > i) idx - 1 else idx)
}
selectedObjects.clear()
selectedObjects.addAll(shifted)
if (i == selectedObject)
{
selectedObject = -1
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
}
else if (selectedObject > i)
{
selectedObject--
}
if (this.model!!.objectsCount == 0)
{
this.model!!.release()
model = null
selectedObjects.clear()
}
SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
return true
}
/** Packs a private model copy; the caller dispatches native bed arrangement to the GL thread. */
/** Returns the number of copies placed, or zero when the model or bed cannot accept them. */
internal fun fillBedModel(
    activeModel: Model,
    objectIndex: Int,
    viewerEnabled: Boolean,
    estimatedCapacity: Int,
    arrangeCandidate: (Model) -> Boolean,
): Int = FillBedModelOperation.run(
    activeModel = activeModel,
    objectIndex = objectIndex,
    viewerEnabled = viewerEnabled,
    estimatedCapacity = estimatedCapacity,
    arrangeCandidate = arrangeCandidate,
)
fun arrangeObjects(): Boolean {
    val activeModel = model ?: return false
    val activeBed = bed ?: return false
    if (!activeBed.isValid() || isViewerEnabled || activeModel.objectsCount == 0) return false
    val translations = ArrayList<Vec3d>(activeModel.objectsCount)
    for (index in 0 until activeModel.objectsCount) {
        val translation = Vec3d()
        activeModel.getTranslation(index, translation)
        translations.add(translation)
    }
    val arranged = activeBed.arrange(activeModel)
    if (!arranged) {
        translations.forEachIndexed { index, before ->
            val after = Vec3d()
            activeModel.getTranslation(index, after)
            activeModel.translate(index, before.x - after.x, before.y - after.y, before.z - after.z)
        }
    }
    activeModel.resetBoundingBox()
    resetGlModels()
    return arranged
}
/**
 * Estimate how many copies of an object can fit on the bed
 * based on bounding box dimensions.
 */
internal fun estimateBedCapacity(activeModel: Model, activeBed: Bed3D, objectIndex:Int):Int {
val bedMin = activeBed.getVolumeMin()
val bedMax = activeBed.getVolumeMax()
val bedWidth = bedMax!!.x - bedMin!!.x
val bedDepth = bedMax!!.y - bedMin!!.y
val objMin = Vec3d()
val objMax = Vec3d()
activeModel.getBoundingBoxApprox(objectIndex, objMin, objMax)
val objWidth = objMax.x - objMin.x
val objDepth = objMax.y - objMin.y
// Add spacing between objects â€” must match the arrange min_obj_distance (6mm gap)
 val spacing = 6.0
return FillBedPlanner.estimatedCapacity(bedWidth, bedDepth, objWidth, objDepth, spacing)
}
/**
 * Duplicate the currently selected object (single copy).
 */
 fun duplicateSelectedObject():Int {
val activeModel = model ?: return 0
val activeBed = bed ?: return 0
val sourceIndex = selectedObject
if (!activeBed.isValid() || isViewerEnabled || sourceIndex !in 0 until activeModel.objectsCount) return 0
val originalCount = activeModel.objectsCount
val originalTranslations = ArrayList<Vec3d>(originalCount)
for (index in 0 until originalCount) {
    val translation = Vec3d()
    activeModel.getTranslation(index, translation)
    originalTranslations.add(translation)
}
val sourceModel = Model()
try
{
sourceModel.addObject(activeModel, sourceIndex)
activeModel.addObject(sourceModel, 0)
activeModel.resetBoundingBox()
if (!activeBed.arrange(activeModel)) {
    // Arrange may have moved existing objects before reporting that the full plate cannot fit.
    // Roll back both the new copy and every original placement so a failed action is atomic.
    activeModel.deleteObject(activeModel.objectsCount - 1)
    originalTranslations.forEachIndexed { index, before ->
        val after = Vec3d()
        activeModel.getTranslation(index, after)
        activeModel.translate(index, before.x - after.x, before.y - after.y, before.z - after.z)
    }
    activeModel.resetBoundingBox()
    resetGlModels()
    return 0
}
activeModel.resetBoundingBox()
resetGlModels()
SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
return 1
}
finally
{
sourceModel.release()
}
}
/** Duplicates the current multi-selection as complete groups and arranges once. */
fun duplicateSelectedObjects(copies: Int): Int {
    return duplicateSelectedObjects(copies, null)
}

/** Duplicates only when the selection captured by the confirmation dialog is still current. */
internal fun duplicateSelectedObjects(copies: Int, expectedSelection: ModelSelectionSnapshot?): Int {
    val activeModel = model ?: return 0
    val activeBed = bed ?: return 0
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection))
        return MODEL_EDIT_STALE_SELECTION
    if (!activeBed.isValid() || isViewerEnabled) return 0
    val sourceIndices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (sourceIndices.isEmpty()) return 0
    val groupCopies = copies.coerceIn(1, 50)
    val originalCount = activeModel.objectsCount
    val originalTranslations = ArrayList<Vec3d>(originalCount)
    for (index in 0 until originalCount) {
        val translation = Vec3d()
        activeModel.getTranslation(index, translation)
        originalTranslations.add(translation)
    }
    val sourceGroup = Model()
    try {
        sourceIndices.forEach { sourceGroup.addObject(activeModel, it) }
        repeat(groupCopies) {
            for (index in 0 until sourceGroup.objectsCount) activeModel.addObject(sourceGroup, index)
        }
        activeModel.resetBoundingBox()
        if (!activeBed.arrange(activeModel)) {
            while (activeModel.objectsCount > originalCount) activeModel.deleteObject(activeModel.objectsCount - 1)
            originalTranslations.forEachIndexed { index, before ->
                val after = Vec3d()
                activeModel.getTranslation(index, after)
                activeModel.translate(index, before.x - after.x, before.y - after.y, before.z - after.z)
            }
            activeModel.resetBoundingBox()
            resetGlModels()
            return 0
        }
        activeModel.resetBoundingBox()
        resetGlModels()
        SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
        return groupCopies
    } finally {
        sourceGroup.release()
    }
}
@JvmOverloads fun beginPaint(objIdx:Int, mode:Int = PAINT_MODE_COLOR): Boolean {
if (this.model == null || objIdx < 0 || objIdx >= this.model!!.objectsCount) return false
// A paint session copies facet state and overlays. Refuse the high-memory path even if
// another caller skipped the UI check; the user may explicitly simplify first.
if (LargeModelPick.needsPreciseSurfaceSimplification(this.model!!.getTriangleCount(objIdx))) return false
endPaintInternal(false)
// Ensure the object's GLModel + precise raycast tree exist (built lazily in onDrawFrame otherwise).
 while (glModels.size <= objIdx)
{
val gm = GLModel()
gm.initFrom(this.model!!, glModels.size)
glModels.add(gm)
}
// Editing/painting must raycast against the full-resolution model, even if the
// normal viewport was using a reduced mesh for this object.
if (!glModels[objIdx].initForPaint(this.model!!, objIdx)) {
    Log.e("GLRenderer", "Could not prepare precise paint raycast for object=$objIdx")
    return false
}
paintModeKind = mode
val group = PaintGroup.start(this.model!!, objIdx, mode)
if (group == null) {
Log.e("GLRenderer", "Could not start paint session for object=$objIdx mode=$mode")
return false
}
paintGroup = group
paintDirtyParts.addAll(0 until group.size)
lastPaintDab = null
paintObject = objIdx
isPaintMode = true
paintBaseFilamentPreview = null
lastPaintOverlayRebuildAtMs = 0L
paintOverlayRebuildPending = false
paintOverlayRefreshGeneration++
paintOverlayRefreshScheduled = false
paintPalette = Prefs.getFilamentPalette()
rebuildPaintOverlays()
notifyPaintHistoryChanged()
return true
}
fun setPaintHistoryObserver(observer: ((Boolean, Boolean) -> Unit)?) {
    paintHistoryObserver = observer
}
fun refreshPaintHistoryState() {
    notifyPaintHistoryChanged()
}
private fun notifyPaintHistoryChanged() {
    val canUndo = paintGroup?.canUndo() == true
    val canRedo = paintGroup?.canRedo() == true
    ViewUtils.postOnMainThread { paintHistoryObserver?.invoke(canUndo, canRedo) }
}
fun beginPaintStroke() {
    lastPaintDab = null
    paintGroup?.beginStroke(paintFilament)
}
fun endPaintStroke() {
    paintGroup?.endStroke()
    if (paintOverlayRebuildPending) rebuildPaintOverlays(force = true)
    notifyPaintHistoryChanged()
}
fun undoPaintStroke() {
    val parts = paintGroup?.undo().orEmpty()
    if (parts.isNotEmpty()) { paintDirtyParts.addAll(parts); rebuildPaintOverlays(force = true) }
    notifyPaintHistoryChanged()
}
fun redoPaintStroke() {
    val parts = paintGroup?.redo().orEmpty()
    if (parts.isNotEmpty()) { paintDirtyParts.addAll(parts); rebuildPaintOverlays(force = true) }
    notifyPaintHistoryChanged()
}
/** Overlay color for a painted state in the current paint mode. */
 private fun paintStateColor(f:Int):Int {
if (paintModeKind == PAINT_MODE_COLOR)
    return if ((f - 1) < paintPalette.size) paintPalette[f - 1] else cachedAccentColor
if (paintModeKind == PAINT_MODE_FUZZY) return -0xc07301 // fuzzy = blue
return if (f == 2) -0x18b3c4 else -0xd1338f // block = red, enforce = green
}
/** Returns the new index of the object when it moved within the list, otherwise -1. */
private fun commitPaint(group: PaintGroup): Int {
    val old = paintObject
    val layersLost = group.grouped && model?.hasAdaptiveLayerHeight(old) == true
    val index = try {
        group.commit()
    } catch (error: Exception) {
        Log.e("GLRenderer", "Paint could not be written into the model", error)
        -1
    }
    val message = when {
        index < 0 -> tr("Die Bemalung konnte nicht gespeichert werden. Das Modell ist unverändert.")
        index != old && layersLost -> tr("Die variable Schichthöhe dieses Modells wurde zurückgesetzt. Wende sie bei Bedarf neu an.")
        else -> null
    }
    if (message != null) ViewUtils.postOnMainThread {
        SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent(message))
    }
    return if (index == old) -1 else index
}
fun endPaint(commit:Boolean) {
endPaintInternal(commit)
}
private fun endPaintInternal(commit:Boolean) {
paintOverlayRefreshGeneration++
paintOverlayRefreshScheduled = false
val group = paintGroup
paintGroup = null
var moved = -1
if (group != null)
{
group.endStroke()
if (commit) moved = commitPaint(group)
group.end()
}
paintDirtyParts.clear()
paintPartOverlays.clear()
lastPaintDab = null
for (o in paintOverlays) o.model.release()
paintOverlays.clear()
if (paintObject != -1) invalidateCommittedOverlays(paintObject) // rebuild persisted view from committed data
paintObject = -1
if (moved >= 0) {
    // A painted group is put back together as a new entry at the end of the list.
    resetGlModels()
    setSelectedObject(moved)
    SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
    SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
}
paintBaseFilamentPreview = null
isPaintMode = false
paintOverlayRebuildPending = false
notifyPaintHistoryChanged()
}
/** Set object i's base filament (1-based) and refresh its persisted colors. */
 fun setObjectBaseFilament(i:Int, filament:Int) {
if (this.model == null) return
this.model!!.setExtruder(i, filament)
invalidateCommittedOverlays(i)
}
fun setObjectUniformFilament(i: Int, filament: Int) {
if (this.model == null) return
val group = paintGroup
if (group != null && i == paintObject) group.setUniformFilament(filament)
else this.model!!.setUniformFilament(i, filament)
invalidateCommittedOverlays(i)
}
/** Applies a delayed per-object assignment only if its opening model/selection is unchanged. */
internal fun setObjectUniformFilamentIfCurrent(
    i: Int,
    filament: Int,
    expectedSelection: ModelSelectionSnapshot,
): Int {
    if (!isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val activeModel = model ?: return 0
    if (i !in 0 until activeModel.objectsCount || filament <= 0) return 0
    activeModel.setUniformFilament(i, filament)
    invalidateCommittedOverlays(i)
    return 1
}
/** Stage a uniform base filament for live rendering without mutating the model before Done. */
fun previewPaintBaseFilament(filament: Int) {
val group = paintGroup
if (group == null || paintObject < 0 || filament <= 0) return
if (paintBaseFilamentPreview == filament) return
// A uniform base choice intentionally replaces any imported or newly painted facet
// assignments in this draft. Clearing the session prevents commit from restoring them.
group.startOver()
paintDirtyParts.addAll(0 until group.size)
paintBaseFilamentPreview = filament
rebuildPaintOverlays(force = true)
notifyPaintHistoryChanged()
}
fun paintAt(x:Float, y:Float, rebuildPreview: Boolean = true) {
val group = paintGroup
if (group == null || paintObject < 0 || paintObject >= glModels.size) return
val gl = glModels.get(paintObject)
gl.raycaster.raycast(this, raycastHits, x, y)
val touched = preciseSurfaceHit() ?: return
if (paintTool == PAINT_TOOL_BRUSH && repeatsLastDab(touched)) return
val point = touched.position
val forward = camera.getDirForward()
// The round brush works along the view direction; without perspective that is the same everywhere.
val eye = if (Prefs.isOrthoProjectionEnabled())
    doubleArrayOf(point.x - forward.x * 1000, point.y - forward.y * 1000, point.z - forward.z * 1000)
else camera.position.asDoubleArray()
val h = doubleArrayOf(point.x, point.y, point.z)
val touch = group.find(h, touched.normal.asDoubleArray(), eye)
if (touch == null && paintTool != PAINT_TOOL_HEIGHT) {
    if (group.firstPartOnly) warnOtherPart()
    if (group.firstPartOnly || group.grouped) return
}
// Without a known triangle the engine looks for one itself, as before.
val part = touch?.part ?: 0
val at = touch?.hit ?: h
val facet = touch?.facet ?: -1
val viewer = touch?.camera ?: eye
when (paintTool) {
    PAINT_TOOL_BUCKET -> {
        group.touch(part)
        group.session(part).bucket(at, facet, paintFilament, true, bucketAngleThreshold)
        paintDirtyParts += part
    }
    PAINT_TOOL_HEIGHT -> for (index in 0 until group.size) paintHeightBand(group, index, at[2] - heightBandWidth / 2.0, at[2] + heightBandWidth / 2.0)
    else -> {
        group.touch(part)
        group.session(part).brush(at, facet, paintBrushRadius, paintFilament, viewer, isBrushSphere)
        paintDirtyParts += part
        if (group.grouped) paintNeighbours(group, part, h, eye)
        lastPaintDab = touched
    }
}
// Keep the native draft live while avoiding a full palette rebuild for every interpolated
// point of a coalesced touch segment. Stroke completion always forces one final refresh.
if (rebuildPreview) rebuildPaintOverlays(force = false) else paintOverlayRebuildPending = true
}
/** A quarter of the radius between two dabs still leaves a straight edge. */
private fun repeatsLastDab(hit: GLModel.HitResult): Boolean {
    val last = lastPaintDab ?: return false
    val limit = paintBrushRadius * 0.25
    val x = hit.position.x - last.position.x
    val y = hit.position.y - last.position.y
    val z = hit.position.z - last.position.z
    val sameSide = hit.normal.x * last.normal.x + hit.normal.y * last.normal.y + hit.normal.z * last.normal.z > 0.98
    return sameSide && x * x + y * y + z * z < limit * limit
}
/**
 * Lets one brush stroke run across the parts of a group. Looks along the view direction at points
 * inside the brush; where another part is in sight there, it gets the same dab.
 */
private fun paintNeighbours(group: PaintGroup, painted: Int, hit: DoubleArray, eye: DoubleArray) {
    val radius = paintBrushRadius
    val open = group.partsNear(hit[0], hit[1], hit[2], radius).filter { it != painted }.toMutableList()
    if (open.isEmpty()) return
    val pointer = glModels[paintObject].pointer
    for (sample in PaintBrushSamples.around(hit, eye, radius)) {
        val data = Native.glmodel_raycast_closest_hit(pointer, sample.origin, sample.direction)
        if (data.size < 6 || !sample.reaches(data, hit, radius, isBrushSphere)) continue
        val seen = doubleArrayOf(data[0], data[1], data[2])
        val touch = group.find(seen, doubleArrayOf(data[3], data[4], data[5]), eye, open) ?: continue
        group.touch(touch.part)
        group.session(touch.part).brush(hit, touch.facet, radius, paintFilament, eye, isBrushSphere)
        paintDirtyParts += touch.part
        open -= touch.part
        if (open.isEmpty()) return
    }
}
/** Colours everything of one part between two heights on the build plate. */
private fun paintHeightBand(group: PaintGroup, part: Int, zMin: Double, zMax: Double) {
    if (group.grouped && !group.reachesHeight(part, zMin, zMax)) return
    group.touch(part)
    paintDirtyParts += part
    val session = group.session(part)
    val surface = group.surface(part)
    val mesh = if (surface == null) null else group.mesh(part)
    if (surface == null || mesh == null) {
        session.height(zMin, zMax, paintFilament)
        return
    }
    val level = surface.bandInPart(zMin, zMax)
    // Fine and upright models: the engine picks whole triangles quickly and that is exact enough.
    if (level != null && !surface.coarseInBand(mesh, zMin, zMax)) {
        session.height(level.first, level.second, paintFilament)
        return
    }
    for (dab in surface.band(mesh, zMin, zMax))
        session.brush(dab.center, dab.facet, dab.radius, paintFilament, dab.camera, false)
}
/** Colours the whole model, for example with a surface texture. */
fun paintEverything() {
    val group = paintGroup ?: return
    group.beginStroke(paintFilament)
    for (part in 0 until group.size) {
        group.touch(part)
        group.session(part).height(-1e9, 1e9, paintFilament)
        paintDirtyParts += part
    }
    group.endStroke()
    rebuildPaintOverlays(force = true)
    notifyPaintHistoryChanged()
}
private fun warnOtherPart() {
    val now = android.os.SystemClock.elapsedRealtime()
    if (lastOtherPartWarningAt != 0L && now - lastOtherPartWarningAt < 5_000L) return
    lastOtherPartWarningAt = now
    ViewUtils.postOnMainThread {
        android.widget.Toast.makeText(SliceBeam.INSTANCE, R.string.PaintOtherPart, android.widget.Toast.LENGTH_LONG).show()
    }
}
private var lastOtherPartWarningAt = 0L
/** A bounding-box hit can select an object, but must never place paint or a surface tool. */
private fun preciseSurfaceHit(): GLModel.HitResult? {
val hit = raycastHits.firstOrNull() ?: return null
if (!hit.approximate) return hit
val now = android.os.SystemClock.elapsedRealtime()
if (lastApproximateSurfaceWarningAt == 0L || now - lastApproximateSurfaceWarningAt >= 5_000L) {
lastApproximateSurfaceWarningAt = now
ViewUtils.postOnMainThread {
android.widget.Toast.makeText(SliceBeam.INSTANCE, R.string.LargeModelPreciseSurfaceUnavailable,
    android.widget.Toast.LENGTH_LONG).show()
}
}
return null
}
fun clearPaint() {
val group = paintGroup ?: return
group.clear()
paintDirtyParts.addAll(0 until group.size)
rebuildPaintOverlays()
notifyPaintHistoryChanged()
}
private fun rebuildPaintOverlays(force: Boolean = true) {
val now = android.os.SystemClock.uptimeMillis()
if (!force && now - lastPaintOverlayRebuildAtMs < PAINT_OVERLAY_PREVIEW_INTERVAL_MS) {
    paintOverlayRebuildPending = true
    schedulePaintOverlayRefresh(PAINT_OVERLAY_PREVIEW_INTERVAL_MS - (now - lastPaintOverlayRebuildAtMs))
    return
}
lastPaintOverlayRebuildAtMs = now
paintOverlayRebuildPending = false
val group = paintGroup
if (group == null) {
    for (o in paintOverlays) o.model.release()
    paintOverlays.clear()
    return
}
// Color mode covers the full filament palette; enforce/block modes only use states 1 and 2.
val n = if (paintModeKind == PAINT_MODE_COLOR) Math.max(paintPalette.size, 1) else 2
for (part in paintDirtyParts.toList()) {
    paintPartOverlays.remove(part)?.forEach { it.model.release() }
    val overlays = Array(n) { GLModel() }
    val triangleCounts = group.session(part).buildOverlays(overlays, paintBaseFilamentPreview ?: 0)
    paintPartOverlays[part] = overlays.mapIndexedNotNull { index, gl ->
        if (triangleCounts.getOrElse(index) { 0 } > 0) PaintOverlay().apply {
            model = gl
            color = paintStateColor(index + 1)
        } else {
            gl.release()
            null
        }
    }
}
paintDirtyParts.clear()
paintOverlays.clear()
for (part in 0 until group.size) paintPartOverlays[part]?.let(paintOverlays::addAll)
}
/** Refresh a throttled paint draft even when the user pauses mid-stroke. */
private fun schedulePaintOverlayRefresh(delayMs: Long) {
    if (paintOverlayRefreshScheduled) return
    val view = glView ?: return
    paintOverlayRefreshScheduled = true
    val generation = paintOverlayRefreshGeneration
    val posted = view.postDelayed({
        view.queueEvent {
            if (generation != paintOverlayRefreshGeneration) return@queueEvent
            paintOverlayRefreshScheduled = false
            if (paintOverlayRebuildPending && paintGroup != null) {
                rebuildPaintOverlays(force = true)
                view.requestRender()
            }
        }
    }, delayMs.coerceAtLeast(1L))
    if (!posted) paintOverlayRefreshScheduled = false
}
private fun getCommittedOverlays(i:Int):List<PaintOverlay> {
var list = committedOverlays.get(i)
if (list == null)
{
list = ArrayList()
if (this.model != null && (this.model!!.hasPaint(i) || this.model!!.getUsedFilaments(i).size > 1))
{
val pal = paintPalette
// A model painted on desktop can use more filaments than the local palette has
 // slots for; cover every painted filament so nothing renders as unpainted.
 val maxPaint = this.model!!.getUsedFilaments(i).maxOrNull() ?: 1
val n = Math.min(Math.max(Math.max(pal.size, maxPaint), 1), Prefs.MAX_FILAMENT_COLORS)
for (f in 1..n)
{
val gl = GLModel()
val tris = this.model!!.buildPaintOverlay(i, gl, f)
if (tris > 0)
{
val o = PaintOverlay()
o.model = gl
o.color = if ((f - 1) < pal.size) pal[f - 1] else fallbackFilamentColor(f - 1)
o.filamentIndex = f - 1
list.add(o)
}
else
{
gl.release()
}
}
}
committedOverlays.put(i, list)
}
return list
}
private fun invalidateCommittedOverlays(i:Int) {
val list = committedOverlays.remove(i)
if (list != null) for (o in list) o.model.release()
}
private fun clearAllCommittedOverlays() {
for (l in committedOverlays.values)
    for (o in l) o.model.release()
committedOverlays.clear()
}
fun raycastObjectIndex(x:Float, y:Float):Int {
if (this.model == null) return -1
var minDistance = Double.MAX_VALUE
var j = -1
var i = 0
val c = this.model!!.objectsCount
while (i < c)
{
if (i >= glModels.size) {
i++
continue
}
val glModel = glModels.get(i)
glModel.raycaster.raycast(this, raycastHits, x, y)
val hovered = !raycastHits.isEmpty()
if (hovered)
{
val distance = raycastHits.get(0).position.distance(camera.position)
if (distance < minDistance)
{
minDistance = distance
j = i
}
}
i++
}
return j
}
fun onClick(x:Float, y:Float):Boolean {
if (this.model == null || isViewerEnabled) return false
val placementTarget = surfacePlacementTargetObject
if (placementTarget >= 0) {
    val placementSelection = surfacePlacementSelection
    if (placementSelection != null && !isSelectionSnapshotCurrent(placementSelection)) {
        cancelSurfacePlacement()
        SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent(R.string.ModelSelectionChanged))
        return true
    }
    if (placementTarget !in 0 until (this.model?.objectsCount ?: 0)) {
        cancelSurfacePlacement()
        SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent(R.string.ModelSurfacePlacementTargetUnavailable))
        return true
    }
    // Require the tapped target to be the visible object under the pointer; otherwise a
    // foreground model could make the user place the group through an occluding surface.
    if (raycastObjectIndex(x, y) != placementTarget || placementTarget !in glModels.indices) return true
    glModels[placementTarget].raycaster.raycast(this, raycastHits, x, y)
    val hit = preciseSurfaceHit() ?: return true
    val drillSpec = surfaceDrillSpec
    if (drillSpec != null) {
        // CADslicebuilder: a hole may enter through any face, including downward-facing ones.
        surfacePlacementTargetObject = -1
        SliceBeam.EVENT_BUS.fireEvent(
            ru.ytkab0bp.slicebeam.events.ObjectSurfaceDrillTapEvent(
                placementTarget, Vec3d(hit.position), Vec3d(hit.normal), drillSpec,
            ),
        )
        return true
    }
    if (hit.normal.z < -1e-6) {
        SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent(R.string.ModelSurfacePlacementNeedsUpwardFace))
        return true
    }
    surfacePlacementTargetObject = -1
    SliceBeam.EVENT_BUS.fireEvent(
        ObjectSurfacePlacementTapEvent(
            placementTarget,
            Vec3d(hit.position),
            Vec3d(hit.normal),
            surfacePlacementBooleanOperation,
        ),
    )
    return true
}
if (isInEmbossMode)
{
// Standalone surface text is explicitly placed by tapping a target. Do not let an
// unrelated preselection silently redirect the text to another object. Traditional
// emboss/engrave still operates on the selected model when one is selected.
var targetObj = if (isStandaloneTextPlacementMode) raycastObjectIndex(x, y) else selectedObject
if (targetObj == -1) targetObj = raycastObjectIndex(x, y)
if (targetObj != -1 && targetObj < glModels.size)
{
val glModel = glModels.get(targetObj)
glModel.raycaster.raycast(this, raycastHits, x, y)
val preciseHit = preciseSurfaceHit()
if (preciseHit != null)
{
val position = preciseHit.position
val normal = preciseHit.normal
SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.EmbossSurfaceClickedEvent(position, normal, targetObjectIndex = targetObj))
return true
}
}
if (isStandaloneTextPlacementMode) {
    val bedHit = raycastBed(x, y)
    if (bedHit != null) {
        val bedZ = bed?.getVolumeMin()?.z ?: bedHit.z
        SliceBeam.EVENT_BUS.fireEvent(
            ru.ytkab0bp.slicebeam.events.EmbossSurfaceClickedEvent(
                Vec3d(bedHit.x, bedHit.y, bedZ),
                Vec3d(0.0, 0.0, 1.0),
                isBuildPlatePlacement = true,
            ),
        )
        return true
    }
}
return false
}
if (this.isInMeasureMode)
{
// Any model can be measured, also from one to another.
val targetObj = raycastObjectIndex(x, y)
if (targetObj != -1 && targetObj < glModels.size)
{
val glModel = glModels.get(targetObj)
glModel.raycaster.raycast(this, raycastHits, x, y)
val preciseHit = preciseSurfaceHit()
if (preciseHit != null)
{
val hitPoint = preciseHit.position
if (measurePointA == null)
{
measurePointA = hitPoint
}
else if (measurePointB == null)
{
measurePointB = hitPoint
}
else
{
measurePointA = hitPoint
measurePointB = null
}
SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.MeasurePointsChangedEvent(measurePointA, measurePointB))
return true
}
}
return false
}
if (tryAddCutConnector(x, y)) return true
val j = raycastObjectIndex(x, y)
if (isInFlattenMode && (j == selectedObject || j == -1))
{
var minPlane = -1
var minDistancePlane = Double.MAX_VALUE
var i = 0
val c = flattenPlanes.size
while (i < c)
{
val glModel = flattenPlanes.get(i)
glModel.raycaster.raycast(this, raycastHits, x, y)
var minDistanceRay = Double.MAX_VALUE
if (!raycastHits.isEmpty())
{
for (res in raycastHits)
{
val distance = res.position.distance(camera.position)
if (distance < minDistanceRay)
{
minDistanceRay = distance
}
}
}
if (minDistanceRay < minDistancePlane)
{
minDistancePlane = minDistanceRay
minPlane = i
}
i++
}
if (minPlane != -1)
{
return applyFlattenPlane(minPlane)
}
return false
}
val selection = ObjectTapSelectionPolicy.apply(selectedObject, selectedObjects, j)
val render = selection.changed
if (!render) return false
selectedObject = selection.primaryIndex
// A tap on another object replaces a multi-selection; empty space clears it.
 selectedObjects.clear()
selectedObjects.addAll(selection.selectedIndices)
if (render)
{
if (isInFlattenMode)
{
setInFlattenMode(false)
}
if (selectedObject == -1)
{
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
}
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
}
return render
}
/** Applies a picked flatten plane. Must run on the GL thread. */
fun applyFlattenPlane(planeIndex: Int): Boolean {
    val currentModel = model ?: return false
    if (!isInFlattenMode || selectedObject !in 0 until currentModel.objectsCount ||
        planeIndex !in flattenPlanes.indices
    ) return false

    currentModel.flattenRotate(selectedObject, flattenPlanes[planeIndex])
    currentModel.ensureOnBed(selectedObject)
    invalidateGlModel(selectedObject)
    flattenPlanes.forEach(GLModel::release)
    flattenPlanes.clear()
    selectedObject = -1
    selectedObjects.clear()
    SliceBeam.EVENT_BUS.fireEvent(ru.ytkab0bp.slicebeam.events.ModelGeometryChangedEvent())
    SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
    return true
}
fun hover(x:Float, y:Float):Boolean {
if (this.model == null || isViewerEnabled) return false
var render = false
var minDistance = Double.MAX_VALUE
var minModel:GLModel? = null
run({ var i = 0
val c = this.model!!.objectsCount
while (i < c)
{
if (i >= glModels.size) {
i++
continue
}
val glModel = glModels.get(i)
glModel.raycaster.raycast(this, raycastHits, x, y)
val hovered = !raycastHits.isEmpty()
if (hovered)
{
val distance = raycastHits.get(0).position.distance(camera.position)
if (distance < minDistance)
{
minDistance = distance
minModel = glModel
}
}
i++
} })
run({ var i = 0
val c = this.model!!.objectsCount
while (i < c)
{
if (i >= glModels.size) {
i++
continue
}
val glModel = glModels.get(i)
val hovered = minModel === glModel
if (glModel.isHovering && !hovered)
{
glModel.isHovering = false
render = true
}
else if (!glModel.isHovering && hovered)
{
glModel!!.isHovering = true
render = true
}
i++
} })
if (isInFlattenMode)
{
var minPlane = -1
var minDistancePlane = Double.MAX_VALUE
run({ var i = 0
val c = flattenPlanes.size
while (i < c)
{
val glModel = flattenPlanes.get(i)
glModel.raycaster.raycast(this, raycastHits, x, y)
var minDistanceRay = Double.MAX_VALUE
if (!raycastHits.isEmpty())
{
for (res in raycastHits)
{
val distance = res.position.distance(camera.position)
if (distance < minDistanceRay)
{
minDistanceRay = distance
}
}
}
if (minDistanceRay < minDistancePlane)
{
minDistancePlane = minDistanceRay
minPlane = i
}
i++
} })
if (minPlane != -1)
{
for (i in 0 until flattenPlanes.size)
{
flattenPlanes.get(i).isHovering = i == minPlane
}
render = true
}
else
{
for (i in 0 until flattenPlanes.size)
{
if (flattenPlanes.get(i).isHovering)
{
flattenPlanes.get(i).isHovering = false
render = true
}
}
}
}
return render
}
fun stopHover():Boolean {
if (this.model == null) return false
var render = false
var i = 0
val c = this.model!!.objectsCount
while (i < c)
{
if (i >= glModels.size) {
i++
continue
}
val glModel = glModels.get(i)
if (glModel.isHovering)
{
glModel.isHovering = false
render = true
}
i++
}
return render
}
fun setSelectionRotation(x:Double, y:Double, z:Double) {
selRotX = x
selRotY = y
selRotZ = z
}
fun setSelectionScale(x:Double, y:Double, z:Double) {
selScaleX = x
selScaleY = y
selScaleZ = z
}
fun setSelectionTranslation(x:Double, y:Double, z:Double) {
selX = x
selY = y
selZ = z
}
/** Commit a translation to every selected object (used for group drag-move). */
 fun translateSelectedObjects(dx:Double, dy:Double, dz:Double) {
if (this.model == null) return
for (idx in selectedObjects)
{
if (idx >= 0 && idx < this.model!!.objectsCount)
{
this.model!!.translate(idx, dx, dy, dz)
invalidateGlModel(idx)
}
}
selZ = 0.0
selY = selZ
selX = selY
}
/** Move the current selection so its combined footprint is centered on the bed. */
 fun centerSelectionOnBed() {
    centerSelectionOnBed(null)
}

/** Center the selection captured by a delayed UI action; returns stale-selection when it changed. */
internal fun centerSelectionOnBed(expectedSelection: ModelSelectionSnapshot?): Int {
if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
val activeModel = model ?: return 0
val activeBed = bed ?: return 0
if (!activeBed.isValid()) return 0
val indices = (expectedSelection?.selectedIndices?.toList() ?: selectedObjectIndices().toList())
    .filter { it in 0 until activeModel.objectsCount }
if (indices.isEmpty()) return 0
val bedMin = activeBed.getVolumeMin() ?: return 0
val bedMax = activeBed.getVolumeMax() ?: return 0
val bedCx = (bedMin.x + bedMax.x) / 2.0
val bedCy = (bedMin.y + bedMax.y) / 2.0
var minX = Double.POSITIVE_INFINITY
var minY = Double.POSITIVE_INFINITY
var maxX = Double.NEGATIVE_INFINITY
var maxY = Double.NEGATIVE_INFINITY
for (idx in indices)
{
activeModel.getBoundingBoxExact(idx, bbMin, bbMax)
minX = Math.min(minX, bbMin.x)
minY = Math.min(minY, bbMin.y)
maxX = Math.max(maxX, bbMax.x)
maxY = Math.max(maxY, bbMax.y)
}
if (minX > maxX) return 0
val dx = bedCx - (minX + maxX) / 2.0
val dy = bedCy - (minY + maxY) / 2.0
for (idx in indices)
{
activeModel.translate(idx, dx, dy, 0.0)
invalidateGlModel(idx)
}
selZ = 0.0
selY = selZ
selX = selY
return 1
}
/** Drops the complete selected group onto the printable bed using one shared Z translation. */
internal fun placeSelectedObjectsOnBed(expectedSelection: ModelSelectionSnapshot? = null): Int {
    if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
    val activeModel = model ?: return 0
    val activeBed = bed ?: return 0
    if (!activeBed.isValid() || selectedObjects.isEmpty()) return 0
    val indices = selectedObjectIndices().filter { it in 0 until activeModel.objectsCount }
    if (indices.isEmpty()) return 0
    val bounds = indices.map { index ->
        activeModel.getBoundingBoxExact(index, bbMin, bbMax)
        ObjectBounds3D(bbMin.x, bbMin.y, bbMin.z, bbMax.x, bbMax.y, bbMax.z)
    }
    val groupBounds = ObjectPlacement.enclosing(bounds) ?: return 0
    val bedMinZ = activeBed.getVolumeMin()?.z ?: return 0
    val delta = ObjectPlacement.ontoBed(groupBounds, bedMinZ) ?: return 0
    indices.forEach { index ->
        activeModel.translate(index, delta.x, delta.y, delta.z)
        invalidateGlModel(index)
    }
    selZ = 0.0
    selY = 0.0
    selX = 0.0
    return 1
}
/** Delete every selected object. Returns how many were removed. */
 internal fun deleteSelectedObjects(expectedSelection: ModelSelectionSnapshot? = null):Int {
if (expectedSelection != null && !isSelectionSnapshotCurrent(expectedSelection)) return MODEL_EDIT_STALE_SELECTION
if (this.model == null || selectedObjects.isEmpty()) return 0
val indices = ArrayList<Int>(selectedObjects)
Collections.sort(indices, Collections.reverseOrder())
var removed = 0
for (idx in indices)
{
if (this.model == null) break
if (idx >= 0 && idx < this.model!!.objectsCount)
{
this.model!!.deleteObject(idx)
if (glModels.size > idx) glModels.removeAt(idx).release()
removed++
}
}
selectedObjects.clear()
selectedObject = -1
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
if (this.model != null && this.model!!.objectsCount == 0)
{
this.model!!.release()
model = null
}
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
return removed
}
/** Remove every object from the bed. Returns how many were removed. */
 internal fun deleteAllObjects(expectedModel: ModelSelectionSnapshot? = null):Int {
if (expectedModel != null && !isSelectionSnapshotCurrent(expectedModel)) return MODEL_EDIT_STALE_SELECTION
if (this.model == null) return 0
val removed = this.model!!.objectsCount
for (i in 0 until glModels.size) glModels.get(i).release()
glModels.clear()
this.model!!.release()
model = null
selectedObjects.clear()
selectedObject = -1
selZ = 0.0
selY = selZ
selX = selY
selRotZ = 0.0
selRotY = selRotZ
selRotX = selRotY
selScaleZ = 1.0
selScaleY = selScaleZ
selScaleX = selScaleY
if (isInFlattenMode) setInFlattenMode(false)
SliceBeam.EVENT_BUS.fireEvent(SelectedObjectChangedEvent())
SliceBeam.EVENT_BUS.fireEvent(ObjectsListChangedEvent())
return removed
}
private fun configureBed() {
try
{
lastConfigUid = SliceBeam.CONFIG_UID
SliceBeam.genCurrentConfig()
bed!!.configure(SliceBeam.getCurrentConfigFile())
bedConfigurationFailed = !bed!!.isValid()
glView?.postInvalidate()
}
catch (e:Exception) {
Log.e("GLRenderer", "Failed to update config", e)
bedConfigurationFailed = true
glView?.postInvalidate()
}
}
fun refreshThemeColors() {
cachedAccentColor = ThemesRepo.getColor(android.R.attr.colorAccent)
cachedHoverColor = ThemesRepo.getColor(R.attr.modelHoverColor)
cachedBgTop = ThemesRepo.getColor(R.attr.backgroundColorTop)
cachedBgBottom = ThemesRepo.getColor(R.attr.backgroundColorBottom)
}
private fun onCreate() {
bedConfigurationFailed = false
bed = Bed3D()
configureBed()
refreshThemeColors()
backgroundModel = GLModel()
backgroundModel!!.initBackgroundTriangles()
shadersManager = GLShadersManager()
if (!bed!!.isValid()) return
if (cameraIsDirty)
{
val min = bed!!.getVolumeMin()
val max = bed!!.getVolumeMax()
val center = min!!.center(max!!)
camera.origin.set(center)
camera.origin.z = 0.0
camera.position.x = center.x - center.z * 2
camera.position.y = center.y - center.z * 2
camera.position.z = min!!.z + Math.sqrt(center.z * center.z * 8)
cameraIsDirty = false
}
if (isViewerEnabled)
{
initViewer()
}
}
fun onDestroy() {
endPaintInternal(false)
clearAllCommittedOverlays()
clearAllCutConnectorPreviews()
if (shadersManager != null)
{
shadersManager!!.clearShaders()
shadersManager = null
}
if (backgroundModel != null)
{
backgroundModel!!.release()
backgroundModel = null
}
if (selectionModel != null)
{
selectionModel!!.release()
selectionModel = null
}
if (primeTowerModel != null)
{
primeTowerModel!!.release()
primeTowerModel = null
}
if (bed != null)
{
bed!!.release()
bed = null
}
if (viewer != null)
{
viewer!!.release()
viewer = null
}
if (measurePointModel != null)
{
measurePointModel!!.release()
measurePointModel = null
}
for (i in 0 until glModels.size)
{
glModels.get(i).release()
}
glModels.clear()
isInFlattenMode = false
for (i in 0 until flattenPlanes.size)
{
flattenPlanes.get(i).release()
}
flattenPlanes.clear()
if (cutPlaneVBO != -1)
{
glDeleteBuffers(1, intArrayOf(cutPlaneVBO), 0)
cutPlaneVBO = -1
}
if (cutPlaneVAO != -1)
{
glDeleteVertexArrays(1, intArrayOf(cutPlaneVAO), 0)
cutPlaneVAO = -1
}
if (cutConnectorsVBO != -1)
{
glDeleteBuffers(1, intArrayOf(cutConnectorsVBO), 0)
cutConnectorsVBO = -1
}
if (cutConnectorsVAO != -1)
{
glDeleteVertexArrays(1, intArrayOf(cutConnectorsVAO), 0)
cutConnectorsVAO = -1
}
}
companion object {
private val FOV = 60f
private val NEAR_PLANE = 10f
private val FAR_PLANE = 1000f
// --- Multi-color painting ---
 @JvmField
 val PAINT_TOOL_BRUSH = 0
@JvmField
val PAINT_TOOL_BUCKET = 1
@JvmField
val PAINT_TOOL_HEIGHT = 2
private fun parseDouble(value:String, fallback:Double):Double {
if (value == null) return fallback
try
{
return java.lang.Double.parseDouble(value.trim())
}
catch (e:Exception) {
return fallback
}
}
private fun formatDouble(value:Double):String {
if (Math.abs(value - Math.rint(value)) < 0.0001) return java.lang.String.valueOf((Math.rint(value)).toInt())
return Regex("\\.$").replace(Regex("0+$").replace(String.format(java.util.Locale.US, "%.3f", value), ""), "")
}
private fun vectorValue(value:String, index:Int, fallback:Double):String {
if (value == null || value.trim().isEmpty()) return formatDouble(fallback)
val parts = value.split("[,;]")
val i = Math.max(0, Math.min(index, parts.size - 1))
return parts[i].trim()
}
private fun vectorWithValue(value: String?, index: Int, replacement: Double): String {
    val parts = value?.takeIf { it.isNotBlank() }?.split(Regex("[,;]")) ?: emptyList()
    val count = maxOf(index + 1, parts.size, 1)
    val values = MutableList(count) { i ->
        parts.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }
            ?: parts.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "15"
    }
    values[index] = formatDouble(replacement)
    return values.joinToString(",")
}

@JvmField
val PAINT_MODE_COLOR = 0
@JvmField
val PAINT_MODE_SUPPORT = 1
@JvmField
val PAINT_MODE_SEAM = 2
@JvmField
val PAINT_MODE_FUZZY = 3
// Distinct color for a painted filament the local palette has no slot for. Spreads hues by
 // the golden angle so adjacent filament indices stay visually separable.
 private fun fallbackFilamentColor(index:Int):Int {
val hue = (index * 137.508f) % 360f
return Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.95f))
}
}
}
