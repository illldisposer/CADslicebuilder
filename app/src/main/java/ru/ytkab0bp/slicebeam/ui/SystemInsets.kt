package ru.ytkab0bp.slicebeam.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Space for Android's navigation keys. Dialogs and freshly started screens sometimes report none, and
 * the lowest button then lies under the keys; so the window itself is asked as well.
 */
@Composable
internal fun safeNavigationBars(): WindowInsets {
    LocalConfiguration.current // asked again after turning the phone
    return WindowInsets.navigationBars.union(WindowInsets(bottom = navigationBarBottom(LocalContext.current)))
}

private fun navigationBarBottom(context: Context): Int {
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() ?: return 0
    val fromView = ViewCompat.getRootWindowInsets(activity.window.decorView)
        ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
    val fromWindow = if (Build.VERSION.SDK_INT >= 30) activity.windowManager.currentWindowMetrics.windowInsets
        .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom else 0
    return maxOf(fromView, fromWindow)
}
