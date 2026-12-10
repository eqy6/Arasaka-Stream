package com.tvstream.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.tvstream.app.adblock.AdBlocker
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Recherche via le formulaire du site, dans une WebView invisible (comme un utilisateur) :
 * charge l'accueil, remplit le champ de recherche, soumet, puis renvoie le HTML des résultats.
 */
object WebSearch {
    lateinit var appContext: Context

    private const val FILL_JS = """
        (function(q){
          var i=document.querySelector('input[name=story],input[name=s],input[name=q],input[type=search],input[name=search],input[name=query]');
          if(!i||!i.form) return 'noform';
          i.value=q;
          try{ HTMLFormElement.prototype.submit.call(i.form); }catch(e){ i.form.submit(); }
          return 'ok';
        })(%s)
    """

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun search(base: String, query: String): Pair<String, String> = withTimeout(30_000) {
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            main.post {
                val web = WebView(appContext)
                var stage = 0
                fun finish(block: () -> Unit) {
                    if (stage == 99) return
                    stage = 99
                    block()
                    main.post { web.stopLoading(); web.destroy() }
                }
                cont.invokeOnCancellation { main.post { finish {} } }
                with(web.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    blockNetworkImage = true
                    if (Prefs.desktopUa) userAgentString = Http.DESKTOP_UA
                }
                web.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val u = request.url.toString()
                        if (AdBlocker.isBlocked(u, request.isForMainFrame)) return AdBlocker.emptyResponse()
                        // pas de vidéo / médias pendant la recherche
                        if (!request.isForMainFrame && Regex("""\.(mp4|m3u8|webm|woff2?|ttf)(\?|$)""").containsMatchIn(u)) return AdBlocker.emptyResponse()
                        return null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        !AdBlocker.sameSite(request.url.host, android.net.Uri.parse(base).host)

                    override fun onPageFinished(view: WebView, url: String) {
                        when (stage) {
                            0 -> {
                                stage = 1
                                view.evaluateJavascript(FILL_JS.format(JSONObject.quote(query))) { r ->
                                    if (!r.contains("ok")) finish { cont.resumeWithException(Exception("Formulaire de recherche introuvable sur le site.")) }
                                }
                            }
                            1 -> {
                                stage = 2
                                view.evaluateJavascript("document.documentElement.outerHTML") { r ->
                                    val html = runCatching { JSONArray("[$r]").getString(0) }.getOrDefault("")
                                    finish { cont.resume(url to html) }
                                }
                            }
                        }
                    }
                }
                web.loadUrl(base)
            }
        }
    }
}
