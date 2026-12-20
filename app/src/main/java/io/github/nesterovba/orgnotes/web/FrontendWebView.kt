package io.github.nesterovba.orgnotes.web

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import io.github.nesterovba.orgnotes.R

private const val ASSET_HOST = WebViewAssetLoader.DEFAULT_DOMAIN
private const val INDEX_PATH = "/assets/web/index.html"
private const val BUNDLE_PATH = "/assets/web/assets/"
private val bundleFilename = Regex("[A-Za-z0-9_-]+\\.(?:js|css|woff2?|ttf)")

@SuppressLint("SetJavaScriptEnabled")
internal fun createFrontendWebView(
    context: Context,
    images: ImageRequests? = null,
    configure: WebView.() -> Unit = {},
    onRendererGone: () -> Unit,
): WebView {
    val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    return WebView(context).apply {
        id = R.id.frontend_webview
        settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkLoads = true
        }
        webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onRendererGone()
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse {
                val url = request.url
                val path = url.encodedPath.orEmpty()
                val packagedAsset = if (request.isForMainFrame) {
                    path == INDEX_PATH
                } else {
                    path.startsWith(BUNDLE_PATH) && path.removePrefix(BUNDLE_PATH).matches(bundleFilename)
                }
                if (url.scheme == "https" && url.encodedAuthority == ASSET_HOST &&
                    url.query == null && url.fragment == null && request.method == "GET"
                ) {
                    if (packagedAsset) {
                        loader.shouldInterceptRequest(url)?.let { return it }
                    } else if (!request.isForMainFrame) {
                        images?.intercept(path)?.let { return it }
                    }
                }
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), null)
            }
        }
        configure()
        loadUrl("$FRONTEND_ORIGIN$INDEX_PATH")
    }
}
