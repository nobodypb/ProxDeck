package de.proxdeck

import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.webkit.*
import android.widget.FrameLayout
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

fun Api.sameOrigin(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return parsed.isHttps && parsed.host == host.host && parsed.port == host.port &&
        parsed.username.isEmpty() && parsed.password.isEmpty()
}

@Composable fun Browser(d: Deck, web: Web) {
    val api = d.api!!
    var pad by remember {mutableStateOf(false)}
    val views = remember { mutableStateListOf<WebView>() }
    var choose by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var download by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        choose?.onReceiveValue(uri?.let { arrayOf(it) })
        choose = null
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val url = download
        if (uri != null && api.sameOrigin(url)) d.runAction {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).header("Cookie",api.cookie).build()
                api.client.newCall(request).execute().use { response ->
                    check(response.isSuccessful) { "Download fehlgeschlagen · ${response.code}" }
                    checkNotNull(d.app.contentResolver.openOutputStream(uri)).use { response.body!!.byteStream().copyTo(it) }
                }
            }
        }
    }
    fun close() {
        if (views.size > 1) {
            val child = views.removeAt(views.lastIndex)
            (child.parent as? FrameLayout)?.removeView(child)
            child.destroy()
        } else d.web=null
    }
    BackHandler { close() }
    DisposableEffect(Unit) {
        onDispose {
            choose?.onReceiveValue(null)
            views.forEach { it.clearSslPreferences(); (it.parent as? FrameLayout)?.removeView(it); it.destroy() }
            views.clear()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Strip {
            TextButton({close()}) {Text("←  ${web.title}")}
            if(api.sameOrigin(web.url) && web.url.toHttpUrlOrNull()?.queryParameter("novnc")=="1")
                FilterChip(pad,{pad=!pad},{Text("Touchpad")})
            TextButton({views.lastOrNull()?.zoomOut()}) {Text("−")}
            TextButton({views.lastOrNull()?.zoomIn()}) {Text("+")}
            TextButton({views.lastOrNull()?.reload()}) {Text("Neu laden")}
        }
        AndroidView(modifier=Modifier.fillMaxWidth().weight(1f),factory={ context ->
            val container = FrameLayout(context)
            fun addWindow(): WebView {
                val view = WebView(context)
                view.clearSslPreferences()
                view.settings.apply {
                    javaScriptEnabled=true
                    domStorageEnabled=true
                    allowFileAccess=false
                    allowContentAccess=false
                    cacheMode=WebSettings.LOAD_NO_CACHE
                    setSupportMultipleWindows(true)
                    builtInZoomControls=true
                    displayZoomControls=false
                    useWideViewPort=true
                    loadWithOverviewMode=true
                    userAgentString=userAgentString.replace("Mobile","Desktop")
                }
                view.webViewClient=object: WebViewClient() {
                    override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                        if (r.isForMainFrame) Diagnostics.event("WEB error code=${e.errorCode}")
                    }
                    override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, res: WebResourceResponse) {
                        Diagnostics.event("WEB HTTP_${res.statusCode}")
                    }
                    override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                        val leaf = error.certificate?.x509Certificate
                        val onlyUnknownCa = error.hasError(SslError.SSL_UNTRUSTED) &&
                            (0..SslError.SSL_INVALID).none { it != SslError.SSL_UNTRUSTED && error.hasError(it) }
                        val matches = leaf != null && runCatching {
                            leaf.checkValidity()
                            leaf.sha256() == api.fingerprint
                        }.getOrDefault(false)
                        if (api === d.api && api.sameOrigin(error.url) && onlyUnknownCa && matches) {
                            handler.proceed()
                        } else {
                            Diagnostics.event("WEB TLS rejected code=${error.primaryError}")
                            handler.cancel()
                            d.message="Webansicht blockiert. Serverzertifikat prüfen."
                        }
                    }
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                        !api.sameOrigin(r.url.toString())
                    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                        if (r.url.scheme in listOf("https","http") && !api.sameOrigin(r.url.toString()))
                            return WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),null)
                        return null
                    }
                }
                view.webChromeClient=object: WebChromeClient() {
                    override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, result: Message): Boolean {
                        if (!gesture || views.size>=5) return false
                        (result.obj as WebView.WebViewTransport).webView=addWindow()
                        result.sendToTarget()
                        return true
                    }
                    override fun onCloseWindow(window: WebView) { if (views.lastOrNull()==window) close() }
                    override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                        if (!api.sameOrigin(v.url.orEmpty()) || choose!=null) return false
                        choose=cb
                        picker.launch(arrayOf("*/*"))
                        return true
                    }
                }
                view.setDownloadListener { url,_,content,type,_ ->
                    if (api.sameOrigin(url)) {
                        download=url
                        save.launch(URLUtil.guessFileName(url,content,type))
                    } else d.message="Nur direkte Downloads vom aktuellen Server sind möglich."
                }
                views.add(view)
                container.addView(view)
                return view
            }
            val main=addWindow()
            val cookies=CookieManager.getInstance()
            cookies.removeAllCookies {
                if (views.contains(main)) cookies.setCookie(api.host.toString(),api.cookie+"; Secure; Path=/; SameSite=Strict") {
                    if (views.contains(main)) main.loadUrl(web.url)
                }
            }
            container
        })
        if(pad) MousePad {views.lastOrNull()}
    }
}
