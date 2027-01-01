package ru.ytkab0bp.slicebeam.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Button label that gets a little smaller before a word is split or cut off. */
@Composable
internal fun FittingText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    maxLines: Int,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(
        fontSize = fontSize, lineHeight = lineHeight, letterSpacing = 0.sp, fontWeight = fontWeight, textAlign = TextAlign.Center,
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = constraints.maxWidth
        val fitting = remember(text, style, width, maxLines, measurer) {
            STEPS.map { style.copy(fontSize = fontSize * it) }.firstOrNull { candidate ->
                val layout = measurer.measure(text, candidate, constraints = Constraints(maxWidth = width))
                layout.lineCount <= maxLines && (0 until layout.lineCount - 1).none { splitsWord(text, layout.getLineEnd(it)) }
            } ?: style.copy(fontSize = fontSize * STEPS.last())
        }
        Text(text, Modifier.fillMaxWidth(), color = color, style = fitting, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

private val STEPS = listOf(1f, 0.94f, 0.88f, 0.82f, 0.76f, 0.7f, 0.64f)

internal fun splitsWord(text: String, end: Int): Boolean =
    end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
