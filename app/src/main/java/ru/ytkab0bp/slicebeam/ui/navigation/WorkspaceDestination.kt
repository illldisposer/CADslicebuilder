package ru.ytkab0bp.slicebeam.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import ru.ytkab0bp.slicebeam.R

/** The five steps from a model to a print, in order, and the camera route behind the view cube. */
internal enum class WorkspaceDestination(
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
) {
    PROJECT(R.string.StepModel, R.drawable.step_model),
    FILAMENT(R.string.StepFilament, R.drawable.step_filament),
    EDIT(R.string.StepEdit, R.drawable.step_adjust),
    SLICE(R.string.StepSlice, R.drawable.step_slice),
    PRINTER(R.string.StepPrint, R.drawable.step_print),
    CAMERA(R.string.MenuCamera, R.drawable.camera_outline_28),
    ;

    companion object {
        /** Camera presets stay on the view cube; projection and gesture settings live under App. */
        val visibleNavigationDestinations: List<WorkspaceDestination> = values().filter { it != CAMERA }
    }
}
