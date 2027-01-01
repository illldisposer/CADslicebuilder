package ru.ytkab0bp.slicebeam.ui.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.utils.tr

/**
 * The firework for the 500th version. In the first week of 2027 every version shows it once, also
 * after a fresh installation; later only those see it who update from a version before it.
 */
internal object Firework {
    private const val PREFS = "firework"
    private const val KEY_DONE = "version_500"
    private const val KEY_SHOWN = "shown_in"
    /** 8 January 2027, 0:00 in Germany. */
    private const val PARTY_ENDS = 1_799_362_800_000L

    var visible by mutableStateOf(false)
        private set

    fun onAppStart(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val shown = prefs.getInt(KEY_SHOWN, if (prefs.getBoolean(KEY_DONE, false)) 500 else 0)
        if (shown == BuildConfig.VERSION_CODE) return
        prefs.edit().putInt(KEY_SHOWN, BuildConfig.VERSION_CODE).apply()
        val updated = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }
        }.getOrDefault(false)
        visible = shouldShow(shown, updated, System.currentTimeMillis())
    }

    internal fun shouldShow(shownIn: Int, updated: Boolean, now: Long): Boolean = now < PARTY_ENDS || (shownIn == 0 && updated)

    fun close() {
        visible = false
    }
}

/** Covers the app for ten seconds; a tap or the back gesture ends it at once. */
@Composable
internal fun FireworkOverlay() {
    if (!Firework.visible) return
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (seconds < FireworkShow.SECONDS) seconds = withFrameNanos { (it - start) / 1_000_000_000f }
        Firework.close()
    }
    BackHandler(onBack = Firework::close)
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = Firework::close),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0xF5050A0D), Color(0xF50A2A30))))
            if (size.width <= 0f) return@Canvas
            // Landscape would make the bursts larger than the screen.
            val unit = minOf(size.width, size.height)
            val left = (size.width - unit) / 2
            for (spark in FireworkShow.sparks(seconds, size.height / unit)) {
                val center = Offset(left + spark.x * unit, spark.y * unit)
                val color = Color(0xFF000000.toInt() or spark.color)
                drawCircle(color, spark.radius * unit * 2.6f, center, alpha = spark.alpha * 0.14f)
                drawCircle(color, spark.radius * unit, center, alpha = spark.alpha)
            }
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(BuildConfig.VERSION_CODE.toString(), color = Color.White, fontSize = 96.sp, lineHeight = 100.sp, fontWeight = FontWeight.Bold)
            Text(tr("Interne Versionsnummer {0} von CADslicebuilder.", BuildConfig.VERSION_CODE), color = Color.White, fontSize = 20.sp,
                lineHeight = 26.sp, textAlign = TextAlign.Center)
            Text(tr("Danke, dass du dabei bist!"), color = Color(0xFF2BD4DC), fontSize = 20.sp, lineHeight = 26.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
