package app.drift

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.net.URI

/**
 * Help pages (#65). Bundled in the APK (assets/help) and nothing else:
 * - served through WebViewAssetLoader on its fixed https://appassets.androidplatform.net origin;
 * - JavaScript, file and content access off, no JavaScript bridge, no extra windows;
 * - every other request (any other site, any other path) gets an empty 404, so a page can't load anything from outside;
 * - tapping a link to an http(s) site opens the phone's browser; any other link is ignored.
 */
object HelpLinks {
    const val HOST = "appassets.androidplatform.net"
    const val HELP = "/assets/help/"
    const val SKIN_CSS = "/skin/skin.css"
    const val START = "https://$HOST${HELP}index.html"

    enum class Action { Stay, Browser, Ignore }

    /** True for our own bundled help pages (and their stylesheet), nothing else. */
    fun isOurs(url: String): Boolean {
        val u = parse(url) ?: return false
        if (u.scheme?.lowercase() != "https" || u.host?.lowercase() != HOST) return false
        if (u.port != -1 && u.port != 443) return false
        if (u.rawUserInfo != null) return false
        val path = u.path ?: return false
        if (path.contains("..")) return false
        return (path.startsWith(HELP) && path.length > HELP.length) || path == SKIN_CSS
    }

    /** What to do when a link is tapped. */
    fun decide(url: String): Action {
        if (isOurs(url)) return Action.Stay
        val u = parse(url) ?: return Action.Ignore
        val scheme = u.scheme?.lowercase()
        return if ((scheme == "http" || scheme == "https") && !u.host.isNullOrBlank() && u.host.lowercase() != HOST) {
            Action.Browser
        } else {
            Action.Ignore
        }
    }

    private fun parse(url: String): URI? = runCatching { URI(url.trim()) }.getOrNull()?.takeIf { it.isAbsolute }

    /** The page colours, from the skin's tokens; help.css reads them as CSS variables. */
    fun skinCss(c: SkinColors): String {
        fun hex(color: Color) = "#%06X".format(color.toArgb() and 0xFFFFFF)
        return ":root{--ink:${hex(c.background)};--deep:${hex(c.surface)};--coral:${hex(c.accent)};" +
            "--amber:${hex(c.accent2)};--foam:${hex(c.accent3)};--mist:${hex(c.textLo)};--text:${hex(c.textHi)};}\n"
    }
}

private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

@SuppressLint("SetJavaScriptEnabled") // it is set to false, explicitly
private fun helpWebView(context: Context, colors: SkinColors, onTitle: (String) -> Unit): WebView {
    val css = HelpLinks.skinCss(colors).toByteArray()
    val loader = WebViewAssetLoader.Builder()
        .setDomain(HelpLinks.HOST)
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .addPathHandler("/skin/", WebViewAssetLoader.PathHandler { path ->
            if (path == "skin.css") WebResourceResponse("text/css", "utf-8", ByteArrayInputStream(css)) else null
        })
        .build()
    return WebView(context).apply {
        setBackgroundColor(colors.background.toArgb())
        settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            databaseEnabled = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            builtInZoomControls = false
            setSupportZoom(false)
        }
        setDownloadListener { _, _, _, _, _ -> } // nothing is ever downloaded
        isLongClickable = false
        setOnLongClickListener { true }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val url = request.url.toString()
                if (!HelpLinks.isOurs(url)) return notFound()
                return loader.shouldInterceptRequest(request.url) ?: notFound()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return when (HelpLinks.decide(url)) {
                    HelpLinks.Action.Stay -> false
                    HelpLinks.Action.Browser -> {
                        if (request.isForMainFrame && request.hasGesture()) openInBrowser(view.context, url)
                        true
                    }
                    HelpLinks.Action.Ignore -> true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                onTitle(view.title?.takeIf { it.isNotBlank() && !it.startsWith("http") } ?: "Help")
            }
        }
        loadUrl(HelpLinks.START)
    }
}

private fun openInBrowser(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Full-screen help: a back arrow (goes back a page, then closes) and the bundled pages. Always in Drift's own look. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("Help") }
    fun back() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else onClose()
    }
    Dialog(
        onDismissRequest = { back() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        DriftTheme(Skin.Base) {
            val colors = Skin.Base.colors
            Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().background(Deep).padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextHi)
                    }
                    Text(
                        title,
                        color = TextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                    )
                }
                AndroidView(
                    factory = { ctx -> helpWebView(ctx, colors) { title = it }.also { web = it } },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { w ->
                        if (web === w) web = null
                        w.stopLoading()
                        w.destroy()
                    },
                )
            }
        }
    }
}
