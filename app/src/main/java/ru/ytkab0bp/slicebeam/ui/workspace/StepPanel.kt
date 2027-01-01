package ru.ytkab0bp.slicebeam.ui.workspace

import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.ui.FittingText
import ru.ytkab0bp.slicebeam.ui.LocalBeamLayoutFontScale
import ru.ytkab0bp.slicebeam.utils.tr

/** One tool tile; [description] is the full name for screen readers when [label] is shortened. */
internal data class StepTool(
    val label: String,
    @DrawableRes val icon: Int,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val description: String = label,
    val onClick: (View) -> Unit,
)

/** The panel under the model keeps one height for all steps, so the 3D view never jumps. */
internal object StepPanelPolicy {
    const val HEIGHT_DP = 316
    private const val LARGE_TEXT_HEIGHT_DP = 360
    private const val MIN_VIEWPORT_DP = 200

    fun heightDp(availableHeightDp: Int, fontScale: Float): Int {
        val wanted = if (fontScale >= 1.3f) LARGE_TEXT_HEIGHT_DP else HEIGHT_DP
        return minOf(wanted, (availableHeightDp - MIN_VIEWPORT_DP).coerceAtLeast(availableHeightDp / 2)).coerceAtLeast(0)
    }

    fun toolColumns(widthDp: Int, fontScale: Float): Int = when {
        widthDp < 300 -> if (fontScale >= 1.3f) 2 else 3
        fontScale >= 1.5f -> 2
        fontScale >= 1.15f -> 3
        else -> 4
    }
}

private val TILE_SHAPE = RoundedCornerShape(16.dp)

/** Scrolls when the content does not fit, for example with large text. */
@Composable
internal fun StepPanel(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val surface = MaterialTheme.colorScheme.surface
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        // Shows that more follows below.
        if (scroll.maxValue != Int.MAX_VALUE && scroll.canScrollForward) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface))),
            contentAlignment = Alignment.BottomCenter,
        ) { Icon(painterResource(R.drawable.dropdown_24), null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun StepTitle(text: String, onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (onBack != null || action != null) 44.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button, onClick = onBack).testTag("step-back"),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.step_back), tr("Zurück"), Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface) }
            Spacer(Modifier.width(12.dp))
        }
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, fontSize = 20.sp,
            lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        action?.invoke()
    }
}

@Composable
internal fun StepTabs(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(TILE_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        names.forEachIndexed { index, name ->
            val on = index == selected
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics { this.selected = on }.testTag("step-tab-$index").padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                FittingText(name, modifier = Modifier.fillMaxWidth(), maxLines = 1, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Rows of equal tiles. */
@Composable
internal fun StepToolGrid(tools: List<StepTool>, fixedColumns: Int? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = fixedColumns ?: StepPanelPolicy.toolColumns(maxWidth.value.toInt(), LocalBeamLayoutFontScale.current)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tools.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { StepToolTile(it, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun StepToolTile(tool: StepTool, modifier: Modifier) {
    val anchor = LocalView.current
    val foreground = if (tool.selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier.height(72.dp).alpha(if (tool.enabled) 1f else 0.4f).clip(TILE_SHAPE)
            .background(if (tool.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = tool.enabled, role = Role.Button) { tool.onClick(anchor) }
            .semantics(mergeDescendants = true) { contentDescription = tool.description; selected = tool.selected }
            .padding(horizontal = 3.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(tool.icon), null, Modifier.size(24.dp), foreground)
        FittingText(tool.label, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = foreground, fontSize = 13.sp, lineHeight = 15.sp,
            maxLines = 2)
    }
}

/** The four large entries of the first step. */
@Composable
internal fun StepBigTile(title: String, subtitle: String, @DrawableRes icon: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 106.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(26.dp), MaterialTheme.colorScheme.primary)
        Column {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2)
        }
    }
}

@Composable
internal fun StepRow(title: String, subtitle: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(TILE_SHAPE).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
                lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(R.drawable.step_next), null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The one thing to do next in a step. */
@Composable
internal fun StepMainButton(text: String, enabled: Boolean = true, tag: String = "step-main", onClick: (View) -> Unit) {
    val anchor = LocalView.current
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).alpha(if (enabled) 1f else 0.4f).clip(TILE_SHAPE)
            .background(MaterialTheme.colorScheme.primary).clickable(enabled = enabled, role = Role.Button) { onClick(anchor) }
            .testTag(tag).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = MaterialTheme.colorScheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
internal fun StepSideButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 46.dp).alpha(if (enabled) 1f else 0.4f).clip(TILE_SHAPE).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurface)
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
internal fun StepStat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(TILE_SHAPE).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 10.dp)) {
        FittingText(label, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 16.sp,
            maxLines = 1)
        FittingText(value, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp, lineHeight = 21.sp,
            maxLines = 1, fontWeight = FontWeight.SemiBold)
    }
}

/** A round control of the header above the model. */
@Composable
internal fun StepHeaderButton(@DrawableRes icon: Int, description: String, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface) }
}

internal fun Modifier.stepCard(selected: Boolean, accent: Color, background: Color): Modifier =
    clip(RoundedCornerShape(18.dp)).background(background)
        .then(if (selected) Modifier.border(2.dp, accent, RoundedCornerShape(18.dp)) else Modifier)
