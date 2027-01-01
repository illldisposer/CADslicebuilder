package ru.ytkab0bp.slicebeam.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import ru.ytkab0bp.slicebeam.MainActivity
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.ui.workspace.StepHeaderButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepSideButton
import ru.ytkab0bp.slicebeam.ui.workspace.StepTabs
import ru.ytkab0bp.slicebeam.ui.workspace.WorkspacePanelDimension
import ru.ytkab0bp.slicebeam.ui.workspace.WorkspacePanelSize
import ru.ytkab0bp.slicebeam.utils.IOUtils
import ru.ytkab0bp.slicebeam.utils.ModelDownload
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import ru.ytkab0bp.slicebeam.utils.tr

/** Model websites inside the app; a download lands on the build plate. The pages get no access to the app. */
class ModelLibraryRoute : WorkspaceComposeToolRoute() {
    private class Site(val name: String, val url: String)

    private val sites = listOf(
        Site("MakerWorld", "https://makerworld.com"),
        Site("Printables", "https://www.printables.com"),
        Site("Thingiverse", "https://www.thingiverse.com"),
    )
    private var site by mutableIntStateOf(0)
    private var progress by mutableStateOf<Int?>(null)
    private var message by mutableStateOf<String?>(null)
    private var webView: WebView? = null
    @Volatile private var stopped = false

    internal override val hidesRenderer: Boolean get() = true

    internal override fun workspacePanelSize(): WorkspacePanelSize = WorkspacePanelSize(
        portrait = WorkspacePanelDimension.FillAvailable,
        landscape = WorkspacePanelDimension.FillAvailable,
    )

    /** The system back key leaves a page before it closes the window. */
    internal override fun handleBack(): Boolean {
        val view = webView ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    @Composable
    override fun ComposeContent(portrait: Boolean) {
        val context = LocalContext.current
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepHeaderButton(R.drawable.step_back, tr("Seite zurück"), "library-back") { if (!handleBack()) dismiss() }
                Box(Modifier.weight(1f)) {
                    StepTabs(sites.map { it.name }, site) { index ->
                        site = index
                        message = null
                        webView?.loadUrl(sites[index].url)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { ctx -> webView ?: createWebView(ctx).also { webView = it; it.loadUrl(sites[site].url) } },
                    modifier = Modifier.fillMaxSize())
                val percent = progress
                val text = message
                if (percent != null || text != null) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(text ?: if (percent != null && percent >= 0) tr("Modell wird geladen … {0} %", percent) else tr("Modell wird geladen …"),
                            color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, lineHeight = 20.sp)
                        if (percent != null) {
                            if (percent >= 0) LinearProgressIndicator(progress = { percent / 100f }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            StepSideButton(tr("Abbrechen"), Modifier.fillMaxWidth()) { stopped = true }
                        } else StepSideButton("OK", Modifier.fillMaxWidth()) { message = null }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepSideButton(tr("Schließen"), Modifier.weight(1f)) { dismiss() }
                StepSideButton(tr("Im Browser öffnen"), Modifier.weight(1f), icon = R.drawable.step_online) { openInBrowser(context) }
            }
        }
    }

    private fun openInBrowser(context: Context) {
        val address = webView?.url?.takeIf { it.startsWith("https://") } ?: sites[site].url
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) }
            .onFailure { message = tr("Auf diesem Gerät ist kein Browser verfügbar.") }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context): WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (url.startsWith("https://")) return false
                // "Open in the slicer" buttons carry the address of the file.
                ModelDownload.fileOfAppLink(url)?.let { download(it, view.settings.userAgentString, null) }
                return true
            }
        }
        setDownloadListener { url, userAgent, disposition, _, _ -> download(url, userAgent, disposition) }
    }

    private fun download(url: String, userAgent: String?, disposition: String?) {
        if (progress != null) return
        val context = fragment?.getContext() ?: return
        if (!url.startsWith("https://")) {
            message = tr("Diese Datei gibt die Seite nur an einen Browser heraus. Öffne sie im Browser und lade sie danach unter „Dateien“.")
            return
        }
        stopped = false
        message = null
        progress = -1
        val folder = File(context.cacheDir, "library")
        IOUtils.IO_POOL.execute {
            folder.deleteRecursively()
            val result = runCatching {
                ModelDownload.fetch(url, userAgent, disposition, folder, { CookieManager.getInstance().getCookie(it) }, { stopped }) {
                    if (progress != it) progress = it
                }
            }
            ViewUtils.postOnMainThread {
                progress = null
                result.onSuccess { files ->
                    if (stopped) return@onSuccess
                    val activity = fragment?.getContext() as? MainActivity
                    dismiss()
                    activity?.openModelFiles(files.map(Uri::fromFile))
                }.onFailure { error ->
                    message = when (error) {
                        is ModelDownload.Stopped -> null
                        is ModelDownload.NotAModel -> tr("„{0}“ ist kein Modell, das die App laden kann.", error.name)
                        else -> tr("Herunterladen fehlgeschlagen: {0}", error.message ?: error.javaClass.simpleName)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        stopped = true
        webView?.apply { stopLoading(); destroy() }
        webView = null
        super.onDestroy()
    }
}
