package ru.ytkab0bp.slicebeam.ui.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.navigation.MobileNavigationPolicy
import ru.ytkab0bp.slicebeam.utils.tr

/** Opens the screens that are not a step: print settings, printer and app. */
@Composable
internal fun WorkspaceMenuButton(onOpen: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        StepHeaderButton(R.drawable.step_menu, tr("Menü"), "workspace-menu-button") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                Triple(tr("Druckeinstellungen"), R.drawable.step_adjust, MobileNavigationPolicy.PRINT_SLOT),
                Triple(tr("Drucker"), R.drawable.step_print, MobileNavigationPolicy.PRINTER_SLOT),
                Triple(tr("App"), R.drawable.settings_outline_28, MobileNavigationPolicy.APP_SLOT),
            ).forEach { (label, icon, slot) ->
                DropdownMenuItem(
                    text = { Text(label, fontSize = 16.sp) },
                    leadingIcon = { Icon(painterResource(icon), null, Modifier.size(22.dp)) },
                    onClick = { open = false; onOpen(slot) },
                    modifier = Modifier.testTag("workspace-menu-$slot"),
                )
            }
        }
    }
}

@Composable
internal fun WorkspaceHistoryButtons(showRedo: Boolean, onUndo: () -> Unit, onRedo: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StepHeaderButton(R.drawable.step_undo, tr("Rückgängig"), "workspace-undo", onUndo)
        if (showRedo) StepHeaderButton(R.drawable.step_redo, tr("Wiederholen"), "workspace-redo", onRedo)
    }
}
