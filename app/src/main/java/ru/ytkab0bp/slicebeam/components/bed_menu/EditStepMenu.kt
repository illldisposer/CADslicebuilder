package ru.ytkab0bp.slicebeam.components.bed_menu

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import ru.ytkab0bp.eventbus.EventHandler
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.events.FlattenModeResetEvent
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent
import ru.ytkab0bp.slicebeam.events.SelectedObjectChangedEvent
import ru.ytkab0bp.slicebeam.ui.workspace.StepPanel
import ru.ytkab0bp.slicebeam.ui.workspace.StepTabs
import ru.ytkab0bp.slicebeam.ui.workspace.StepTool
import ru.ytkab0bp.slicebeam.ui.workspace.StepToolGrid
import ru.ytkab0bp.slicebeam.utils.tr

/** Where each editing tool is found. Every tool has exactly one place. */
internal object EditToolGroups {
    class Entry(val titleRes: Int, val label: String, @DrawableRes val icon: Int)
    class Group(val name: String, val entries: List<Entry>)

    /** With a selection the first title works on it, without one the second works on the whole plate. */
    val alternatives = mapOf(R.string.ModelMenuAutoOrientSelected to R.string.ModelMenuOrientAll)

    /** Shown elsewhere: undo and redo in the header, standalone text under "Modell". */
    val elsewhere = setOf(R.string.ModelUndo, R.string.ModelRedo, R.string.TextModelCreateSeparate)

    fun groups(): List<Group> = listOf(
        Group(tr("Platzieren"), listOf(
            Entry(R.string.MenuToolbarMove, tr("Verschieben"), R.drawable.step_move),
            Entry(R.string.MenuToolbarRotate, tr("Drehen"), R.drawable.step_rotate),
            Entry(R.string.MenuTransformScale, tr("Skalieren"), R.drawable.step_scale),
            Entry(R.string.ModelMenuFlatten, tr("Auf Fläche legen"), R.drawable.step_lay_flat),
            Entry(R.string.ModelMenuAutoOrientSelected, tr("Beste Lage"), R.drawable.step_auto_orient),
            Entry(R.string.ModelMenuCenterOnBed, tr("Zentrieren"), R.drawable.step_center),
            Entry(R.string.ModelMenuPlaceGroupOnBed, tr("Auf Platte ablegen"), R.drawable.step_on_plate),
            Entry(R.string.ModelMenuArrange, tr("Alle anordnen"), R.drawable.step_arrange),
            Entry(R.string.ModelMenuPlaceOnObject, tr("Auf ein Objekt"), R.drawable.step_on_object),
            Entry(R.string.ModelMenuPlaceOnSurface, tr("An eine Fläche"), R.drawable.step_on_face),
            Entry(R.string.ModelMenuAlignSelected, tr("Ausrichten"), R.drawable.step_align),
            Entry(R.string.ModelMenuDistributeSelected, tr("Verteilen"), R.drawable.step_distribute),
        )),
        Group(tr("Formen"), listOf(
            Entry(R.string.MenuTransformCut, tr("Schneiden"), R.drawable.step_cut),
            Entry(R.string.ModelMenuDrill, tr("Bohrung"), R.drawable.step_drill),
            Entry(R.string.ModelMenuBoolean, tr("Boolesch"), R.drawable.step_boolean),
            Entry(R.string.MenuToolbarEmboss, tr("Beschriften"), R.drawable.step_label),
            Entry(R.string.ModelSimplify, tr("Vereinfachen"), R.drawable.step_simplify),
            Entry(R.string.ModelMenuSplit, tr("Trennen"), R.drawable.step_split),
            Entry(R.string.ModelMenuCombineSelected, tr("Verbinden"), R.drawable.step_combine),
            Entry(R.string.ModelMenuSolidify, tr("Massiv machen"), R.drawable.step_solid),
        )),
        Group(tr("Bemalen"), listOf(
            Entry(R.string.MenuToolbarColorPaint, tr("Farbe"), R.drawable.step_color),
            Entry(R.string.MenuToolbarFuzzyPaint, tr("Textur"), R.drawable.step_texture),
            Entry(R.string.MenuToolbarSupportPaint, tr("Stützen"), R.drawable.step_support),
            Entry(R.string.MenuToolbarSeamPaint, tr("Naht"), R.drawable.step_seam),
            Entry(R.string.MenuToolbarVariableLayerHeight, tr("Schichthöhe"), R.drawable.step_layer_height),
        )),
        Group(tr("Objekte"), listOf(
            Entry(R.string.WorkspaceObjects, tr("Objektliste"), R.drawable.step_objects),
            Entry(R.string.ModelMenuSelectAll, tr("Alle wählen"), R.drawable.step_select_all),
            Entry(R.string.ModelMenuDuplicate, tr("Duplizieren"), R.drawable.step_duplicate),
            Entry(R.string.ModelMenuMoveToPlate, tr("Andere Platte"), R.drawable.step_other_plate),
            Entry(R.string.ModelMenuDeleteSelected, tr("Löschen"), R.drawable.step_delete),
            Entry(R.string.ModelMenuDeleteAll, tr("Alle löschen"), R.drawable.step_delete),
            Entry(R.string.ModelMenuFillBed, tr("Platte füllen"), R.drawable.step_fill_plate),
            Entry(R.string.MenuToolbarMeasure, tr("Messen"), R.drawable.step_measure),
            Entry(R.string.ModelContextResetRotation, tr("Drehung zurück"), R.drawable.step_reset),
            Entry(R.string.ModelContextResetScale, tr("Größe zurück"), R.drawable.step_reset),
            Entry(R.string.ModelMenuAiCommand, tr("Cadi fragen"), R.drawable.step_cadi),
        )),
    )
}

