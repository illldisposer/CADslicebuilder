package ru.ytkab0bp.slicebeam.components.bed_menu

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import ru.ytkab0bp.eventbus.EventHandler
import ru.ytkab0bp.slicebeam.BeamServerData
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.launchAppActivityResult
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.SetupActivity
import ru.ytkab0bp.slicebeam.SliceBeam
import ru.ytkab0bp.slicebeam.cloud.CloudController
import ru.ytkab0bp.slicebeam.components.GeneratorWorkspaceDialog
import ru.ytkab0bp.slicebeam.events.CloudFeaturesUpdatedEvent
import ru.ytkab0bp.slicebeam.events.CloudModelsRemainingCountUpdatedEvent
import ru.ytkab0bp.slicebeam.events.FlattenModeResetEvent
import ru.ytkab0bp.slicebeam.events.NeedDismissSnackbarEvent
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent
import ru.ytkab0bp.slicebeam.events.SelectedObjectChangedEvent
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.slic3r.Model
import ru.ytkab0bp.slicebeam.utils.Prefs
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.view.GLView
import ru.ytkab0bp.slicebeam.view.SnackbarsLayout
import ru.ytkab0bp.slicebeam.components.CableClipGenerator
import ru.ytkab0bp.slicebeam.components.CableGrommetGenerator
import ru.ytkab0bp.slicebeam.components.FastenerGenerator
import ru.ytkab0bp.slicebeam.components.ImageToStlConverter
import ru.ytkab0bp.slicebeam.components.KromacutEditorMenu
import ru.ytkab0bp.slicebeam.components.ModelLibraryRoute
import ru.ytkab0bp.slicebeam.components.PhoneStandGenerator
import ru.ytkab0bp.slicebeam.components.PlantLabelSetGenerator
import ru.ytkab0bp.slicebeam.components.PlanterPotGenerator
import ru.ytkab0bp.slicebeam.components.PowerStripTrayGenerator
import ru.ytkab0bp.slicebeam.components.TextTagGenerator
import ru.ytkab0bp.slicebeam.components.UtilityBoxGenerator
import ru.ytkab0bp.slicebeam.components.WallToolHolderGenerator
import ru.ytkab0bp.slicebeam.printer.Cc2Explorer
import ru.ytkab0bp.slicebeam.printer.Cc2Monitor
import ru.ytkab0bp.slicebeam.ui.LocalBeamLayoutFontScale
import ru.ytkab0bp.slicebeam.ui.workspace.StepBigTile
import ru.ytkab0bp.slicebeam.ui.workspace.StepPanel
import ru.ytkab0bp.slicebeam.ui.workspace.StepTitle
import ru.ytkab0bp.slicebeam.ui.workspace.StepTool
import ru.ytkab0bp.slicebeam.ui.workspace.StepToolGrid
import ru.ytkab0bp.slicebeam.utils.tr
import java.io.File
import java.io.IOException

internal fun aiGenerationQuotaProgress(total: Int, generated: Int): Float =
    if (total <= 0) 0f else ((total - generated).toFloat() / total).coerceIn(0f, 1f)

/** Step 1: every way to get a model onto the plate. */
class ModelStepMenu : ListBedMenu() {
    private enum class Page { HOME, FILES, CREATE, IMAGE }

    private var page by mutableStateOf(Page.HOME)
    private var hasObjects by mutableStateOf(false)

