package ru.ytkab0bp.slicebeam.ui.navigation

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.ui.FittingText
import ru.ytkab0bp.slicebeam.ui.OrkanUiTokens

data class WorkspaceNavigationItem(
    val slot: Int,
    val label: String,
    @DrawableRes val icon: Int,
    val accessibilityLabel: String,
    val compactLabel: String? = null,
)

/** Compact destinations keep their labels and full touch areas in both window shapes. */
@Composable
fun AdaptiveWorkspaceNavigation(
    modifier: Modifier = Modifier,
    items: List<WorkspaceNavigationItem>,
    selectedSlot: Int,
    isBottomNavigation: Boolean,
    toolsExpanded: Boolean = true,
    panelOpenDescription: String = "Tools open",
    panelClosedDescription: String = "Tools closed",
    announcePanelState: Boolean = false,
    /** Draws a filament strand over the bar that ends at the selected step. */
    strandColor: Int? = null,
    railTestTag: String? = null,
    onSelected: (Int) -> Unit,
) {
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
        if (isBottomNavigation) {
            val strandTrack = MaterialTheme.colorScheme.outlineVariant
            Row(Modifier.fillMaxWidth().fillMaxHeight().then(if (strandColor == null) Modifier else
                Modifier.drawBehind {
                    val y = 7.dp.toPx()
                    val width = 4.dp.toPx()
                    val step = items.indexOfFirst { it.slot == selectedSlot }.coerceAtLeast(0)
                    val end = size.width / items.size * (step + 0.5f)
                    drawLine(strandTrack, Offset(0f, y), Offset(size.width, y), width)
                    drawLine(Color(strandColor), Offset(0f, y), Offset(end, y), width)
                    drawCircle(Color(strandColor), 7.dp.toPx(), Offset(end, y))
                }.padding(top = 12.dp)).selectableGroup()) {
                items.forEach { item ->
                    Destination(item, item.slot == selectedSlot, Modifier.weight(1f).fillMaxHeight(), onSelected,
                        bottomLabel = item.compactLabel ?: item.label,
                        panelOpen = toolsExpanded, panelOpenDescription = panelOpenDescription,
                        panelClosedDescription = panelClosedDescription, announcePanelState = announcePanelState,
                        filled = strandColor == null)
                }
            }
        } else {
            val railScrollState = rememberScrollState()
            Box(
                Modifier.width(AdaptiveNavigationPolicy.navigationRailWidthDp(ru.ytkab0bp.slicebeam.ui.LocalBeamLayoutFontScale.current).dp)
                    .heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp)
                    .fillMaxHeight(),
            ) {
                Column(
                    Modifier.fillMaxSize()
                        .then(railTestTag?.let { Modifier.testTag(it) } ?: Modifier)
                        .padding(
                            top = if (railScrollState.canScrollBackward) 34.dp else 0.dp,
                            bottom = if (railScrollState.maxValue > 0) 34.dp else 0.dp,
                        )
                        .verticalScroll(railScrollState)
                        .selectableGroup(),
                ) {
                    items.forEach { item ->
                        Destination(item, item.slot == selectedSlot, Modifier.fillMaxWidth(), onSelected,
                            compactRail = true, panelOpen = true, panelOpenDescription = panelOpenDescription,
                            panelClosedDescription = panelClosedDescription, announcePanelState = announcePanelState)
                    }
                }
                if (railScrollState.canScrollForward) {
                    RailScrollHint(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        description = stringResource(R.string.NavigationScrollMoreBelow),
                        rotation = 0f,
                    )
                }
                if (railScrollState.canScrollBackward) {
                    RailScrollHint(
                        modifier = Modifier.align(Alignment.TopCenter),
                        description = stringResource(R.string.NavigationScrollMoreAbove),
                        rotation = 180f,
                    )
                }
            }
        }
    }
}

@Composable
private fun RailScrollHint(modifier: Modifier, description: String, rotation: Float) {
    Box(
        modifier.fillMaxWidth().height(34.dp)
            .background(
                Brush.verticalGradient(
                    colors = if (rotation == 0f) {
                        listOf(Color.Transparent, MaterialTheme.colorScheme.surface)
                    } else {
                        listOf(MaterialTheme.colorScheme.surface, Color.Transparent)
                    },
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
            Icon(
                painter = painterResource(R.drawable.dropdown_24),
                contentDescription = description,
                modifier = Modifier.padding(4.dp).size(18.dp).rotate(rotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Destination(
    item: WorkspaceNavigationItem,
    selected: Boolean,
    modifier: Modifier,
    onSelected: (Int) -> Unit,
    compactRail: Boolean = false,
    bottomLabel: String = item.label,
    panelOpen: Boolean = true,
    panelOpenDescription: String,
    panelClosedDescription: String,
    announcePanelState: Boolean,
    filled: Boolean = true,
) {
    // Navigation keeps a one-line label and stable row height at large text scales.
    // The full localized name remains in the selectable's accessibility semantics.
    val displayFontScale = LocalDensity.current.fontScale.coerceAtLeast(0.1f)
    val navigationLabelSize = (14f / displayFontScale).sp
    Column(
        modifier.heightIn(min = if (filled) AdaptiveNavigationPolicy.NAVIGATION_BAR_HEIGHT_DP.dp else 48.dp)
            .selectable(selected = selected, role = Role.Tab,
                onClick = { onSelected(item.slot) })
            .semantics {
                contentDescription = item.accessibilityLabel
                if (selected && announcePanelState) {
                    stateDescription = if (panelOpen) panelOpenDescription else panelClosedDescription
                }
            }
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Surface(
            shape = RoundedCornerShape(OrkanUiTokens.compactCornerRadius),
            color = if (selected && filled) MaterialTheme.colorScheme.primary
                else androidx.compose.ui.graphics.Color.Transparent,
        ) {
            Box(Modifier.padding(horizontal = 10.dp, vertical = 3.dp).size(OrkanUiTokens.navigationIconSize)) {
                Icon(
                    painterResource(item.icon), contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = if (selected && filled) MaterialTheme.colorScheme.onPrimary else if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FittingText(
            if (compactRail) item.compactLabel ?: item.label else bottomLabel,
            maxLines = 1, fontSize = navigationLabelSize,
            // Without this the large default line height cuts off the lower part of p and j.
            lineHeight = (17f / displayFontScale).sp,
            modifier = Modifier.fillMaxWidth(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected && filled) MaterialTheme.colorScheme.primary else if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
