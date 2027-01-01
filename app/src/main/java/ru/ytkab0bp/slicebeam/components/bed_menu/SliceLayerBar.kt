package ru.ytkab0bp.slicebeam.components.bed_menu

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.render.DevicePerformancePolicy
import ru.ytkab0bp.slicebeam.slic3r.GCodePreviewSelection
import ru.ytkab0bp.slicebeam.utils.Prefs

/**
 * CADslicebuilder: senkrechter Ebenen-Balken am rechten Rand der Slice-Vorschau.
 * Oben = letzte Schicht. Ziehen zeigt die Schichten bis zur gewaehlten Schicht an
 * (im Leistungsmodus nur den Block bis dorthin, wie das Schichten-Panel).
 */
@SuppressLint("ViewConstructor")
class SliceLayerBar(context: Context, private val bed: BedFragment) : View(context) {
    private val density = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 60, 60, 66) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(29, 201, 160) }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 12f * density; textAlign = Paint.Align.CENTER
        setShadowLayer(3f * density, 0f, 0f, Color.BLACK)
    }
    private val rect = RectF()
    private var maximum = 0
    private var current = 0
    private var applyPending = false
    private val poll = object : Runnable {
        override fun run() {
            refresh()
            postDelayed(this, 500L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(poll)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(poll)
        super.onDetachedFromWindow()
    }

    /** Zeigt den Balken nur, wenn ein Slice-Ergebnis mit mehr als einer Schicht vorliegt. */
    private fun refresh() {
        val result = if (bed.hasSliceResult()) bed.glView?.renderer?.gcodeResult else null
        val count = result?.previewLayerCount ?: 0
        if (result == null || count < 2) {
            if (visibility != GONE) visibility = GONE
            maximum = 0
            return
        }
        if (visibility != VISIBLE) visibility = VISIBLE
        if (count != maximum) {
            maximum = count
            current = (result.previewSelection?.to ?: count).coerceIn(1, count)
            invalidate()
        } else if (!isPressed) {
            val to = result.previewSelection?.to ?: return
            if (to != current) { current = to.coerceIn(1, count); invalidate() }
        }
    }

    private val trackTop get() = 28f * density
    private val trackBottom get() = height - 12f * density

    override fun onDraw(canvas: Canvas) {
        if (maximum < 2) return
        val cx = width / 2f
        val w = 6f * density
        rect.set(cx - w / 2, trackTop, cx + w / 2, trackBottom)
        canvas.drawRoundRect(rect, w, w, track)
        val y = yFor(current)
        rect.set(cx - w / 2, y, cx + w / 2, trackBottom)
        canvas.drawRoundRect(rect, w, w, fill)
        canvas.drawCircle(cx, y, 11f * density, thumb)
        canvas.drawText("$current/$maximum", cx, trackTop - 10f * density, label)
    }

    private fun yFor(layer: Int): Float =
        trackBottom - (trackBottom - trackTop) * (layer - 1).toFloat() / (maximum - 1).coerceAtLeast(1)

    private fun layerFor(y: Float): Int {
        val f = ((trackBottom - y) / (trackBottom - trackTop)).coerceIn(0f, 1f)
        return (1 + Math.round(f * (maximum - 1))).coerceIn(1, maximum)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (maximum < 2) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { isPressed = true; parent?.requestDisallowInterceptTouchEvent(true); select(layerFor(event.y)) }
            MotionEvent.ACTION_MOVE -> select(layerFor(event.y))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { isPressed = false; apply() }
        }
        return true
    }

    private fun select(layer: Int) {
        if (layer == current) return
        current = layer
        invalidate()
        if (!applyPending) {
            applyPending = true
            postDelayed({ applyPending = false; apply() }, 40L)
        }
    }

    private fun apply() {
        val viewport = bed.glView ?: return
        val result = viewport.renderer.gcodeResult ?: return
        val lowRam = Prefs.isLowRamDevice()
        val block = result.previewSelection?.blockSize ?: DevicePerformancePolicy.initialLayerBlockSize(lowRam)
        val limited = Prefs.isPerformanceModeEnabled() || lowRam
        val to = current.coerceIn(1, maximum)
        val from = if (limited) (to - block + 1).coerceAtLeast(1) else 1
        result.previewSelection = GCodePreviewSelection(from, to, block)
        viewport.queueEvent {
            if (viewport.renderer.gcodeResult !== result) return@queueEvent
            val viewer = viewport.renderer.viewer ?: return@queueEvent
            if (viewer.getLayersCount() > 0) viewer.setLayersViewRange(from.toLong() - 1L, to.toLong() - 1L)
            viewport.requestRender()
            viewport.postInvalidate()
        }
    }

    companion object {
        /** Haengt den Balken rechts mittig in die Arbeitsflaeche ein. */
        @JvmStatic
        fun attach(overlay: FrameLayout, bed: BedFragment) {
            val d = overlay.resources.displayMetrics.density
            val bar = SliceLayerBar(overlay.context, bed).apply { visibility = GONE }
            overlay.addView(bar, FrameLayout.LayoutParams((56 * d).toInt(), (overlay.resources.displayMetrics.heightPixels * 0.34f).toInt(),
                Gravity.END or Gravity.TOP).apply { marginEnd = (4 * d).toInt(); topMargin = (76 * d).toInt() })
        }
    }
}