    @Composable
    override fun WorkspaceContent(portrait: Boolean) {
        val bed = fragment ?: return
        LaunchedEffect(this, bed) { refresh() }
        StepPanel {
            when (page) {
                Page.HOME -> {
                    StepTitle(tr("Woher kommt das Modell?"))
                    val narrow = !portrait || LocalBeamLayoutFontScale.current >= 1.5f
                    val tiles = listOf<@Composable (Modifier) -> Unit>(
                        { StepBigTile(tr("Dateien"), tr("Laden, sichern, letzte Projekte"), R.drawable.step_files, it) { page = Page.FILES } },
                        { StepBigTile(tr("Online suchen"), tr("MakerWorld und mehr"), R.drawable.step_online, it) {
                            bed.showWorkspaceComposeTool(ModelLibraryRoute())
                        } },
                        { StepBigTile(tr("Selbst erstellen"), tr("Formen, Text, Schrauben"), R.drawable.step_model, it) { page = Page.CREATE } },
                        { StepBigTile(tr("Aus einem Bild"), tr("Lithophanie, KromaCut"), R.drawable.step_image, it) { page = Page.IMAGE } },
                    )
                    tiles.chunked(if (narrow) 1 else 2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { tile -> tile(Modifier.weight(1f)) }
                        }
                    }
                }
                Page.FILES -> ToolPage(tr("Dateien"), fileTools(bed))
                Page.CREATE -> ToolPage(tr("Selbst erstellen"), createTools(bed))
                Page.IMAGE -> ToolPage(tr("Aus einem Bild"), imageTools(bed))
            }
        }
    }

    @Composable
    private fun ToolPage(title: String, tools: List<StepTool>) {
        StepTitle(title, onBack = { page = Page.HOME })
        StepToolGrid(tools)
    }

    private fun fileTools(bed: BedFragment): List<StepTool> = listOfNotNull(
        StepTool(tr("Modell laden"), R.drawable.step_plus) { openModel() },
        // The explorer needs the address of a Centauri Carbon 2.
        StepTool(tr("Handy und Drucker"), R.drawable.step_files) { Cc2Explorer.show(it.context) }.takeIf { Cc2Monitor.configured },
        StepTool(tr("Letzte Projekte"), R.drawable.step_recent) { ru.ytkab0bp.slicebeam.utils.ProjectHistory.showDialog(bed) },
        StepTool(tr("Als 3MF sichern"), R.drawable.step_save, enabled = hasObjects) { export3mf(bed, it) },
    )

    private fun createTools(bed: BedFragment): List<StepTool> {
        fun generator(label: String, icon: Int, titleRes: Int, show: (MainActivity, BedFragment) -> Unit) =
            StepTool(label, icon, description = bed.getContext()?.getString(titleRes) ?: label) {
                (bed.getContext() as? MainActivity)?.let { activity -> show(activity, bed) }
            }
        return listOfNotNull(
            StepTool(tr("Grundkörper"), R.drawable.step_model) { showPrimitiveShapeDialog(bed) },
            StepTool(tr("3D-Text"), R.drawable.step_label, enabled = hasObjects) { bed.enterEmbossMode(standaloneText = true) },
            generator(tr("Schrauben"), R.drawable.step_bolt, R.string.FastenerTitle, FastenerGenerator::show),
            generator(tr("Schild, Anhänger"), R.drawable.step_tag, R.string.TextTagMenu, TextTagGenerator::show),
            generator(tr("Box mit Deckel"), R.drawable.step_box, R.string.UtilityBoxMenu, UtilityBoxGenerator::show),
            generator(tr("Kabelclip"), R.drawable.step_clip, R.string.CableClipMenu, CableClipGenerator::show),
            generator(tr("Kabelloch"), R.drawable.step_ring, R.string.CableGrommetMenu, CableGrommetGenerator::show),
            generator(tr("Wandhalter"), R.drawable.step_holder, R.string.WallToolHolderMenu, WallToolHolderGenerator::show),
            generator(tr("Blumentopf"), R.drawable.step_pot, R.string.PlanterMenu, PlanterPotGenerator::show),
            generator(tr("Pflanzschild"), R.drawable.step_plant, R.string.PlantTagsMenu, PlantLabelSetGenerator::show),
            generator(tr("Handyständer"), R.drawable.step_phone, R.string.PhoneStandMenu, PhoneStandGenerator::show),
            generator(tr("Steckerleiste"), R.drawable.step_socket, R.string.PowerStripMenu, PowerStripTrayGenerator::show),
        )
    }

    private fun imageTools(bed: BedFragment): List<StepTool> = listOfNotNull(
        StepTool(tr("Bild in 3D"), R.drawable.step_image) { (bed.getContext() as? MainActivity)?.let { ImageToStlConverter.pickImage(it, bed) } },
        StepTool(tr("Lithophanie"), R.drawable.step_light_view) { (bed.getContext() as? MainActivity)?.let(ImageToStlConverter::pickLithophane) },
        StepTool("KromaCut", R.drawable.step_layers) { bed.showWorkspaceComposeTool(KromacutEditorMenu()) },
        StepTool(tr("Modell aus Foto"), R.drawable.step_photo) { openAiGenerator(bed, it) }
            .takeIf { BeamServerData.isBoostyAvailable() && CloudController.needShowAIGenerator() },
    )

    private fun refresh() {
        hasObjects = fragment?.hasModel == true
    }

    private fun openModel() {
        val bed = fragment ?: return
        val glView = bed.glView ?: return
        openModelWhenBedReady(bed, glView, 0)
    }

    /** The workspace can become visible a moment before GLRenderer finishes creating its bed. */
    private fun openModelWhenBedReady(bed: BedFragment, glView: GLView, attempt: Int) {
        glView.queueEvent {
            val rendererBed = glView.renderer.bed
            val bedIsValid = rendererBed?.isValid() == true
            ViewUtils.postOnMainThread {
                if (fragment !== bed || bed.glView !== glView) return@postOnMainThread
                if (!bedIsValid && attempt < OPEN_MODEL_BED_READY_RETRIES) {
                    ViewUtils.postOnMainThread(
                        { openModelWhenBedReady(bed, glView, attempt + 1) },
                        OPEN_MODEL_BED_READY_RETRY_DELAY_MS,
                    )
                    return@postOnMainThread
                }
                val activity = bed.getContext() as? Activity ?: return@postOnMainThread
                if (!bedIsValid) {
                    Toast.makeText(activity, R.string.BedConfigurationError, Toast.LENGTH_SHORT).show()
                    return@postOnMainThread
                }
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                activity.launchAppActivityResult(intent, MainActivity.REQUEST_CODE_OPEN_FILE)
            }
        }
    }

    private companion object {
        const val OPEN_MODEL_BED_READY_RETRIES = 50
        const val OPEN_MODEL_BED_READY_RETRY_DELAY_MS = 100L
    }

    private fun openAiGenerator(bed: BedFragment, view: View) {
        if (Prefs.getCloudAPIToken() == null ||
            (CloudController.getUserInfo() != null && CloudController.getMaxGeneratedModels() == 0)
        ) {
            view.context.startActivity(
                Intent(view.context, SetupActivity::class.java)
                    .putExtra(SetupActivity.EXTRA_CLOUD_PROFILE, true),
            )
            return
        }
        if (CloudController.getUserInfo() == null) {
            SliceBeam.EVENT_BUS.fireEvent(
                NeedSnackbarEvent(
                    SnackbarsLayout.Type.LOADING,
                    R.string.MenuFileAIGeneratorPleaseWaitSetup,
                ).tag(CloudController.USER_INFO_AI_GEN_TAG),
            )
            ViewUtils.postOnMainThread({
                if (CloudController.getUserInfo() == null) {
                    SliceBeam.EVENT_BUS.fireEvent(
                        NeedDismissSnackbarEvent(CloudController.USER_INFO_AI_GEN_TAG),
                    )
                    SliceBeam.EVENT_BUS.fireEvent(
                        NeedSnackbarEvent(
                            SnackbarsLayout.Type.ERROR,
                            R.string.MenuFileAIGeneratorErrorNotLoadedUserAccount,
                        ),
                    )
                } else {
                    showAIGeneratorWorkspace(bed)
                }
            }, 2500)
            return
        }
        showAIGeneratorWorkspace(bed)
    }

    private fun export3mf(bed: BedFragment, view: View) {
        val launchExport = {
            val activity = bed.getContext() as? Activity
            if (activity != null) {
                val isMultiPlate = bed.plateCount > 1
                val fileName = if (isMultiPlate) {
                    "CADslicebuilder_plate_${bed.currentPlateIndex + 1}.3mf"
                } else {
                    "CADslicebuilder_project.3mf"
                }
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type = "application/3mf"
                    putExtra(Intent.EXTRA_TITLE, fileName)
                }
                activity.launchAppActivityResult(intent, MainActivity.REQUEST_CODE_EXPORT_3MF)
            }
        }
        if (bed.plateCount > 1) {
            bed.showWorkspaceMessageDialog(
                title = view.context.getString(R.string.Project3mfExportActivePlateTitle),
                message = view.context.getString(
                    R.string.Project3mfExportActivePlateMessage,
                    bed.currentPlateIndex + 1,
                    bed.plateCount,
                ),
                confirmLabel = view.context.getString(R.string.Project3mfExportActivePlateConfirm),
                dismissLabel = view.context.getString(android.R.string.cancel),
                onConfirm = launchExport,
            )
        } else {
            launchExport()
        }
    }

    @EventHandler(runOnMainThread = true)
    fun onObjectsChanged(event: ObjectsListChangedEvent) = refresh()

    @EventHandler(runOnMainThread = true)
    fun onFeaturesUpdated(event: CloudFeaturesUpdatedEvent) = refresh()
}

