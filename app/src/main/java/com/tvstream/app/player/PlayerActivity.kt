package com.tvstream.app.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.tvstream.app.adblock.AdBlocker
import com.tvstream.app.data.Http
import com.tvstream.app.data.ClickTarget
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.WatchMeta
import org.json.JSONObject
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lecteur plein écran WebView.
 *  - MODE_VIDEO : charge directement l'URL du lecteur (iframe) ; OK = lecture/pause, ◀▶ = ±10 s.
 *  - MODE_WEB   : navigation libre sur le site avec curseur D-Pad.
 * Bloqueur : interception réseau, popups interdites, redirections externes bloquées, JS/CSS injectés.
 */
class PlayerActivity : Activity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_TITLE = "title"
        const val MODE_VIDEO = 0
        const val MODE_WEB = 1
        const val MODE_PAGE = 2     // pilote la vraie page : clic épisode + lecteur…
        const val MODE_THEATER = 3  // …puis l'iframe du lecteur passe en plein écran DANS la page (même contexte que le web)
        const val MODE_FRAME = 4    // lien direct (animés) : iframe plein écran dans une page à l'adresse de la fiche
        private const val EXTRA_EP = "ep"
        private const val EXTRA_PL = "pl"
        private const val EXTRA_META = "meta"
        private const val EXTRA_SEEK = "seek"
        private const val EXTRA_PL_FIRST = "plFirst"
        private const val EXTRA_TRIED = "tried"
        private const val EXTRA_NOTE = "note"
        private const val EXTRA_CHAIN = "chain"
        private const val COUNTDOWN = 10
        /** Épisodes lancés tout seuls d'affilée avant de demander « Tu regardes encore ? ». */
        private const val ASK_AFTER = 3
        private const val STILL_WAIT = 5 * 60_000L
        /** Domaines du lecteur Vidora (pas des pubs). */
        private val VIDORA_HOSTS = listOf("vidora.ac", "hls.lol")

        /** Lecteur affiché en ce moment (commandes reçues du téléphone). */
        @Volatile var current: java.lang.ref.WeakReference<PlayerActivity>? = null

        /** Lecture suivie (profil) : reprise, progression, déjà vu. */
        fun startWatch(ctx: Context, meta: WatchMeta, seek: Double = 0.0, tried: Set<String> = emptySet(), note: String? = null, chain: Int = 0) {
            val direct = meta.playerUrl?.takeIf { meta.playerClick == null }
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java).apply {
                if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (direct != null) {
                    putExtra(EXTRA_URL, direct); putExtra(EXTRA_REFERER, meta.pageUrl); putExtra(EXTRA_MODE, MODE_FRAME)
                } else {
                    putExtra(EXTRA_URL, meta.episodePage ?: meta.pageUrl); putExtra(EXTRA_REFERER, Prefs.baseUrl)
                    putExtra(EXTRA_MODE, MODE_PAGE)
                    putExtra(EXTRA_EP, if (meta.episodePage != null) null else meta.episodeClick?.toJson())
                    putExtra(EXTRA_PL, meta.playerClick?.toJson())
                }
                putExtra(EXTRA_TITLE, meta.title)
                putExtra(EXTRA_META, Profiles.metaToJson(meta).toString())
                putExtra(EXTRA_SEEK, seek)
                putExtra(EXTRA_PL_FIRST, meta.playerIndex == 0)
                putStringArrayListExtra(EXTRA_TRIED, ArrayList(tried)); putExtra(EXTRA_NOTE, note)
                putExtra(EXTRA_CHAIN, chain)
            })
        }

        private fun ClickTarget.toJson() = JSONObject().put("sel", selector).put("tag", tag).put("text", text).put("ord", ordinal).toString()

        fun startPage(ctx: Context, pageUrl: String, episode: ClickTarget?, player: ClickTarget?, title: String? = null) {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java).apply {
                putExtra(EXTRA_URL, pageUrl); putExtra(EXTRA_REFERER, Prefs.baseUrl)
                putExtra(EXTRA_MODE, MODE_PAGE); putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_EP, episode?.toJson()); putExtra(EXTRA_PL, player?.toJson())
            })
        }

        fun start(ctx: Context, url: String, referer: String?, mode: Int, title: String? = null) {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java).apply {
                putExtra(EXTRA_URL, url); putExtra(EXTRA_REFERER, referer)
                putExtra(EXTRA_MODE, mode); putExtra(EXTRA_TITLE, title)
            })
        }
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var cursor: CursorView
    private lateinit var hint: TextView
    private lateinit var overlay: TextView
    private lateinit var nextBox: NextButton
    private lateinit var introBox: TextView
    private lateinit var stillBox: StillBox
    /** Épisodes enchaînés sans que personne ne touche à la télécommande, à l'écran ou au téléphone. */
    private var chain = 0
    private var driverStarted = false
    private var meta: WatchMeta? = null
    private var seekTo = 0.0
    private var seekDone = false
    @Volatile private var lastPos = 0.0
    @Volatile private var lastDur = 0.0
    private var lastSaved = 0L
    private var pageUrl = ""
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    private var mode = MODE_VIDEO
    private val isVidora by lazy { meta?.playerName == com.tvstream.app.data.Tmdb.VIDORA_NAME || Uri.parse(startUrl).host?.endsWith("vidora.ac") == true }
    private val isFluxora by lazy { com.tvstream.app.data.Tmdb.isFluxoraName(meta?.playerName) || Uri.parse(startUrl).host?.endsWith(com.tvstream.app.data.Tmdb.FLUXORA_HOST) == true }
    // lecteurs d'embed « propres » (Vidora, Fluxora) : balise vidéo toujours présente, sources sur plusieurs serveurs →
    // réussite mesurée sur la vraie lecture, pas de blocage pub strict, message d'indisponibilité dédié
    private val isEmbed get() = isVidora || isFluxora
    private val isTv = com.tvstream.app.BuildConfig.IS_TV
    private var startUrl = ""
    private val allowedHosts = HashSet<String>()
    private var loadStartedAt = 0L
    private var firstLoadDone = false
    @Volatile private var mainHost: String? = null
    /** Hôtes des lecteurs chargés dans cette session (ex. vidara.to → vabiou.com), copie thread-safe. */
    @Volatile private var trustedHosts: List<String> = emptyList()

    /** Appelé depuis plusieurs fils (réseau de la WebView, pont JS, interface). */
    @Synchronized private fun trustHost(host: String?) {
        if (!host.isNullOrEmpty() && host !in trustedHosts) trustedHosts = trustedHosts + host
    }
    @Volatile private var videoDetected = false
    private val ui = Handler(Looper.getMainLooper())
    private val playing get() = mode == MODE_VIDEO || mode == MODE_THEATER
    private val hideCursor = Runnable { if (playing && videoDetected) cursor.shown = false }
    private val hideHint = Runnable { hint.visibility = View.GONE }

    private val injectJs by lazy { "window.__tvEnhance=${Prefs.sharpen};window.__tvIsTv=$isTv;window.__tvFluxoraOn=$isFluxora;" + assets.open("inject.js").bufferedReader().use { it.readText() } }
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main + kotlinx.coroutines.SupervisorJob())

    /** Plein écran total : sous l'encoche / la caméra et sans barres système (sinon la vidéo est décalée). */
    private fun immersive() {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()

        startUrl = intent.getStringExtra(EXTRA_URL) ?: return finish()
        current = java.lang.ref.WeakReference(this)
        // toute la TV pour le film : pages de recherche préparées libérées, Wi-Fi sans économie d'énergie
        com.tvstream.app.data.WebSearch.releaseAll()
        wifiLock = runCatching {
            @Suppress("DEPRECATION")
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "arasaka:lecture")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        mode = intent.getIntExtra(EXTRA_MODE, MODE_VIDEO)
        pageUrl = startUrl
        val referer = intent.getStringExtra(EXTRA_REFERER)
        meta = intent.getStringExtra(EXTRA_META)?.let { runCatching { Profiles.metaFromJson(JSONObject(it)) }.getOrNull() }
        seekTo = intent.getDoubleExtra(EXTRA_SEEK, 0.0)
        // présence Discord (si activée) : titre et épisode seulement
        presenceId = meta?.takeIf { mode != MODE_WEB }?.let { com.tvstream.app.discord.DiscordPresence.watching(it) } ?: 0L

        listOf(startUrl, referer, Prefs.baseUrl).forEach { u -> Uri.parse(u ?: "").host?.let { allowedHosts += it } }

        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        web = WebView(this)
        cursor = CursorView(this)
        hint = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); textSize = 16f
            setBackgroundColor(0xCC000000.toInt()); setPadding(32, 18, 32, 18)
            text = when {
                !isTv -> "Double appui à droite / à gauche : ±10 s · Touche la vidéo pour lire / mettre en pause"
                mode != MODE_WEB -> "OK : lecture/pause · ◀ ▶ : ±10 s · ▼ : boutons du lecteur (qualité, sous-titres…) · Retour : quitter"
                else -> "Flèches : curseur · OK : clic · Retour : page précédente"
            }
        }
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); textSize = 22f; gravity = android.view.Gravity.CENTER
            setBackgroundColor(0xFF000000.toInt()); text = intent.getStringExtra(EXTRA_NOTE) ?: "Chargement du lecteur…"
            visibility = if (mode == MODE_PAGE) View.VISIBLE else View.GONE
        }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(cursor, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 48 })
        nextBox = NextButton(this).apply { setOnClickListener { launchNext() } }
        root.addView(nextBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { bottomMargin = (resources.displayMetrics.heightPixels * 0.17f).toInt(); marginEnd = 64 })
        chain = intent.getIntExtra(EXTRA_CHAIN, 0)
        stillBox = StillBox(this, isTv, { launchNext() }, { finish() })
        root.addView(stillBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { bottomMargin = (resources.displayMetrics.heightPixels * 0.1f).toInt(); marginEnd = 64 })
        introBox = TextView(this).apply {
            setTextColor(0xFF14161B.toInt()); textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFF4EFE6.toInt()); cornerRadius = 28 * resources.displayMetrics.density }
            val d = resources.displayMetrics.density
            setPadding((26 * d).toInt(), (14 * d).toInt(), (26 * d).toInt(), (14 * d).toInt())
            visibility = View.GONE
            setOnClickListener { introOk() }
        }
        root.addView(introBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { bottomMargin = (resources.displayMetrics.heightPixels * 0.17f).toInt(); marginEnd = 64 })
        setContentView(root)
        ui.postDelayed(hideHint, 6000)

        cursor.shown = mode == MODE_WEB && isTv     // téléphone : on touche directement, pas de curseur

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)          // → onCreateWindow appelé… et refusé
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            // se présenter comme Chrome Android (sans « ; wv » ni « Version/4.0 ») : certains hébergeurs refusent les WebView
            userAgentString = if (Prefs.desktopUa) Http.DESKTOP_UA else Http.chromeUa(userAgentString)
        }
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        // ne pas envoyer « X-Requested-With: com.tvstream.app » (trahit une app → « fichier supprimé »)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
        }
        web.isFocusable = true
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        web.addJavascriptInterface(Bridge(), "TvBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, injectJs, setOf("*"))
        }

        web.webViewClient = Client()
        web.webChromeClient = Chrome()

        loadStartedAt = SystemClock.elapsedRealtime()
        if (mode == MODE_FRAME && referer != null) {
            // le lecteur est dans une iframe, avec la fiche comme page parente (Referer + contexte identiques au site)
            Uri.parse(startUrl).host?.let { h -> trustHost(h); allowedHosts += h }
            // Vidora : son serveur (hls.lol) fournit les sources et la vidéo, sinon « No streams found »
            if (Uri.parse(startUrl).host?.endsWith("vidora.ac") == true) VIDORA_HOSTS.forEach { trustHost(it) }
            mode = MODE_THEATER
            playerSrc = startUrl
            overlay.visibility = View.VISIBLE
            val html = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{position:fixed;inset:0;width:100vw;height:100vh;border:0}</style>
                </head><body><iframe data-tvtheater="1" src="${startUrl.replace("\"", "%22")}" allowfullscreen allow="autoplay; fullscreen; encrypted-media"></iframe></body></html>"""
            web.loadDataWithBaseURL(referer, html, "text/html", "utf-8", null)
            // Fluxora : on garde « Chargement du lecteur… » pendant l'ouverture automatique de la pub en fond
            // (sinon son gate « Lire maintenant » apparaîtrait) ; on laisse un peu plus de temps au déblocage.
            if (!isFluxora) ui.postDelayed({ if (!videoDetected) overlay.visibility = View.GONE }, 4000)
            ui.postDelayed({ if (mode == MODE_THEATER && !videoDetected && !deadLink) stuck() }, if (isFluxora) 45_000 else 35_000)
        } else {
            val headers = HashMap<String, String>()
            if (referer != null) headers["Referer"] = referer
            web.loadUrl(startUrl, headers)
        }
    }

    // ------------------------------------------------------------ JS bridge
    inner class Bridge {
        @JavascriptInterface
        fun onPlayerUrl(url: String) { ui.post { onPlayerResolved(url) } }

        /**
         * Adresse réelle du lecteur, donnée par sa page avant qu'elle charge ses scripts. Une redirection HTTP
         * (vvide0.com → playmogo.com) n'est pas signalée par shouldInterceptRequest : sans ça, tout y était bloqué.
         */
        @JavascriptInterface
        fun onFrameHost(host: String) { trustHost(host) }

        @JavascriptInterface
        fun onVideo(present: Boolean) {
            if (!present) return
            // pendant le pilotage, c'est le lecteur par défaut de la page : ignoré
            if (mode == MODE_PAGE) return
            android.util.Log.i("TVStream", "VIDEO_OK mode=$mode")
            videoDetected = true
            ui.post {
                if (playing) { cursor.shown = false; js("theater", 1) }
                if (isFluxora) js("fluxStop")      // vidéo lancée : stoppe l'auto-clic du gate Fluxora
                overlay.visibility = View.GONE
                if (seekTo > 5 && !seekDone) {
                    seekDone = true; jumps.reset()
                    ui.postDelayed({ js("seekTo", seekTo.toInt()) }, 1200)
                    ui.postDelayed({ if (lastPos < seekTo - 20) js("seekTo", seekTo.toInt()) }, 4000)
                    toast("Reprise à ${fmt(seekTo)}")
                }
            }
        }

        @JavascriptInterface
        fun onProgress(pos: Double, dur: Double) {
            if (dur <= 0 || dur.isNaN() || dur.isInfinite()) return
            if (mode == MODE_PAGE) return
            if (pos != prevPos) { prevPos = pos; lastMoveAt = SystemClock.elapsedRealtime() }
            lastPos = pos; lastDur = dur
            if (pos > 1) recordOutcome(true)      // réussite seulement quand la vidéo avance (une balise vidéo peut rester vide)
            ui.post {
                // répété à chaque fois : la page du lecteur peut se recharger en cours de film
                if (isFluxora && pos > 1) js("fluxClean")
                maybeSave(false)
                loadMarks(dur)
                trackIntro(pos, dur)
                trackNext(pos, dur)
                if (pos >= dur - 2.5) { nextEnded = true; stillAtEnd() }      // certains lecteurs ne signalent pas la fin
                val at = com.tvstream.app.ui.nextCountdownAt(dur)
                if (dur > 300 && pos >= at) startNextCountdown()
                else if ((nextState == 1 || (nextState == 3 && !nextEnded)) && pos < at - 3) cancelCountdown()      // revenu en arrière

            }
        }

        /** Appui natif aux coordonnées CSS d'un élément de la page (isTrusted = true côté site). */
        @JavascriptInterface
        fun tapCss(x: Double, y: Double, cssWidth: Double) {
            ui.post {
                val k = if (cssWidth > 0) web.width / cssWidth else 1.0
                android.util.Log.i("TVStream", "tap natif css=($x,$y) → (${x * k},${y * k})")
                tap((x * k).toFloat(), (y * k).toFloat())
            }
        }

        /** Navigation à la télécommande : élément entouré (survol), bouton validé (clic), début / fin. */
        @JavascriptInterface
        fun onNav(type: String, x: Double, y: Double, cssWidth: Double) {
            ui.post {
                val k = if (cssWidth > 0) web.width / cssWidth else 1.0
                val px = (x * k).toFloat(); val py = (y * k).toFloat()
                if (type != "focus") android.util.Log.i("TVStream", "NAV $type ($px,$py)")
                when (type) {
                    "on" -> { navAsked = false; navOn = true; ui.removeCallbacks(navAlive); ui.postDelayed(navAlive, 1000) }
                    "focus" -> if (navOn) { navX = px; navY = py; hover(px, py) }
                    "click" -> if (navOn) { hover(px, py); tap(px, py) }
                    "toggle" -> if (navOn) tap(root.width / 2f, root.height / 2f)      // lecture / pause, comme OK
                    "off" -> navEnd()
                    "none" -> if (navAsked) { navAsked = false; moveCursor(0f, 1f) }
                }
            }
        }

        /** Bouton plein écran du lecteur appuyé pendant la lecture : on quitte la vidéo (position enregistrée). */
        @JavascriptInterface
        fun onFullscreenExit() {
            ui.post {
                if (!playing) return@post
                android.util.Log.i("TVStream", "FULLSCREEN_EXIT")
                maybeSave(true); finish()
            }
        }

        @JavascriptInterface
        fun onEnded() { ui.post { nextEnded = true; stillAtEnd(); startNextCountdown() } }

        @JavascriptInterface
        fun onPaused(paused: Boolean) { ui.post { nextPaused = paused } }

        /** Fluxora : ouvrir la pub du gate dans une WebView invisible (débloque la lecture sans la montrer). */
        @JavascriptInterface
        fun onAdOpen(url: String) { ui.post { loadAdInBackground(url) } }

        @JavascriptInterface
        fun onVideoHost(host: String, duration: Double) { if (mode != MODE_PAGE) android.util.Log.i("TVStream", "VIDEO_HOST $host dur=$duration") }

        /** « Media could not be loaded » : balise vidéo présente mais aucune lecture possible. */
        @JavascriptInterface
        fun onMediaError() {
            ui.post {
                if (!playing || isEmbed || lastPos > 0 || deadLink || switching) return@post
                android.util.Log.i("TVStream", "MEDIA_ERROR")
                deadLink = true; videoDetected = false
                recordOutcome(false)
                switchPlayer { toast("Ce lecteur n'arrive pas à lire la vidéo : choisis un autre lecteur") }
            }
        }

        @JavascriptInterface
        fun onDead() {
            if (mode == MODE_PAGE) return
            playerDead()
        }
    }

    /** Page du lecteur (iframe), et celles que le réseau a refusées : inutile d'attendre une vidéo. */
    private var playerSrc = ""
    private val failedFrames = HashSet<String>()

    /** Hébergeur fermé, son domaine est en vente (Evoload → parklogic.com, même chemin) : inutile d'attendre 35 s. */
    private fun parked(path: String) = ui.post { parkedPaths += path; if (playing && Uri.parse(playerSrc).path == path) playerDead() }
    private val parkedPaths = HashSet<String>()

    private fun frameFailed(url: String) = ui.post { failedFrames += url; if (url == playerSrc && playing) playerDead() }

    private fun playerDead() {
        android.util.Log.i("TVStream", "PLAYER_DEAD mode=$mode")
        run {
            if ((videoDetected && !isEmbed) || deadLink || switching) return
            deadLink = true
            // confirmation : toujours aucune vidéo 4 s plus tard → vraiment mort
            ui.postDelayed({
                if (videoDetected && !(isEmbed && lastDur <= 0)) { deadLink = false; return@postDelayed }
                recordOutcome(false)
                switchPlayer {
                    toast(when {
                        isFluxora -> "Fluxora n'a pas (encore) ce titre dans cette langue : choisis un autre lecteur"
                        isVidora -> "Vidora n'a pas (encore) ce titre : choisis un autre lecteur"
                        else -> "Lecteur indisponible (vidéo supprimée chez l'hébergeur) : choisis un autre lecteur"
                    })
                    ui.postDelayed({ if (!videoDetected || isEmbed) finish() }, 3500)
                }
            }, 4000)
        }
    }

    // ------------------------------------------------------------ WebViewClient (adblock)
    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url
            val scheme = url.scheme ?: ""
            if (scheme != "http" && scheme != "https") return true      // intent://, market:// …
            val host = url.host ?: return true
            if (AdBlocker.isBlocked(url.toString())) { toast("Pub bloquée : $host"); return true }
            if (allowedHosts.any { AdBlocker.sameSite(it, host) }) return false
            android.util.Log.i("TVStream", "navigation externe $url geste=${request.hasGesture()} firstLoadDone=$firstLoadDone")
            if (!Prefs.adblock) return false
            // redirection automatique de l'hébergeur (avant la fin de son 1er chargement) : tolérée.
            // Jamais pendant le pilotage de la page du site (ses scripts redirigent vers des pubs).
            val early = mode == MODE_VIDEO && !firstLoadDone && SystemClock.elapsedRealtime() - loadStartedAt < 8000
            if (early && !request.hasGesture()) { allowedHosts += host; return false }
            android.util.Log.i("TVStream", "redirection bloquée vers $url (geste=${request.hasGesture()})")
            toast("Redirection bloquée : $host")
            return true
        }

        /** Certificat refusé (la page ou le lecteur ne se chargera pas) : si l'heure de l'appareil est fausse, le dire. */
        override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
            android.util.Log.i("TVStream", "SSL_ERR ${error.primaryError} ${Uri.parse(error.url).host}")
            handler.cancel()
            com.tvstream.app.data.Http.clockWarning()?.let { msg ->
                if (!clockWarned) { clockWarned = true; ui.post { Toast.makeText(this@PlayerActivity, msg, Toast.LENGTH_LONG).show() } }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
            if (!request.isForMainFrame) frameFailed(request.url.toString())
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (!request.isForMainFrame && (response.statusCode in listOf(404, 410) || response.statusCode >= 500)) frameFailed(request.url.toString())
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            android.util.Log.i("TVStream", "page mode=$mode url=$url")
            mainHost = Uri.parse(url).host
            trustHost(mainHost)     // adresse finale, redirections comprises
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(injectJs, null)
        }

        override fun onPageFinished(view: WebView, url: String) {
            // filet de sécurité (anciennes WebView sans DOCUMENT_START_SCRIPT)
            view.evaluateJavascript(injectJs, null)
            firstLoadDone = true
            if (mode == MODE_PAGE && !driverStarted) {
                driverStarted = true
                view.evaluateJavascript(driverJs(), null)
                ui.postDelayed({ if (mode == MODE_PAGE) onPlayerResolved("") }, 32_000)
            } else if (mode == MODE_VIDEO && overlay.visibility == View.VISIBLE) {
                ui.postDelayed({ overlay.visibility = View.GONE }, 600)
            }
            if (mode == MODE_VIDEO) {
                view.evaluateJavascript("(document.title+' '+(document.body?document.body.innerText.slice(0,300):''))") { t ->
                    if (Regex("(?i)404|not found|file (was )?(deleted|removed)|introuvable|n'existe plus|no longer available|video unavailable").containsMatchIn(t ?: "")) {
                        toast("Lecteur indisponible (vidéo supprimée) : Retour et essaie un autre lecteur")
                    }
                }
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url.toString()
            if (request.url.host?.endsWith("parklogic.com") == true) { parked(request.url.path.orEmpty()); return AdBlocker.emptyResponse() }
            if (AdBlocker.isBlocked(u, request.isForMainFrame)) return AdBlocker.emptyResponse()
            // la page ouverte elle-même (site d'animés, nouveau domaine…) : ses images, styles et scripts ne sont pas des pubs.
            // Comparés au seul site de films (Prefs.baseHost), ils étaient tous bloqués → page sans images ni mise en forme.
            if (request.isForMainFrame) trustHost(request.url.host)
            // Vidora / Fluxora : vidéo et sous-titres viennent de nombreux serveurs (vidéo déguisée en .png) → pas de blocage strict,
            // seulement la liste de pubs ci-dessus et les pop-ups / redirections
            if (isEmbed) return null
            if (AdBlocker.isMediaRequest(request.requestHeaders)) return null
            if (mode != MODE_VIDEO && !request.isForMainFrame) {
                // mode web / pilotage : iframes de lecteurs autorisées (et mémorisées), le reste tiers = pub
                val host = request.url.host
                if (request.requestHeaders["Accept"].orEmpty().contains("text/html")) {
                    trustHost(host)
                } else if (AdBlocker.isStrictBlocked(u, Prefs.baseHost, trustedHosts)) {
                    android.util.Log.i("TVStream", "strict(web): $u"); return AdBlocker.emptyResponse()
                }
            }
            if (mode == MODE_VIDEO && !request.isForMainFrame &&
                (AdBlocker.isThirdPartyScript(u, mainHost, trustedHosts) || AdBlocker.isStrictBlocked(u, mainHost, trustedHosts))
            ) { android.util.Log.i("TVStream", "strict: $u"); return AdBlocker.emptyResponse() }
            return AdBlocker.cleanSiteDocument(request)
        }
    }

    // ------------------------------------------------------------ WebChromeClient (popups, plein écran)
    private inner class Chrome : WebChromeClient() {
        /** Sans image d'attente, Android affiche un gros rond gris pendant le chargement → fond noir. */
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565)

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            toast("Pop-up bloquée")
            return false
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
        override fun onPermissionRequest(request: PermissionRequest) { request.deny() }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            customView?.let { onHideCustomView() }
            customView = view; customCallback = callback
            root.addView(view, 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            web.visibility = View.INVISIBLE
        }

        override fun onHideCustomView() {
            customView?.let { root.removeView(it) }
            customView = null
            customCallback?.onCustomViewHidden(); customCallback = null
            web.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------------ pilotage de la page (lecteurs chiffrés)
    private fun driverJs(): String {
        val ep = intent.getStringExtra(EXTRA_EP) ?: "null"
        val pl = intent.getStringExtra(EXTRA_PL) ?: "null"
        val plFirst = intent.getBooleanExtra(EXTRA_PL_FIRST, false)
        return """
        (function(ep, pl, plFirst){
          function norm(t){ return (t||'').replace(/\s+/g,' ').trim(); }
          function find(c){
            if(!c) return null;
            // le sélecteur fait foi : le site renomme les boutons après chargement ("Lecteur HD" → "uqload")
            // classe commençant par un chiffre (« clearfix 1 ») : refusée par le navigateur ; classes de <body> : changées par le site
            var sel=(c.sel||'').replace(/\.-?\d[^.#\s>:\[]*/g,'').replace(/\bbody(\.[\w-]+)+/,'body');
            var e=null; try{ if(sel) e=document.querySelector(sel); }catch(x){}
            if(e && e.tagName.toLowerCase()!==String(c.tag).toLowerCase()) e=null;
            if(!e){ var all=[].filter.call(document.getElementsByTagName(c.tag), function(n){ return norm(n.textContent)===c.text; });
                    e=all[c.ord]||all[0]||null; }
            return e;
          }
          // VRAI appui écran (natif) : le site refuse les clics simulés en JS (lien « expiré »).
          // Avant d'appuyer, on vérifie que c'est bien ce bouton qui est sous le doigt
          // (pubs ou images qui finissent de charger peuvent décaler la page → mauvais lecteur).
          function click(e, tries){ if(!e) return; tries=tries||0;
            try{ e.scrollIntoView({block:'center'}); }catch(x){}
            setTimeout(function(){
              var r=e.getBoundingClientRect();
              if(!(r.width>0 && r.height>0)){ e.click(); return; }
              var x=r.left+r.width/2, y=r.top+r.height/2, hit=document.elementFromPoint(x,y);
              if(hit && hit!==e && !e.contains(hit) && !hit.contains(e) && tries<4){ setTimeout(function(){ click(e, tries+1); }, 500); return; }
              TvBridge.tapCss(x, y, window.innerWidth);
            }, 350); }
          function frameSrc(){ var best=null, ba=-1;
            [].forEach.call(document.querySelectorAll('iframe'), function(f){
              var s=f.getAttribute('src')||''; if(!/^(https?:)?\/\//.test(s)) return;
              var hint=(f.id+' '+f.name+' '+f.className+' '+(f.parentElement?f.parentElement.className:'')).toLowerCase();
              var player=f.hasAttribute('allowfullscreen') || /player|video|embed|host|frame/.test(hint);
              if(!player) return;
              var r=f.getBoundingClientRect(), a=r.width*r.height + (/player/.test(hint)?1e7:0); if(a>ba){ ba=a; best=f.src; } });
            return best; }
          // Anime-Sama : deux listes déroulantes (épisode, lecteur) ; la page va chercher la vidéo elle-même
          if(pl && pl.tag==='select'){
            var ei=parseInt(pl.text,10)||0, li=pl.ord, t=0, set=0, bef=null, skipS=false, lastS=null, stab=0;
            var is=setInterval(function(){
              var E=document.getElementById('selectEpisodes'), L=document.getElementById('selectLecteurs'), s=frameSrc(); t++;
              if(t>95){ clearInterval(is); TvBridge.onPlayerUrl(''); return; }
              if(!E||!L||E.options.length<=ei||L.options.length<=li) return;
              if(s===lastS) stab++; else { stab=0; lastS=s; }
              var there=E.selectedIndex===ei && L.selectedIndex===li;
              if(!set){
                // attendre la vidéo que la page charge toute seule (dernier épisode vu), sinon elle repasserait après notre choix
                if(!((s && stab>=2) || t>20)) return;
                set=1; bef=s; skipS=there && !!s; if(skipS) return;
              } else if(there){
                if(s && stab>=3 && (skipS || s!==bef)){ clearInterval(is); TvBridge.onPlayerUrl(s); }
                return;
              } else if(set>4) return;
              else { set++; skipS=false; bef=s; }
              E.selectedIndex=ei; L.selectedIndex=li; stab=0;
              L.dispatchEvent(new Event('change',{bubbles:true}));
            }, 300);
            return;
          }
          // 1) laisser la page charger son lecteur par défaut AVANT de choisir le nôtre : sinon, sur une connexion
          //    lente, il arrive après notre clic et on le prend pour celui choisi (→ toujours le Lecteur 1)
          setTimeout(function(){
            var beforeEp=frameSrc();
            if(ep) click(find(ep));
            var w=0, prev=null, st=0;
            var wait=setInterval(function(){
              var s=frameSrc(); w++;
              if(s===prev) st++; else { st=0; prev=s; }
              var ready = s && st>=2 && (!ep || s!==beforeEp || w>14);
              if(ready || w>24){ clearInterval(wait); choose(s); }
            }, 300);
            function choose(before){
              // le lecteur demandé est celui que la page a déjà chargé : ne pas recliquer (ça peut invalider le lien)
              var skip = plFirst && before && (!ep || before!==beforeEp);
              if(pl && !skip) click(find(pl));
              // 2) attendre un changement APRÈS notre clic, puis que l'URL soit stable 1,2 s
              var n=0, last=null, stable=0, changed=false;
              var iv=setInterval(function(){
                var s=frameSrc(); n++;
                if(s && s!==before) changed=true;
                if(s===last) stable++; else { stable=0; last=s; }
                var ok = s && stable>=4 && (changed || !pl || skip || n>40);
                if(ok){ clearInterval(iv); TvBridge.onPlayerUrl(s); }
                else if(n>55){ clearInterval(iv); TvBridge.onPlayerUrl(s||''); }
              }, 300);
            }
          }, 1500);
        })($ep, $pl, $plFirst);
        """.trimIndent()
    }

    private fun theaterJs(src: String) = """
        (function(src){
          var fs=[].slice.call(document.querySelectorAll('iframe')), f=null;
          for(var i=0;i<fs.length;i++){ if(fs[i].src===src){ f=fs[i]; break; } }
          if(!f) return 'introuvable';
          f.setAttribute('data-tvtheater','1'); f.setAttribute('allowfullscreen','');
          // arrêter les autres lecteurs (le lecteur par défaut continuait à jouer en fond)
          fs.forEach(function(o){ if(o!==f && o.parentNode){ try{ o.src='about:blank'; }catch(e){} o.parentNode.removeChild(o); } });
          var st=document.createElement('style');
          st.textContent='html,body{overflow:hidden!important;background:#000!important;margin:0!important}'+
            'body *{visibility:hidden!important}'+
            'iframe[data-tvtheater]{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;'+
            'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'+
            'z-index:2147483647!important;border:0!important;margin:0!important;padding:0!important;background:#000!important;transform:none!important}';
          (document.head||document.documentElement).appendChild(st);
          for(var p=f.parentElement;p&&p!==document.documentElement;p=p.parentElement){
            ['transform','filter','contain','perspective'].forEach(function(k){ p.style.setProperty(k,'none','important'); });
          }
          window.scrollTo(0,0);
          return 'ok';
        })(${JSONObject.quote(src)})
    """.trimIndent()

    private fun fmt(sec: Double): String {
        val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
    }

    private fun maybeSave(force: Boolean) {
        val m = meta ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSaved < 10_000) return
        if (lastDur <= 0) return
        lastSaved = now
        // quitté pendant le générique : épisode terminé, la fiche propose le suivant
        Profiles.saveProgress(m, if (isFinishing && (nextBox.shown || stillBox.shown)) lastDur else lastPos, lastDur)
    }

    private fun onPlayerResolved(url: String) {
        if (mode != MODE_PAGE) return
        if (url.isEmpty()) {
            recordOutcome(false)
            switchPlayer {
                mode = MODE_WEB
                overlay.visibility = View.GONE
                cursor.shown = isTv
                toast(if (isTv) "Lecteur non trouvé automatiquement : utilise le curseur" else "Lecteur non trouvé automatiquement : touche-le sur la page")
            }
            return
        }
        if (switching) return
        android.util.Log.i("TVStream", "lecteur résolu : $url")
        playerSrc = url
        if (url in failedFrames || Uri.parse(url).path in parkedPaths) ui.post { playerDead() }
        // L'iframe reste dans la page du site (Referer, cookies, contexte iframe identiques au web)
        mode = MODE_THEATER
        cursor.shown = false
        web.evaluateJavascript(theaterJs(url)) { r ->
            android.util.Log.i("TVStream", "théâtre : $r")
            // les frames déjà chargées pendant le pilotage se re-signalent (vidéo / lien mort)
            js("report"); js("theater", 1)
            ui.postDelayed({ if (!videoDetected) overlay.visibility = View.GONE }, 2500)
            // repli : toujours pas de vidéo au bout de 35 s (et lien pas mort) → page en mode web
            ui.postDelayed({ if (mode == MODE_THEATER && !videoDetected && !deadLink) stuck() }, 35_000)
        }
    }

    private var deadLink = false
    private var outcomeDone = false

    /** Fiabilité de l'hébergeur (★ « recommandé » sur les fiches) : une mesure par lecture. */
    private fun recordOutcome(ok: Boolean) {
        val m = meta ?: return
        synchronized(this) { if (outcomeDone) return; outcomeDone = true }
        val key = com.tvstream.app.data.PlayerStats.keyOf(m.playerName, m.playerUrl)
        if (ok) com.tvstream.app.data.PlayerStats.success(key, SystemClock.elapsedRealtime() - loadStartedAt)
        else com.tvstream.app.data.PlayerStats.failure(key)
    }
    private var clockWarned = false

    // ------------------------------------------------------------ lecteur suivant automatique
    private var switching = false

    /** Aucune vidéo après 35 s : lecteur suivant, et s'il n'y en a plus, la page du site. */
    private fun stuck() { recordOutcome(false); switchPlayer { fallbackToWeb() } }

    /** Ce lecteur ne marche pas : le suivant (même épisode, même langue, même minute), ou `otherwise` quand il n'en reste aucun. */
    private fun switchPlayer(otherwise: () -> Unit) {
        val m = meta
        if (switching || isFinishing) return
        if (m == null || !Prefs.autoPlayer) return otherwise()
        switching = true
        overlay.text = "Ce lecteur ne marche pas.\nRecherche d'un autre…"
        overlay.visibility = View.VISIBLE
        val tried = intent.getStringArrayListExtra(EXTRA_TRIED).orEmpty().toSet() + com.tvstream.app.ui.playerKey(m)
        scope.launch {
            val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { kotlinx.coroutines.withTimeoutOrNull(20_000) { com.tvstream.app.ui.nextPlayerMeta(m, tried) } }.getOrNull()
            }
            if (isFinishing) return@launch
            // la vidéo a fini par démarrer pendant la recherche
            if (videoDetected && !isEmbed) { switching = false; deadLink = false; overlay.visibility = View.GONE; return@launch }
            if (next == null) { switching = false; overlay.visibility = View.GONE; otherwise(); return@launch }
            android.util.Log.i("TVStream", "LECTEUR_SUIVANT ${m.playerName} -> ${next.playerName}")
            startWatch(this@PlayerActivity, next, maxOf(lastPos, seekTo), tried, "${m.playerName ?: "Ce lecteur"} ne marche pas.\nEssai avec ${next.playerName ?: "un autre lecteur"}…", chain)
            finish()
        }
    }

    // ------------------------------------------------------------ passer l'intro
    private class Skip(val what: String, val done: String, val range: com.tvstream.app.data.Intro.Range) { var shown = false }
    private var skips = emptyList<Skip>()           // résumé et intro de cet épisode
    private var skipNow: Skip? = null               // celui que propose le bouton
    private var marksAsked = false
    private var resumed = false
    private var introOffer: com.tvstream.app.data.Intro.Range? = null      // passage sauté à la main, à retenir ?
    private val jumps = JumpWatch()
    private val hideIntro = Runnable { closeIntro() }

    private fun trackIntro(pos: Double, dur: Double) {
        val m = meta ?: return
        if (!Prefs.skipIntro || !m.series || dur < 300 || !playing) return
        // reprise en cours : le tout début passe un instant avant le saut vers la bonne position
        if (seekTo > 5 && !resumed) { if (pos >= seekTo - 20) resumed = true else return }
        val skipped = jumps.at(pos, SystemClock.elapsedRealtime() / 1000.0, dur)
        val s = skips.firstOrNull { !it.shown && pos >= it.range.start - 1 && pos < it.range.end - 6 }
        if (s != null) {
            s.shown = true; introOffer = null; skipNow = s
            if (Prefs.autoSkip) { skipOver(s); toast(s.done) }
            else openIntro(s.what + if (isTv) "  ·  OK" else "", 15_000)
        } else if (introBox.visibility == View.VISIBLE && introOffer == null && skipNow.let { it != null && pos >= it.range.end - 2 }) closeIntro()
        else if (skipped != null && skips.none { kotlin.math.abs(it.range.end - skipped.end) <= 15 }) {
            introOffer = skipped
            openIntro(if (isTv) "Retenir ce passage comme intro ?  ·  OK" else "Retenir ce passage comme intro ?", 10_000)
        }
    }

    /** Résumé, intro et générique de fin de cet épisode : demandés une fois, dès que sa durée est connue. */
    private fun loadMarks(dur: Double) {
        val m = meta ?: return
        if (marksAsked || !m.series || dur < 300 || !playing) return
        marksAsked = true
        scope.launch {
            val k = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.tvstream.app.data.Intro.load(m, dur) }
            android.util.Log.i("TVStream", "PASSAGES résumé=${k.recap} intro=${k.intro} générique=${k.credits} / $dur")
            credits = k.credits
            skips = listOfNotNull(k.recap?.let { Skip("Passer le résumé", "Résumé passé", it) }, k.intro?.let(::introSkip))
        }
    }

    private fun introSkip(r: com.tvstream.app.data.Intro.Range) = Skip("Passer l'intro", "Intro passée", r)

    private fun skipOver(s: Skip) { jumps.reset(); js("seekTo", s.range.end.toInt()) }

    private fun openIntro(text: String, ms: Long) {
        if (nextBox.shown) return
        introBox.text = text
        introBox.visibility = View.VISIBLE
        introBox.alpha = 0f; introBox.translationX = 60f
        introBox.animate().alpha(1f).translationX(0f).setDuration(260).start()
        ui.removeCallbacks(hideIntro); ui.postDelayed(hideIntro, ms)
    }

    private fun closeIntro() {
        ui.removeCallbacks(hideIntro); introBox.visibility = View.GONE; introOffer = null
    }

    private fun introOk() {
        val offer = introOffer; val m = meta ?: return
        if (offer != null) {
            com.tvstream.app.data.Intro.mark(m, offer); skips = listOf(introSkip(offer).apply { shown = true })
            toast("Retenu : le bouton « Passer l'intro » s'affichera sur les autres épisodes")
        } else skipNow?.let(::skipOver)
        closeIntro()
    }

    /** Le plein écran n'a pas pris : on rend la page du site telle quelle, avec le curseur. */
    private fun fallbackToWeb() {
        android.util.Log.i("TVStream", "FALLBACK_WEB")
        recordOutcome(false)
        mode = MODE_WEB
        overlay.visibility = View.GONE
        js("theater", 0)
        web.evaluateJavascript("""
            (function(){
              document.querySelectorAll('style').forEach(function(st){ if(st.textContent.indexOf('data-tvtheater')>=0) st.remove(); });
              var f=document.querySelector('iframe[data-tvtheater]');
              if(f){ f.removeAttribute('data-tvtheater'); f.scrollIntoView({block:'center'}); }
            })()
        """.trimIndent(), null)
        if (isTv) { cursor.shown = true; cursor.center() }
        toast(if (isTv) "Ce lecteur ne démarre pas en plein écran : mode web activé (curseur)" else "Ce lecteur ne démarre pas en plein écran : page web affichée")
    }

    // ------------------------------------------------------------ Fluxora : pub ouverte en fond, invisible
    private val adWebs = java.util.concurrent.CopyOnWriteArrayList<WebView>()
    private var adOpenCount = 0

    /**
     * Le gate Fluxora ne libère la vidéo qu'après l'ouverture d'une pub dans un nouvel onglet (il vérifie l'ouverture
     * côté serveur). On la charge dans une WebView 1×1 invisible, filtrée par l'adblock et détruite après quelques
     * secondes : le serveur enregistre l'ouverture, la lecture se débloque, l'utilisateur ne voit jamais la pub.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun loadAdInBackground(url: String) {
        if (!isFluxora || isFinishing || isDestroyed) return
        if (adOpenCount >= 4) return      // garde-fou : certains titres demandent 2-3 ouvertures
        adOpenCount++
        android.util.Log.i("TVStream", "pub Fluxora en fond : $url")
        val w = runCatching { WebView(this) }.getOrNull() ?: return
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true      // aucun son de pub
            userAgentString = web.settings.userAgentString
        }
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean = false
            override fun onJsAlert(view: WebView, u: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
            override fun onJsConfirm(view: WebView, u: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (AdBlocker.isBlocked(request.url.toString(), request.isForMainFrame)) return AdBlocker.emptyResponse()
                return null
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.scheme ?: ""
                return s != "http" && s != "https"       // bloque intent:// market:// etc.
            }
        }
        root.addView(w, 0, FrameLayout.LayoutParams(1, 1))
        w.alpha = 0f
        adWebs.add(w)
        val referer = Uri.parse(startUrl).let { "${it.scheme ?: "https"}://${it.host}/" }
        runCatching { w.loadUrl(url, hashMapOf("Referer" to referer)) }
        ui.postDelayed({ destroyAdWeb(w) }, 7000)
    }

    private fun destroyAdWeb(w: WebView) {
        adWebs.remove(w)
        runCatching {
            (w.parent as? ViewGroup)?.removeView(w)
            w.stopLoading(); w.loadUrl("about:blank"); w.destroy()
        }
    }

    // ------------------------------------------------------------ télécommande
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) {
            return when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_BACK -> true
                else -> super.dispatchKeyEvent(event)
            }
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        chain = 0
        if (mode == MODE_PAGE) { if (code == KeyEvent.KEYCODE_BACK) finish(); return true }
        if (stillBox.shown) when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { stillBox.move(code == KeyEvent.KEYCODE_DPAD_RIGHT); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (event.repeatCount == 0) stillBox.ok(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (event.repeatCount == 0) launchNext(); return true }
            KeyEvent.KEYCODE_BACK -> { if (event.repeatCount == 0) finish(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return true
        }
        // flèche bas : boutons du lecteur (pause…), OK y sert alors à valider
        if (nextBox.shown && !navOn && !cursor.shown) when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (event.repeatCount == 0) launchNext(); return true }
            KeyEvent.KEYCODE_BACK -> { if (event.repeatCount == 0) finish(); return true }
        }
        else if (introBox.visibility == View.VISIBLE && !navOn && !cursor.shown) when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (event.repeatCount == 0) introOk(); return true }
            KeyEvent.KEYCODE_BACK -> { if (event.repeatCount == 0) closeIntro(); return true }
        }

        if (navOn) {
            navLast = SystemClock.elapsedRealtime()
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> { js("navMove", 0); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { js("navMove", 1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { js("navMove", 2); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { js("navMove", 3); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (event.repeatCount == 0) js("navOk"); return true }
                KeyEvent.KEYCODE_BACK -> { if (event.repeatCount == 0) js("navBack"); return true }
            }
        }

        val step = (14f + event.repeatCount * 6f).coerceAtMost(70f) * resources.displayMetrics.density / 2f
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (isVidora) remote("toggle", 0) else js("toggle"); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { js("play"); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { js("pause"); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { js("seek", 30); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { js("seek", -30); return true }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount > 0) return true
                when {
                    cursor.shown -> tap(cursor.cx, cursor.cy)
                    // plein écran : vrai appui au centre (le lecteur démarre / se met en pause comme au doigt)
                    mode == MODE_THEATER -> tap(root.width / 2f, root.height / 2f)
                    videoDetected -> js("toggle")
                    else -> tap(root.width / 2f, root.height / 2f)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (playing && videoDetected && !cursor.shown) { js("seek", 10 * dir); return true }
                moveCursor(dir * step, 0f); return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (isTv && playing && videoDetected && !cursor.shown) {
                    navLast = SystemClock.elapsedRealtime()
                    if (event.repeatCount == 0) navStart()
                    return true
                }
                moveCursor(0f, dir * step); return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (event.repeatCount > 0) return true
                when {
                    customView != null -> web.webChromeClient?.onHideCustomView()
                    playing && cursor.shown && videoDetected -> cursor.shown = false
                    mode == MODE_WEB && web.canGoBack() -> web.goBack()
                    else -> finish()
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------ télécommande : de bouton en bouton dans le lecteur
    private var navOn = false
    private var navAsked = false
    private var navX = 0f
    private var navY = 0f
    private var navLast = 0L
    private var hoverFlip = false

    /** Les lecteurs cachent leurs boutons sans mouvement : petit survol régulier tant qu'on navigue ; arrêt après 12 s sans touche. */
    private val navAlive = object : Runnable {
        override fun run() {
            if (!navOn) return
            // la page décide : un menu ouvert reste affiché (sinon Retour quittait le film au lieu de fermer le menu)
            val idle = SystemClock.elapsedRealtime() - navLast
            if (idle > 90_000) { js("navOff"); navEnd(); return }
            if (idle > 12_000) js("navIdle")
            hoverFlip = !hoverFlip
            hover(navX + (if (hoverFlip) 1f else 0f), navY)
            ui.postDelayed(this, 1000)
        }
    }

    private fun navEnd() { navOn = false; navAsked = false; ui.removeCallbacks(navAlive) }

    private fun navStart() {
        if (navAsked) return
        navAsked = true
        // fait apparaître les boutons, puis la page choisit le premier
        hover(root.width / 2f, root.height / 2f); hover(root.width / 2f + 12f, root.height / 2f + 12f)
        ui.postDelayed({ js("navOn") }, 250)
        // lecteur sans boutons reconnus : curseur, comme avant
        ui.postDelayed({ if (navAsked && !navOn) { navAsked = false; moveCursor(0f, 1f) } }, 2500)
    }

    private fun hover(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val pp = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val pc = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0f; size = 1f })
        val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_HOVER_MOVE, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0)
        (customView ?: web).dispatchGenericMotionEvent(e)
        e.recycle()
    }

    private fun moveCursor(dx: Float, dy: Float) {
        if (!cursor.shown) { cursor.shown = true; if (cursor.cx == 0f) cursor.center() }
        cursor.moveBy(dx, dy)
        // défilement en bord d'écran
        val edge = 40 * resources.displayMetrics.density
        if (customView == null) {
            if (dy > 0 && cursor.cy >= root.height - edge) web.evaluateJavascript("window.scrollBy(0, ${(dy * 3).toInt()})", null)
            if (dy < 0 && cursor.cy <= edge) web.evaluateJavascript("window.scrollBy(0, ${(dy * 3).toInt()})", null)
        }
        ui.removeCallbacks(hideCursor)
        ui.postDelayed(hideCursor, 3500)
    }

    private fun tap(x: Float, y: Float) {
        val target: View = customView ?: web
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
        target.dispatchTouchEvent(down)
        target.dispatchTouchEvent(up)
        down.recycle(); up.recycle()
    }

    // ------------------------------------------------------------ téléphone : double appui à droite / à gauche = ±10 s
    private var heldDown: MotionEvent? = null      // premier appui retenu, le temps de savoir s'il y en a un second
    private var heldUp = false
    private var tapSide = 0
    private var seekTaps = 0
    private var lastSeekTap = 0L
    private var swallow = false
    private val seekRipple by lazy {
        SeekRipple(this).also { root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    }
    private val endSeekTaps = Runnable { seekTaps = 0 }

    /** L'appui retenu n'était pas un double appui : on le rend au lecteur. */
    private val releaseHeld = Runnable {
        val d = heldDown ?: return@Runnable
        heldDown = null
        super.dispatchTouchEvent(d)
        if (heldUp) {
            val u = MotionEvent.obtain(d.downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, d.x, d.y, 0).apply { source = d.source }
            super.dispatchTouchEvent(u); u.recycle()
        }
        d.recycle()
    }

    /** -1 = côté gauche, 1 = côté droit, 0 = ailleurs (milieu, barre du bas, haut). */
    private fun sideOf(e: MotionEvent): Int {
        val x = e.x / root.width; val y = e.y / root.height
        if (y < 0.15f || y > 0.80f) return 0
        return if (x < 0.36f) -1 else if (x > 0.64f) 1 else 0
    }

    private fun seekTap(side: Int, x: Float, y: Float) {
        if (lastDur <= 0) return
        lastSeekTap = SystemClock.uptimeMillis()
        seekTaps = if (seekTaps != 0 && (seekTaps > 0) == (side > 0)) seekTaps + side else side
        js("seek", 10 * side)
        seekRipple.play(side, kotlin.math.abs(seekTaps) * 10, x, y)
        ui.removeCallbacks(endSeekTaps); ui.postDelayed(endSeekTaps, 800)
    }

    private fun touches(v: View, e: MotionEvent) = v.visibility == View.VISIBLE && e.x >= v.left && e.x <= v.right && e.y >= v.top && e.y <= v.bottom

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) chain = 0
        if (isTv || !playing || !videoDetected || stillBox.shown) return super.dispatchTouchEvent(e)
        // boutons « Passer l'intro » et « Épisode suivant » : appui direct, sans attendre un éventuel double appui
        if (e.actionMasked == MotionEvent.ACTION_DOWN && heldDown == null && (touches(introBox, e) || touches(nextBox, e))) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val side = sideOf(e)
                val again = side != 0 && side == tapSide
                // second appui du même côté, ou appuis suivants (chacun ajoute 10 s)
                if (again && (heldDown != null || SystemClock.uptimeMillis() - lastSeekTap < 700)) {
                    ui.removeCallbacks(releaseHeld); heldDown?.recycle(); heldDown = null
                    swallow = true; seekTap(side, e.x, e.y)
                    return true
                }
                if (heldDown != null) { ui.removeCallbacks(releaseHeld); releaseHeld.run() }
                tapSide = side
                if (side == 0) return super.dispatchTouchEvent(e)
                heldDown = MotionEvent.obtain(e); heldUp = false
                ui.postDelayed(releaseHeld, 270)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swallow) { swallow = false; return true }
                if (heldDown != null) { heldUp = true; return true }
            }
            else -> {
                if (swallow) return true
                heldDown?.let { d ->
                    // glissement ou deuxième doigt : geste normal, rendu tout de suite au lecteur
                    val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
                    if (e.pointerCount == 1 && kotlin.math.hypot(e.x - d.x, e.y - d.y) < slop) return true
                    ui.removeCallbacks(releaseHeld); releaseHeld.run()
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun js(cmd: String, value: Int = 0) {
        web.evaluateJavascript("window.__tvBroadcast && window.__tvBroadcast('$cmd', $value)", null)
    }

    private var lastToast = 0L
    private fun toast(msg: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToast < 1500) return
        lastToast = now
        ui.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onPause() { maybeSave(true); super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }

    /** Commande venue du téléphone (Caster). */
    fun remote(cmd: String, value: Int) {
        chain = 0
        if (stillBox.shown && cmd in listOf("toggle", "play_")) { launchNext(); return }
        // Vidora relance la vidéo si on la met en pause par script : vrai appui au centre, comme le doigt
        val playingNow = SystemClock.elapsedRealtime() - lastMoveAt < 4500
        if (isVidora && cmd in listOf("toggle", "pause", "play_")) {
            if (cmd == "toggle" || (cmd == "pause" && playingNow) || (cmd == "play_" && !playingNow)) tap(root.width / 2f, root.height / 2f)
            return
        }
        when (cmd) {
            "stop" -> { maybeSave(true); finish() }
            "play_" -> js("play")
            else -> js(cmd, value)
        }
    }

    @Volatile private var lastMoveAt = 0L
    @Volatile private var prevPos = -1.0

    fun remoteStatus(): JSONObject = JSONObject().put("active", true).put("title", meta?.title ?: title?.toString())
        .put("episode", meta?.episode).put("player", meta?.playerName)
        .put("pos", lastPos).put("dur", lastDur).put("video", videoDetected)
        .put("playing", SystemClock.elapsedRealtime() - lastMoveAt < 4500)

    // ------------------------------------------------------------ épisode suivant : bouton au générique, puis compte à rebours
    private var nextState = 0          // 0 = rien ou bouton du générique, 1 = compte à rebours, 2 = lancé / dernier épisode, 3 = « Tu regardes encore ? »
    private var nextMeta: WatchMeta? = null
    private var nextNone = false       // dernier épisode disponible
    private var nextJob: kotlinx.coroutines.Job? = null
    private var nextTry = 0L
    private var nextEnded = false
    private var nextPaused = false     // en pause avant la fin : le compte à rebours attend
    private var countdown = COUNTDOWN
    private var credits: Double? = null


    private val canNext get() = meta?.let { it.series && it.episodeIndex >= 0 } == true && playing

    private fun trackNext(pos: Double, dur: Double) {
        if (!canNext || dur < 300 || nextState != 0) return
        val at = com.tvstream.app.ui.nextOfferAt(dur, credits)
        if (pos >= at - 45) findNext()
        if (pos < at - 1) nextBox.hide()      // revenu en arrière
        else if (nextMeta != null) {
            if (introBox.visibility == View.VISIBLE) closeIntro()
            nextBox.show("Épisode suivant" + if (isTv) "  ·  OK" else "")
        }
    }

    /** Cherche l'épisode suivant ; sans réseau, nouvel essai un peu plus tard. */
    private fun findNext() {
        val m = meta ?: return
        val now = SystemClock.elapsedRealtime()
        if (nextMeta != null || nextNone || nextJob?.isActive == true || (nextTry > 0 && now - nextTry < 10_000 && nextState != 1)) return
        nextTry = now
        nextJob = scope.launch {
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.tvstream.app.ui.nextEpisodeMeta(m) } }
                .onSuccess { nextMeta = it; nextNone = it == null }
            if (nextMeta == null && nextState == 1) stopCountdown()
        }
    }

    private fun stopCountdown() {
        nextState = 2; ui.removeCallbacks(tickNext); nextBox.hide()
        toast(if (nextNone) "Dernier épisode disponible" else "Épisode suivant introuvable")
    }

    private fun cancelCountdown() {
        ui.removeCallbacks(tickNext); ui.removeCallbacks(nobody); nextBox.hide(); stillBox.hide()
        nextState = 0; nextEnded = false; countdown = COUNTDOWN
    }

    private val tickNext = object : Runnable {
        override fun run() {
            if (nextState != 1) return
            if (nextPaused && !nextEnded) { ui.postDelayed(this, 500); return }
            val m = nextMeta
            if (m != null && chain >= ASK_AFTER && Prefs.askStill) { askStill(m); return }
            if (m != null && countdown <= 0) { launchNext(auto = true); return }
            if (m == null) nextBox.show("Épisode suivant…")
            else {
                nextBox.show("${episodeLabel(m)} dans $countdown s" + if (isTv) "  ·  OK" else "", 1f - countdown / COUNTDOWN.toFloat())
                countdown--
            }
            ui.postDelayed(this, 1000)
        }
    }

    private fun episodeLabel(m: WatchMeta) = m.episode?.replace(Regex("(?i)^[ée]pisode"), "Épisode") ?: "Épisode suivant"

    /** Personne n'a répondu : la vidéo se ferme, la reprise propose l'épisode suivant. */
    private val nobody = Runnable { if (stillBox.shown) finish() }

    private fun askStill(m: WatchMeta) {
        nextState = 3
        nextBox.hide(); stillBox.show(episodeLabel(m))
        android.util.Log.i("TVStream", "TU_REGARDES_ENCORE $chain")
        ui.postDelayed(nobody, STILL_WAIT)
        if (nextEnded) stillAtEnd()
    }

    /** Question sans réponse à la fin de l'épisode : la vidéo ne recommence pas et l'écran peut se mettre en veille. */
    private fun stillAtEnd() {
        if (nextState != 3) return
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!isVidora) js("pause")
    }

    private fun startNextCountdown() {
        if (nextState != 0 || !Prefs.autoNext || !canNext) return
        nextState = 1
        closeIntro()
        if (nextNone) { stopCountdown(); return }
        findNext()
        ui.post(tickNext)
    }

    private fun launchNext(auto: Boolean = false) {
        val nm = nextMeta ?: return
        if (nextState == 2) return
        nextState = 2
        android.util.Log.i("TVStream", "EPISODE_SUIVANT ${nm.episode}")
        startWatch(this, nm, 0.0, chain = if (auto) chain + 1 else 0)
        finish()                    // onPause : l'épisode actuel est enregistré comme terminé (bouton affiché)
    }
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    private var presenceId = 0L

    override fun onDestroy() {
        com.tvstream.app.discord.DiscordPresence.stopped(presenceId)
        runCatching { wifiLock?.release() }
        scope.cancel()
        if (current?.get() === this) current = null
        ui.removeCallbacksAndMessages(null)
        adWebs.toList().forEach { destroyAdWeb(it) }
        (web.parent as? ViewGroup)?.removeView(web)
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }
}
