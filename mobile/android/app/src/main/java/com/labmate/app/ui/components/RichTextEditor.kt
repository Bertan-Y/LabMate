package com.labmate.app.ui.components

import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.labmate.app.logic.jsLiteral

class RichTextEditorState {
    var webView: WebView? = null

    fun execCommand(command: String, value: String = "") {
        webView?.evaluateJavascript("execCommand(${jsLiteral(command)}, ${jsLiteral(value)})") { }
    }

    fun setZoom(zoomLevel: Float) {
        // scale is in percent
        webView?.setInitialScale(zoomLevel.toInt())
    }
}

@Composable
fun rememberRichTextEditorState(): RichTextEditorState {
    return remember { RichTextEditorState() }
}

@Composable
fun RichTextEditor(
    state: RichTextEditorState,
    initialHtml: String,
    onHtmlChanged: (String) -> Unit,
    readOnly: Boolean = false,
    zoomLevel: Float = 100f,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                // [HIGH-XSS] Enjekte edilen içerik belgeyi ağa taşıyamaz: uzak alt kaynak
                // (http/https görsel, script) yüklemesi tamamen kapatılır; belge tamamen
                // yerel assets + data: URI ile sınırlıdır.
                settings.blockNetworkLoads = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript("setHtml(${jsLiteral(initialHtml)})") { }
                        view?.evaluateJavascript("setReadOnly($readOnly)") { }
                    }

                    // [HIGH-XSS] Belge içeriğindeki bağlantı/hedef değiştirme istekleri
                    // dış tarayıcıya devredilir; javascript:/data:/file: tamamen engellenir.
                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                        handleNavigation(view, url)

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?
                    ): Boolean = handleNavigation(view, request?.url?.toString())

                    private fun handleNavigation(view: WebView?, url: String?): Boolean {
                        val hedef = url ?: return true
                        return when {
                            hedef.startsWith("file:///android_asset/") -> false
                            hedef.startsWith("https://") || hedef.startsWith("http://") -> {
                                // Uygulama dışına güvenli tarayıcıda aç
                                view?.context?.let { ctx ->
                                    try {
                                        val intent = android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(hedef)
                                        )
                                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ctx.startActivity(intent)
                                    } catch (_: Exception) {
                                        // Tarayıcı yoksa sessizce reddet
                                    }
                                }
                                true
                            }
                            else -> true // javascript:, data:, content:, intent: vb. reddet
                        }
                    }
                }
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onContentChanged(html: String) {
                        onHtmlChanged(html)
                    }
                }, "Android")
                loadUrl("file:///android_asset/editor/rich_editor.html")
                state.webView = this
                setInitialScale(zoomLevel.toInt())
            }
        },
        update = { webView ->
            state.webView = webView
            webView.evaluateJavascript("setReadOnly($readOnly)") { }
            webView.settings.textZoom = zoomLevel.toInt()
            // Also use JS zoom for overall scaling including images
            webView.evaluateJavascript("document.body.style.zoom = ${jsLiteral(zoomLevel / 100f)}") { }
        },
        modifier = modifier.fillMaxSize()
    )
}
