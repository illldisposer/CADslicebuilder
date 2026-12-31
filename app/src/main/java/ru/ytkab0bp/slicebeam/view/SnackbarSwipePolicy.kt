package ru.ytkab0bp.slicebeam.view

import kotlin.math.abs

internal data class SnackbarSwipeRelease(val targetX: Float, val dismiss: Boolean)

/** Keeps fling-to-dismiss behavior deterministic and testable outside Android touch dispatch. */
internal object SnackbarSwipePolicy {
    const val DISMISS_FLING_THRESHOLD_PX_PER_SECOND = 1500f

    /** A slow swipe counts as well once the card has left this share of its width. */
    const val DISMISS_DISTANCE_FRACTION = 0.3f

    fun release(
        dismissible: Boolean,
        offsetX: Float,
        velocityX: Float,
        viewWidth: Int,
        marginPx: Int,
    ): SnackbarSwipeRelease {
        val flung = velocityX.isFinite() && abs(velocityX) >= DISMISS_FLING_THRESHOLD_PX_PER_SECOND
        val dismiss = dismissible && viewWidth > 0 && (flung || abs(offsetX) >= viewWidth * DISMISS_DISTANCE_FRACTION)
        if (!dismiss) return SnackbarSwipeRelease(targetX = 0f, dismiss = false)

        val distance = (viewWidth + marginPx.coerceAtLeast(0)).toFloat()
        return SnackbarSwipeRelease(
            targetX = if ((if (flung) velocityX else offsetX) > 0f) distance else -distance,
            dismiss = true,
        )
    }
}
