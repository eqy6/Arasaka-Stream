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
import kotlinx.coroutines.sync.Mutex
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Recherche via le formulaire du site, dans une WebView invisible (comme un utilisateur).
 * La WebView est préparée à l'avance (accueil déjà chargé dès l'ouverture de l'écran Recherche)
 * et réutilisée d'une recherche à l'autre : il ne reste qu'à remplir le champ et soumettre.
 * Elle est libérée après quelques minutes sans recherche.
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
    /** HTML de la page sans scripts / styles / svg (inutiles aux résultats, et très lents à analyser). */
    private const val CLEAN_HTML_JS =
        "(function(){var d=document.documentElement.cloneNode(true);" +
        "d.querySelectorAll('script,style,noscript,svg,iframe,link,template').forEach(function(n){n.remove()});" +
        "return d.outerHTML})()"
    private val MEDIA = Regex("""\.(mp4|m3u8|webm|woff2?|ttf|otf|png|jpe?g|gif|webp|svg)(\?|$)""")
    private const val IDLE_MS = 4 * 60_000L

    private val main = Handler(Looper.getMainLooper())

    private class Warm(val base: String, val web: WebView) {
        var loaded = false
        /** Une nouvelle page a commencé à charger depuis la soumission du formulaire. */
        var navigated = false
        /** Appelé à chaque fin de chargement ; renvoie true quand il a fini son travail. */
        var onLoaded: ((String) -> Boolean)? = null
        /** HTML de la page analysé (DOMContentLoaded), avant la fin du chargement. */
        var onReady: ((String) -> Unit)? = null
        val kill = Runnable { destroy(base) }
    }

    /** Accès uniquement sur le thread principal. */
    private val warms = HashMap<String, Warm>()
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /** Charge l'accueil du site en arrière-plan pour que la prochaine recherche parte tout de suite. */
    fun prewarm(base: String) {
        if (base.isEmpty() || !::appContext.isInitialized) return
        main.post { runCatching { obtain(base) } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtain(base: String): Warm {
        warms[base]?.let { main.removeCallbacks(it.kill); main.postDelayed(it.kill, IDLE_MS); return it }
        val web = WebView(appContext)
        // taille d'écran factice : sans elle, certains scripts du site (carrousels) tournent en boucle
        web.layout(0, 0, 1280, 720)
        val w = Warm(base, web)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true
            if (Prefs.desktopUa) userAgentString = Http.DESKTOP_UA
        }
        val baseHost = android.net.Uri.parse(base).host
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url.toString()
                if (request.isForMainFrame) return if (AdBlocker.isBlocked(u, true)) AdBlocker.emptyResponse() else null
                // page invisible : seulement les fichiers du site lui-même (et la vérification Cloudflare).
                // Les pubs / traqueurs tiers tournaient en boucle et mangeaient le processeur de la TV.
                val host = request.url.host.orEmpty()
                if (!AdBlocker.sameSite(host, baseHost) && !host.contains("cloudflare")) return AdBlocker.emptyResponse()
                if (AdBlocker.isBlocked(u, false) || MEDIA.containsMatchIn(u)) return AdBlocker.emptyResponse()
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !AdBlocker.sameSite(request.url.host, baseHost)

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { w.loaded = false; w.navigated = true }

            override fun onPageFinished(view: WebView, url: String) {
                w.loaded = true
                val cb = w.onLoaded ?: return
                if (cb(url) && w.onLoaded === cb) w.onLoaded = null
            }
        }
        web.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface
            fun ready(href: String) { main.post { w.onReady?.invoke(href) } }
        }, "ArasakaSearch")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(web,
                    "if(window.top===window)document.addEventListener('DOMContentLoaded',function(){try{ArasakaSearch.ready(location.href)}catch(e){}});",
                    setOf("*"))
            }
        }
        warms[base] = w
        web.loadUrl(base)
        main.postDelayed(w.kill, IDLE_MS)
        return w
    }

    /** Lecture d'une vidéo : libère les pages préparées (mémoire et processeur pour le film). */
    fun releaseAll() = main.post { warms.keys.toList().forEach { b -> if (locks[b]?.isLocked != true) destroy(b) } }

    private fun destroy(base: String) {
        warms.remove(base)?.let { main.removeCallbacks(it.kill); it.web.stopLoading(); it.web.destroy() }
    }

    suspend fun search(base: String, query: String): Pair<String, String> =
        locks.getOrPut(base) { Mutex() }.withLock {
            try {
                withTimeout(30_000) { attempt(base, query) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                main.post { destroy(base) } // repartir d'une WebView neuve la prochaine fois
                throw Exception("Le site met trop de temps à répondre. Réessaie.")
            }
        }

    private suspend fun attempt(base: String, query: String): Pair<String, String> = suspendCancellableCoroutine { cont ->
        main.post {
            val w = obtain(base)
            var done = false
            var tries = 0
            fun grab(url: String) {
                if (done) return
                val n = ++tries
                w.web.evaluateJavascript(CLEAN_HTML_JS) { r ->
                    if (done) return@evaluateJavascript
                    val html = runCatching { JSONArray("[$r]").getString(0) }.getOrDefault("")
                    if (html.length < 200) return@evaluateJavascript
                    done = true
                    w.onLoaded = null; w.onReady = null
                    if (cont.isActive) cont.resume(url to html)
                }
                // réponse perdue (page en transition) : on redemande
                main.postDelayed({ if (!done && w.navigated && n == tries && tries < 20) grab(url) }, 400)
            }
            fun fill(again: Boolean) {
                // n'accepter que la page chargée APRÈS la soumission (pas une 2e fin de chargement de l'accueil)
                w.navigated = false
                w.onLoaded = { url -> if (w.navigated) grab(url); done }
                // plus rapide : dès que le HTML de la nouvelle page est analysé (sans attendre ses scripts / pubs)
                w.onReady = { href -> if (w.navigated) grab(href) }
                w.web.evaluateJavascript(FILL_JS.format(JSONObject.quote(query))) { r ->
                    if (r.contains("ok")) return@evaluateJavascript
                    if (again) {
                        // page sans formulaire (ex. erreur) : on recharge l'accueil puis on réessaie
                        w.onLoaded = { fill(false); false }
                        w.web.loadUrl(base)
                    } else {
                        w.onLoaded = null
                        if (cont.isActive) cont.resumeWithException(Exception("Formulaire de recherche introuvable sur le site."))
                    }
                }
            }
            if (w.loaded) fill(true) else w.onLoaded = { fill(true); false }
            cont.invokeOnCancellation { main.post { w.onLoaded = null } }
        }
    }
}