/** Step 3: all tools for the model, sorted into four groups. */
class EditStepMenu : ListBedMenu() {
    private var actions by mutableStateOf<Map<Int, BedComposeMenuAction>>(emptyMap())
    private var group by mutableIntStateOf(0)
    private var modelItems: ModelMenuItems? = null
    private var transformItems: TransformMenuItems? = null

    @Composable
    override fun WorkspaceContent(portrait: Boolean) {
        val bed = fragment ?: return
        val models = remember(this, bed) { ModelMenuItems(bed, ::refresh) }
        val transforms = remember(this, bed) { createTransformMenuItems(bed, ::refresh) }
        LaunchedEffect(models, transforms) {
            modelItems = models
            transformItems = transforms
            invalidate()
        }
        val groups = EditToolGroups.groups()
        val tools = groups[group].entries.mapNotNull { entry ->
            val action = actions[entry.titleRes]?.takeIf { it.enabled }
                ?: EditToolGroups.alternatives[entry.titleRes]?.let(actions::get)
                ?: actions[entry.titleRes] ?: return@mapNotNull null
            StepTool(entry.label, entry.icon, action.enabled, action.selected, stringResource(action.titleRes), action.onClick)
        }
        StepPanel {
            StepTabs(groups.map { it.name }, group) { group = it }
            StepToolGrid(tools)
        }
    }

    @EventHandler(runOnMainThread = true)
    fun onObjectsChanged(event: ObjectsListChangedEvent) {
        modelItems?.resetFlattenMode()
        invalidate()
    }

    @EventHandler(runOnMainThread = true)
    fun onSelectionChanged(event: SelectedObjectChangedEvent) {
        modelItems?.resetFlattenMode()
        invalidate()
    }

    @EventHandler(runOnMainThread = true)
    fun onFlattenModeReset(event: FlattenModeResetEvent) {
        modelItems?.resetFlattenMode()
        refresh()
    }

    private fun invalidate() {
        modelItems?.invalidateSelectionState()
        transformItems?.invalidateSelectionState()
        refresh()
    }

    private fun refresh() {
        actions = (modelItems?.createItems().orEmpty() + transformItems?.createItems().orEmpty()).associateBy { it.titleRes }
    }
}