/** Opens the optional cloud model generator through the exclusive workspace panel. */
internal fun showAIGeneratorWorkspace(bed: BedFragment) {
    val context = bed.getContext() ?: return
    val activity = context as? MainActivity ?: return
    bed.showWorkspaceComposeDialog { dismiss ->
        GeneratorWorkspaceDialog(R.string.MenuFileAIGenerator, onDismiss = dismiss) {
            val quota = remember(context) { AIGeneratorQuotaState(context) }
            DisposableEffect(quota) {
                quota.register()
                onDispose { quota.unregister() }
            }
            AIGeneratorMenuContent(
                remainingLabel = quota.remainingLabel,
                quotaProgress = quota.progress,
                onCamera = { openAIGeneratorCamera(context, activity, dismiss) },
                onGallery = { openAIGeneratorGallery(activity, dismiss) },
            )
        }
    }
}

class AIGeneratorQuotaState(private val context: Context) {
    var remainingLabel by mutableStateOf("")
        private set
    var progress by mutableStateOf(0f)
        private set

    fun register() {
        SliceBeam.EVENT_BUS.registerListener(this)
        refresh()
    }

    fun unregister() {
        SliceBeam.EVENT_BUS.unregisterListener(this)
    }

    @EventHandler(runOnMainThread = true)
    fun onFeaturedUpdated(event: CloudFeaturesUpdatedEvent) = refresh()

