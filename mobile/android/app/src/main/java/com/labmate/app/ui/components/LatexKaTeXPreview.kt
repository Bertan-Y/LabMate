package com.labmate.app.ui.components

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.labmate.app.logic.jsLiteral
import com.labmate.app.ui.screens.LatexPreview
import kotlinx.coroutines.delay

/**
 * Masaüstünün `setTheme` teması (`latex/editor.html:1564-1593`).
 * Renkler önizleme WebView'inin CSS değişkenlerine yazılır.
 */
data class LatexPreviewTheme(
    val id: String,
    val label: String,
    val bg: String,
    val fg: String,
    val muted: String,
    val accent: String,
    val border: String
)

val LATEX_PREVIEW_THEMES = listOf(
    LatexPreviewTheme("cyber", "Cyber Dark", "#0b0f19", "#dbe2fd", "#7d89a8", "#00d4aa", "#1b2233"),
    LatexPreviewTheme("dimmed", "Dimmed", "#10151f", "#cbd5e1", "#8b95a8", "#7dd3fc", "#1f2937"),
    LatexPreviewTheme("amber", "Amber", "#19140e", "#f5d9a0", "#a08a5b", "#fbbf24", "#3b2f1b"),
    LatexPreviewTheme("sepia", "Sepia", "#fbf0d9", "#4b3a26", "#8a7355", "#b45309", "#e3d3b3"),
    LatexPreviewTheme("light", "Clean Light", "#ffffff", "#1f2430", "#5b6472", "#2563eb", "#e5e7eb")
)

fun latexPreviewTheme(id: String): LatexPreviewTheme =
    LATEX_PREVIEW_THEMES.find { it.id == id } ?: LATEX_PREVIEW_THEMES.first()

/** Masaüstü önizleme debounce süresi: `editor.html:1503` → `setTimeout(renderLaTeX, 300)`. */
const val LATEX_PREVIEW_DEBOUNCE_MS = 300L

private const val KATEX_DIR = "katex"

/**
 * KaTeX + WebView önizleme.
 *
 * - Kaynak: **assets'e gömülü** KaTeX (`katex/katex.min.js`, `katex.min.css` ve
 *   `katex/fonts` altındaki woff2 dosyaları) → çevrimdışı.
 * - Güvenlik: `javaScriptEnabled=true`, dosya/icerik erişimi **kapalı**, `addJavascriptInterface` **yok**,
 *   tüm alt gezinme `http(s)` hariç reddedilir (`file://`, `javascript:`, `data:` → tüketilmez).
 * - KaTeX assets'i yoksa/yüklenemezse **Compose `LatexPreview`'a düşer** (kullanıcı asla boş ekran görmez).
 * - `visible=false` iken WebView **yıkılmaz** (yeniden yükleme yok), yalnız 0dp'ye gizlenir.
 */
@Composable
fun LatexKaTeXPreview(
    source: String,
    themeId: String,
    textColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    onStatus: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val assetsAvailable = remember {
        runCatching { context.assets.open("$KATEX_DIR/preview.html").close() }.isSuccess &&
            runCatching { context.assets.open("$KATEX_DIR/katex.min.js").close() }.isSuccess
    }
    var failed by remember { mutableStateOf(!assetsAvailable) }
    var pageReady by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    val theme = remember(themeId) { latexPreviewTheme(themeId) }

    if (failed) {
        androidx.compose.foundation.layout.Box(modifier = modifier.fillMaxSize()) {
            LatexPreview(source, textColor, accentColor)
        }
        return
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.allowFileAccessFromFileURLs = false
                settings.allowUniversalAccessFromFileURLs = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.blockNetworkLoads = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript("window.labmateKatexReady === true") { result ->
                            if (result == "true") {
                                pageReady = true
                                applyTheme(view, theme)
                                onStatus("⚡ KaTeX önizleme hazır")
                            } else {
                                failed = true
                                onStatus("⚠ KaTeX yüklenemedi — düz metin önizleme")
                            }
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            failed = true
                            onStatus("⚠ Önizleme yüklenemedi — düz metin önizleme")
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                        blockNavigation(view, url)

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = blockNavigation(view, request?.url?.toString())
                }
                val html = ctx.assets.open("$KATEX_DIR/preview.html")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                webView = this
            }
        },
        update = { wv ->
            webView = wv
            if (pageReady) applyTheme(wv, theme)
        },
        onRelease = { wv ->
            wv.stopLoading()
            wv.destroy()
            if (webView === wv) webView = null
            pageReady = false
        },
        modifier = modifier
            .fillMaxSize()
            .then(if (visible) Modifier else Modifier.size(0.dp))
    )

    LaunchedEffect(source, pageReady, visible) {
        if (!visible || !pageReady) return@LaunchedEffect
        delay(LATEX_PREVIEW_DEBOUNCE_MS)
        val wv = webView ?: return@LaunchedEffect
        wv.evaluateJavascript("window.renderTex && window.renderTex(${jsLiteral(source)})") { }
        onStatus("⚡ KaTeX önizleme güncellendi")
    }
}

private fun applyTheme(view: WebView, theme: LatexPreviewTheme) {
    val js = "window.labmateSetTheme && window.labmateSetTheme(" +
        listOf(theme.bg, theme.fg, theme.muted, theme.accent, theme.border, "15px")
            .joinToString(", ") { jsLiteral(it) } +
        ")"
    view.evaluateJavascript(js) { }
}

/**
 * Dış bağlantı uygulama dışına çıkar (`http/https`); `file://`, `javascript:`,
 * `data:`, `content:` ve tüm diğer şemalar **reddedilir**.
 */
private fun blockNavigation(view: WebView?, url: String?): Boolean {
    if (url == null) return true
    if (url.startsWith("http://") || url.startsWith("https://")) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            view?.context?.startActivity(intent)
        } catch (_: Exception) {
            // Tarayıcı yoksa sessizce yut (önizleme akışı bozulmaz)
        }
        return true
    }
    return true
}