    @EventHandler(runOnMainThread = true)
    fun onRemainingUpdated(event: CloudModelsRemainingCountUpdatedEvent) = refresh()

    private fun refresh() {
        val total = CloudController.getMaxGeneratedModels()
        val generated = CloudController.getGeneratedModels()
        remainingLabel = context.resources.getQuantityString(
            R.plurals.MenuFileAIGeneratorRemaining,
            total,
            (total - generated).coerceAtLeast(0),
            total,
        )
        progress = aiGenerationQuotaProgress(total, generated)
    }
}

private fun canStartAIGeneration(): Boolean {
    if (CloudController.getGeneratedModels() >= CloudController.getMaxGeneratedModels()) {
        SliceBeam.EVENT_BUS.fireEvent(
            NeedSnackbarEvent(SnackbarsLayout.Type.ERROR, R.string.MenuFileAIGeneratorNoGenerationsLeft),
        )
        return false
    }
    if (MainActivity.IS_GENERATING_AI_MODEL) {
        SliceBeam.EVENT_BUS.fireEvent(
            NeedSnackbarEvent(SnackbarsLayout.Type.WARNING, R.string.MenuFileAIGeneratorAlreadyGenerating),
        )
        return false
    }
    return true
}

private fun openAIGeneratorCamera(context: Context, activity: MainActivity, dismiss: () -> Unit) {
    if (!canStartAIGeneration()) return
    try {
        val photo = File.createTempFile("ai_capture", ".jpg")
        MainActivity.aiTempFile = photo
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(
                MediaStore.EXTRA_OUTPUT,
                FileProvider.getUriForFile(
                    context,
                    "${BuildConfig.APPLICATION_ID}.slicermore.files",
                    photo,
                ),
            )
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        dismiss()
        activity.launchAppActivityResult(intent, MainActivity.REQUEST_CODE_AI_GENERATOR_TAKE_PHOTO)
    } catch (error: IOException) {
        android.util.Log.e("FileMenu", "Could not prepare a camera image for model generation", error)
        SliceBeam.EVENT_BUS.fireEvent(
            NeedSnackbarEvent(SnackbarsLayout.Type.ERROR, R.string.MenuFileOpenFileFailed),
        )
    }
}

private fun openAIGeneratorGallery(activity: MainActivity, dismiss: () -> Unit) {
    if (!canStartAIGeneration()) return
    val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
    dismiss()
    activity.launchAppActivityResult(
        Intent.createChooser(intent, ""),
        MainActivity.REQUEST_CODE_AI_GENERATOR_CHOOSE_PHOTO,
    )
}

@Composable
private fun AIGeneratorMenuContent(
    remainingLabel: String,
    quotaProgress: Float,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AIGeneratorActionRow(
            icon = R.drawable.camera_outline_28,
            title = stringResource(R.string.MenuFileAIGeneratorFromCamera),
            testTag = "ai-generator-camera",
            onClick = onCamera,
        )
        AIGeneratorActionRow(
            icon = R.drawable.picture_outline_28,
            title = stringResource(R.string.MenuFileAIGeneratorFromGallery),
            testTag = "ai-generator-gallery",
            onClick = onGallery,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = remainingLabel,
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(
                progress = { quotaProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
private fun AIGeneratorActionRow(icon: Int, title: String, testTag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(shape).testTag(testTag)
            .clickable(role = Role.Button, onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(icon),
                contentDescription = null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
