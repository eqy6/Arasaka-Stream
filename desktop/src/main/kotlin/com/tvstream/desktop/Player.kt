package com.tvstream.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.tvstream.app.adblock.AdBlocker
import com.tvstream.app.data.ClickTarget
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.WatchMeta
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Ce qu'il faut lire : page du site à piloter (lecteur chiffré) ou lien direct d'un lecteur. */
data class PlayRequest(
    val title: String,
    val pageUrl: String,                 // fiche (ou page de l'épisode)
    val directUrl: String? = null,       // lien direct du lecteur (animés, Vidora…)
    val episodeClick: ClickTarget? = null,
    val playerClick: ClickTarget? = null,
    val playerFirst: Boolean = false,
    val label: String = "",
    val meta: WatchMeta? = null,         // pour la reprise / l'épisode suivant (profil)
    val seek: Double = 0.0,
) {
    companion object {
        /** Même logique que la TV (PlayerActivity.startWatch). */
        fun of(meta: WatchMeta, seek: Double = 0.0): PlayRequest {
            val label = meta.playerName.orEmpty()
            val title = meta.title + (meta.episode?.let { "  ·  $it" } ?: "")
            val direct = meta.playerUrl?.takeIf { meta.playerClick == null }
            return if (direct != null) PlayRequest(title, meta.pageUrl, directUrl = direct, label = label, meta = meta, seek = seek)
            else PlayRequest(title, meta.episodePage ?: meta.pageUrl,
                episodeClick = if (meta.episodePage != null) null else meta.episodeClick, playerClick = meta.playerClick,
                playerFirst = meta.playerIndex == 0, label = label, meta = meta, seek = seek)
        }
    }
}

/** Navigateur installé (Edge, Chrome, Brave) : il lit le H.264 des lecteurs, contrairement au Chromium libre. */
object Browser {
    fun exe(): File? {
        val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
        val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
        val local = System.getenv("LOCALAPPDATA") ?: ""
        val edge = listOf("$pf86\\Microsoft\\Edge\\Application\\msedge.exe", "$pf\\Microsoft\\Edge\\Application\\msedge.exe").map(::File)
        // Edge « allégé » : msedge.exe seulement dans EdgeCore\<version>
        val core = File("$pf86\\Microsoft\\EdgeCore").listFiles()?.sortedByDescending { it.name }?.map { File(it, "msedge.exe") }.orEmpty()
        val others = listOf(
            "$pf\\Google\\Chrome\\Application\\chrome.exe", "$pf86\\Google\\Chrome\\Application\\chrome.exe", "$local\\Google\\Chrome\\Application\\chrome.exe",
            "$pf\\BraveSoftware\\Brave-Browser\\Application\\brave.exe", "$local\\BraveSoftware\\Brave-Browser\\Application\\brave.exe",
        ).map(::File)
        return (edge + core + others).firstOrNull { it.exists() }
    }
}

/** Fenêtre du navigateur collée dans un composant de l'app (Win32 SetParent). */
private object Win {
    private val u = User32.INSTANCE
    private const val GWL_STYLE = -16
    private const val GWL_EXSTYLE = -20
    private const val WS_CHILD = 0x40000000
    private const val WS_POPUP = 0x80000000.toInt()
    private const val WS_CAPTION = 0x00C00000
    private const val WS_THICKFRAME = 0x00040000
    private const val WS_SYSMENU = 0x00080000
    private const val WS_MINMAX = 0x00030000
    private const val WS_EX_APPWINDOW = 0x00040000
    private const val SWP = 0x0004 or 0x0020 or 0x0040   // NOZORDER | FRAMECHANGED | SHOWWINDOW

    fun find(title: String): WinDef.HWND? = u.FindWindow(null, title)

    fun hwndOf(c: java.awt.Component): WinDef.HWND = WinDef.HWND(Native.getComponentPointer(c))

    fun embed(child: WinDef.HWND, parent: WinDef.HWND, w: Int, h: Int) {
        val style = u.GetWindowLong(child, GWL_STYLE) and (WS_POPUP or WS_CAPTION or WS_THICKFRAME or WS_SYSMENU or WS_MINMAX).inv() or WS_CHILD
        u.SetWindowLong(child, GWL_STYLE, style)
        u.SetWindowLong(child, GWL_EXSTYLE, u.GetWindowLong(child, GWL_EXSTYLE) and WS_EX_APPWINDOW.inv())
        u.SetParent(child, parent)
        resize(child, w, h)
    }

    fun resize(child: WinDef.HWND, w: Int, h: Int) { u.SetWindowPos(child, null, 0, 0, w, h, SWP) }
}

/** Petit client DevTools (WebSocket, sessions « à plat »). */
private class Cdp(wsUrl: String, private val onEvent: (method: String, params: JSONObject, session: String?) -> Unit, onClose: () -> Unit) {
    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>()
    private val ws: WebSocket = Net.client.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()
        .newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = JSONObject(text)
                if (m.has("id")) pending.remove(m.getInt("id"))?.complete(m.optJSONObject("result") ?: JSONObject())
                else runCatching { onEvent(m.getString("method"), m.optJSONObject("params") ?: JSONObject(), m.optString("sessionId").ifEmpty { null }) }
                    .onFailure { System.err.println("CDP event: $it") }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = onClose()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = onClose()
        })

    fun send(method: String, params: JSONObject = JSONObject(), session: String? = null): CompletableFuture<JSONObject> {
        val id = ids.getAndIncrement()
        val f = CompletableFuture<JSONObject>()
        pending[id] = f
        val m = JSONObject().put("id", id).put("method", method).put("params", params)
        if (session != null) m.put("sessionId", session)
        ws.send(m.toString())
        return f
    }

    fun close() = ws.close(1000, null)
}

/** Une lecture : navigateur piloté, intégré dans l'écran de lecture de l'app. */
class PlayerSession(val req: PlayRequest, private val callbacks: Callbacks) {
    interface Callbacks {
        fun closed()
        fun toggleFullscreen()
        fun exitFullscreenOrBack()
        fun ended()
    }

    private var _status by mutableStateOf("Ouverture du lecteur…")
    var status: String get() = _status; set(v) { _status = v; log("état : $v") }
    var ready by mutableStateOf(false)            // vidéo en plein cadre (la page du site n'est plus cachée)
    private fun log(m: String) { if (System.getenv("ARASAKA_PLAY") != null) System.err.println("lecteur: $m") }

    private var process: Process? = null
    private var cdp: Cdp? = null
    @Volatile private var hwnd: WinDef.HWND? = null
    @Volatile private var host: Canvas? = null
    @Volatile private var pageSession: String? = null
    @Volatile private var mainFrameId: String? = null
    @Volatile private var mainUrl = ""
    @Volatile private var driverStarted = false
    @Volatile private var frameServed = false
    @Volatile private var closed = false
    @Volatile private var seekDone = false
    @Volatile var pos = 0.0; private set
    @Volatile var dur = 0.0; private set
    @Volatile private var lastSaved = 0L
    @Volatile private var lastProgress = 0L
    @Volatile private var kicked = false
    @Volatile private var endedSent = false
    private val token = "ArasakaPlayer-" + UUID.randomUUID().toString().take(8)
    private val allowedHosts = ConcurrentHashMap.newKeySet<String>()

    init {
        listOfNotNull(req.pageUrl, req.directUrl, Config.baseUrl, Config.animeBaseUrl).forEach { u ->
            runCatching { URI(u).host }.getOrNull()?.let { allowedHosts += it.removePrefix("www.") }
        }
    }

    private fun root(h: String) = h.removePrefix("www.").split('.').takeLast(2).joinToString(".")
    private fun allowed(host: String) = allowedHosts.any { root(it) == root(host) }

    // ------------------------------------------------------------------ fenêtre intégrée
    fun attach(canvas: Canvas) {
        if (host === canvas) return
        host = canvas
        canvas.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) { fit() }
        })
        tryEmbed()
    }

    private fun scale(): Double = host?.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
    private fun fit() {
        val c = host ?: return; val h = hwnd ?: return
        val s = scale()
        Win.resize(h, (c.width * s).toInt(), (c.height * s).toInt())
    }

    @Synchronized private fun tryEmbed() {
        val c = host ?: return; val h = hwnd ?: return
        if (!c.isDisplayable) return
        val s = scale()
        Win.embed(h, Win.hwndOf(c), (c.width * s).toInt(), (c.height * s).toInt())
    }

    // ------------------------------------------------------------------ démarrage
    fun start() {
        val exe = Browser.exe() ?: run { status = "Aucun navigateur compatible trouvé (Edge, Chrome ou Brave)."; return }
        log("navigateur : $exe")
        val port = ServerSocket(0).use { it.localPort }
        val profile = File(Config.dir, "player-profile").apply { mkdirs() }
        val blank = "data:text/html;charset=utf-8," + java.net.URLEncoder.encode("<title>$token</title><body style=\"background:#000\">", "UTF-8").replace("+", "%20")
        process = ProcessBuilder(
            exe.absolutePath, "--remote-debugging-port=$port", "--user-data-dir=${profile.absolutePath}",
            "--no-first-run", "--no-default-browser-check", "--disable-features=Translate,msEdgeSidebarV2",
            "--autoplay-policy=no-user-gesture-required",
            // fenêtre « application » (sans onglets ni barre d'adresse), ouverte hors écran le temps d'être intégrée
            "--window-position=-32000,-32000", "--window-size=1280,720", "--app=$blank",
        ).redirectErrorStream(true).start().also { p -> Thread { runCatching { p.inputStream.copyTo(java.io.OutputStream.nullOutputStream()) } }.start() }
        var ws: String? = null
        for (i in 0 until 60) {
            ws = runCatching {
                Net.client.newCall(Request.Builder().url("http://127.0.0.1:$port/json/version").build()).execute()
                    .use { JSONObject(it.body!!.string()).getString("webSocketDebuggerUrl") }
            }.getOrNull()
            if (ws != null) break
            Thread.sleep(250)
        }
        val url = ws ?: run { status = "Le navigateur n'a pas répondu."; return }
        // la fenêtre (titre unique) → dans l'app
        for (i in 0 until 40) { hwnd = Win.find(token); if (hwnd != null) break; Thread.sleep(150) }
        log("fenêtre : ${hwnd != null}")
        javax.swing.SwingUtilities.invokeLater { tryEmbed() }
        val c = Cdp(url, ::onEvent) { if (!closed) { closed = true; callbacks.closed() } }
        cdp = c
        c.send("Target.setDiscoverTargets", JSONObject().put("discover", true))
        val targets = c.send("Target.getTargets").get(5, TimeUnit.SECONDS).getJSONArray("targetInfos")
        val page = (0 until targets.length()).map { targets.getJSONObject(it) }.first { it.getString("type") == "page" }
        val sid = c.send("Target.attachToTarget", JSONObject().put("targetId", page.getString("targetId")).put("flatten", true))
            .get(5, TimeUnit.SECONDS).getString("sessionId")
        pageSession = sid
        setup(sid, isPage = true)
        mainFrameId = c.send("Page.getFrameTree", JSONObject(), sid).get(5, TimeUnit.SECONDS).getJSONObject("frameTree").getJSONObject("frame").getString("id")
        c.send("Page.navigate", JSONObject().put("url", req.pageUrl), sid)
        status = if (req.directUrl != null) "Chargement du lecteur…" else "Recherche du lecteur sur la page…"
    }

    /** Pont page → app (comme window.TvBridge sur Android) + touches Échap / F11. */
    private val bridgeJs = """
        (function(){ if (window.TvBridge) return;
          function q(s){ try { window.arasakaBridge(s); } catch(e) {} }
          window.TvBridge = {
            onProgress: function(a, b){ q('progress|' + a + '|' + b); },
            onVideo: function(a){ q('video|' + a); },
            onDead: function(){ q('dead'); },
            onVideoHost: function(h, d){ q('host|' + h); },
            onFullscreenExit: function(){ q('fullscreen'); },
            onEnded: function(){ q('ended'); },
            onPlayerUrl: function(u){ q('playerurl|' + u); },
            tapCss: function(x, y, w){ q('tap|' + x + '|' + y + '|' + w); }
          };
          window.addEventListener('keydown', function(e){
            if (e.key === 'F11') { e.preventDefault(); q('f11'); }
            else if (e.key === 'Escape') q('esc');
          }, true);
        })();
        window.__tvEnhance = true;
    """.trimIndent()

    /** Page du site cachée (mais cliquable par le pilote) tant que le lecteur n'est pas en plein cadre. */
    private val hideJs = """
        (function(){ if (window.top !== window || location.protocol.indexOf('http') !== 0) return;
          var s = document.createElement('style'); s.id = '__arasakaHide';
          s.textContent = 'html{background:#000!important}body{opacity:0!important}';
          (document.head || document.documentElement).appendChild(s);
          document.addEventListener('DOMContentLoaded', function(){ if (!window.__arasakaShown && !document.getElementById('__arasakaHide')) (document.head || document.documentElement).appendChild(s); });
        })();
    """.trimIndent()
    private val unhideJs = "(function(){ window.__arasakaShown = true; var s=document.getElementById('__arasakaHide'); if(s) s.remove(); })()"

    private val blockedPatterns: JSONArray by lazy {
        JSONArray(AdBlocker.hostList().flatMap { listOf("*://$it/*", "*://*.$it/*") })
    }

    private fun setup(sid: String, isPage: Boolean) {
        val c = cdp ?: return
        c.send("Runtime.enable", JSONObject(), sid)   // sinon les appels du pont (bindingCalled) ne remontent pas
        c.send("Runtime.addBinding", JSONObject().put("name", "arasakaBridge"), sid)
        c.send("Page.enable", JSONObject(), sid)
        c.send("Page.addScriptToEvaluateOnNewDocument", JSONObject().put("source", bridgeJs + "\n" + Res.injectJs).put("runImmediately", true), sid)
        if (isPage && req.directUrl == null) c.send("Page.addScriptToEvaluateOnNewDocument", JSONObject().put("source", hideJs), sid)
        c.send("Network.enable", JSONObject(), sid)
        c.send("Network.setBlockedURLs", JSONObject().put("urls", blockedPatterns), sid)
        if (isPage) c.send("Fetch.enable", JSONObject().put("patterns", JSONArray().put(JSONObject().put("urlPattern", "*").put("resourceType", "Document"))), sid)
        c.send("Target.setAutoAttach", JSONObject().put("autoAttach", true).put("waitForDebuggerOnStart", true).put("flatten", true), sid)
        c.send("Runtime.runIfWaitingForDebugger", JSONObject(), sid)
    }

    private fun onEvent(method: String, p: JSONObject, sid: String?) {
        val c = cdp ?: return
        when (method) {
            "Target.targetCreated" -> {
                val t = p.getJSONObject("targetInfo")
                if (t.getString("type") == "page" && t.optString("openerId").isNotEmpty()) c.send("Target.closeTarget", JSONObject().put("targetId", t.getString("targetId")))
            }
            "Target.attachedToTarget" -> {
                val child = p.getString("sessionId")
                if (p.getJSONObject("targetInfo").getString("type") == "iframe") setup(child, isPage = false)
                else c.send("Runtime.runIfWaitingForDebugger", JSONObject(), child)
            }
            "Fetch.requestPaused" -> {
                val reqId = p.getString("requestId")
                val url = p.getJSONObject("request").getString("url")
                val host = runCatching { URI(url).host }.getOrNull().orEmpty()
                val isMain = p.optString("frameId") == mainFrameId
                when {
                    isMain && req.directUrl != null && !frameServed && url.substringBefore('#') == req.pageUrl.substringBefore('#') -> {
                        frameServed = true
                        c.send("Fetch.fulfillRequest", JSONObject().put("requestId", reqId).put("responseCode", 200)
                            .put("responseHeaders", JSONArray().put(JSONObject().put("name", "Content-Type").put("value", "text/html; charset=utf-8")))
                            .put("body", Base64.getEncoder().encodeToString(frameHtml(req.directUrl).toByteArray())), sid)
                    }
                    AdBlocker.isBlockedHost(host) || (isMain && host.isNotEmpty() && !allowed(host)) ->
                        c.send("Fetch.failRequest", JSONObject().put("requestId", reqId).put("errorReason", "BlockedByClient"), sid)
                    else -> c.send("Fetch.continueRequest", JSONObject().put("requestId", reqId), sid)
                }
            }
            "Page.frameNavigated" -> if (sid == pageSession) p.getJSONObject("frame").let { f ->
                if (!f.has("parentId")) {
                    mainUrl = f.optString("url"); log("page : $mainUrl")
                    // certaines pages ne finissent jamais de charger (pubs) : on n'attend pas plus de 6 s
                    if (mainUrl.startsWith("http")) Thread { Thread.sleep(6000); onMainLoaded() }.apply { isDaemon = true }.start()
                }
            }
            "Page.domContentEventFired", "Page.loadEventFired" -> if (sid == pageSession && mainUrl.startsWith("http")) onMainLoaded()
            "Runtime.bindingCalled" -> if (p.optString("name") == "arasakaBridge") onBridge(p.optString("payload").split('|'))
        }
    }

    private fun frameHtml(src: String) = """<!DOCTYPE html><html><head><meta charset="utf-8"><title>${req.title.replace("<", "")}</title>
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{position:fixed;inset:0;width:100vw;height:100vh;border:0}</style>
        </head><body><iframe data-tvtheater="1" src="${src.replace("\"", "%22")}" allowfullscreen allow="autoplay; fullscreen; encrypted-media"></iframe></body></html>"""

    @Synchronized private fun onMainLoaded() {
        if (req.directUrl != null || driverStarted || closed) return
        driverStarted = true
        log("pilotage de la page")
        val ep = req.episodeClick?.let(::targetJson) ?: "null"
        val pl = req.playerClick?.let(::targetJson) ?: "null"
        eval(Res.driverJs.replace("EP_ARG", ep).replace("PL_ARG", pl).replace("PLFIRST_ARG", req.playerFirst.toString()))
    }

    private fun eval(js: String) { cdp?.send("Runtime.evaluate", JSONObject().put("expression", js), pageSession) }
    private fun broadcast(cmd: String, v: Number = 0) = eval("window.__tvBroadcast && window.__tvBroadcast('$cmd', $v)")

    private fun targetJson(t: ClickTarget) = JSONObject().put("sel", t.selector).put("tag", t.tag).put("text", t.text).put("ord", t.ordinal).toString()

    private fun showPlayer() {
        if (ready) return
        eval(unhideJs)
        broadcast("theater", 1)   // le bouton plein écran des lecteurs → plein écran de l'app
        ready = true
        status = "Lecture"
    }

    private fun onBridge(parts: List<String>) {
        if (parts[0] != "progress") log(parts.joinToString("|").take(160))
        when (parts[0]) {
            "playerurl" -> {
                val src = parts.getOrNull(1).orEmpty()
                if (src.isEmpty()) {
                    eval(unhideJs); ready = true
                    status = "Lecteur non trouvé automatiquement : clique-le sur la page."; return
                }
                runCatching { URI(src).host }.getOrNull()?.let { allowedHosts += it.removePrefix("www.") }
                eval(Res.theaterJs.replace("SRC_ARG", JSONObject.quote(src)))
                showPlayer()
                startIfPaused()
            }
            "tap" -> {
                val x = parts.getOrNull(1)?.toDoubleOrNull() ?: return
                val y = parts.getOrNull(2)?.toDoubleOrNull() ?: return
                click(x, y)
            }
            "video" -> if (req.directUrl != null) { showPlayer(); startIfPaused() }
            "progress" -> {
                val p = parts.getOrNull(1)?.toDoubleOrNull() ?: return
                val d = parts.getOrNull(2)?.toDoubleOrNull() ?: return
                if (d <= 0 || d.isNaN() || d.isInfinite()) return
                pos = p; dur = d; lastProgress = System.currentTimeMillis()
                if (!seekDone && req.seek > 5) { seekDone = true; broadcast("seekTo", req.seek.toInt()) }
                save(false)
                if (d > 300 && p >= d - 2.5) ended()
            }
            "ended" -> ended()
            "fullscreen", "f11" -> callbacks.toggleFullscreen()
            "esc" -> callbacks.exitFullscreenOrBack()
            "dead" -> status = "Lecteur indisponible (vidéo supprimée ou absente) : reviens et choisis un autre lecteur."
        }
    }

    private fun ended() {
        if (endedSent) return
        endedSent = true
        if (dur > 0) { pos = dur; save(true) }
        callbacks.ended()
    }

    /** Progression du profil (Reprendre, déjà vu), toutes les 10 s et à la fermeture. */
    private fun save(force: Boolean) {
        val m = req.meta ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaved < 10_000) return
        if (dur <= 0) return
        lastSaved = now
        Profiles.saveProgress(m, pos, dur)
    }

    private fun click(x: Double, y: Double) {
        listOf("mousePressed", "mouseReleased").forEach { t ->
            cdp?.send("Input.dispatchMouseEvent", JSONObject().put("type", t).put("x", x).put("y", y).put("button", "left").put("clickCount", 1), pageSession)
        }
    }

    /** Lecteur affiché mais vidéo à l'arrêt (lecture auto refusée) : vrai clic au centre, comme OK sur la TV. */
    private fun startIfPaused() {
        if (kicked) return
        kicked = true
        Thread {
            Thread.sleep(3500)
            if (closed || System.currentTimeMillis() - lastProgress < 5000) return@Thread
            val m = runCatching { cdp!!.send("Page.getLayoutMetrics", JSONObject(), pageSession).get(3, TimeUnit.SECONDS).getJSONObject("cssVisualViewport") }.getOrNull() ?: return@Thread
            log("clic au centre")
            click(m.getDouble("clientWidth") / 2, m.getDouble("clientHeight") / 2)
        }.apply { isDaemon = true }.start()
    }

    fun close() {
        if (closed) return
        closed = true
        save(true)
        runCatching { cdp?.send("Browser.close") }
        process?.let { p -> Thread { if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroy(); runCatching { cdp?.close() } }.start() }
    }
}

object Res {
    val injectJs: String by lazy { read("/inject.js") }
    val driverJs: String by lazy { read("/driver.js") }
    val theaterJs: String by lazy { read("/theater.js") }
    private fun read(p: String) = Res::class.java.getResourceAsStream(p)!!.bufferedReader().readText()
}

/** Écran de lecture : barre du haut (retour, titre, plein écran) + navigateur intégré. */
@Composable
fun PlayerScreen(nav: Nav, s: Screen.Player) {
    val req = s.req
    var nextIn by remember(req) { mutableStateOf(-1) }
    var next by remember(req) { mutableStateOf<WatchMeta?>(null) }
    val session = remember(req) {
        PlayerSession(req, object : PlayerSession.Callbacks {
            override fun closed() = javax.swing.SwingUtilities.invokeLater { if (nav.current == s) { AppWindow.goFullscreen(false); nav.pop() } }
            override fun toggleFullscreen() = javax.swing.SwingUtilities.invokeLater { AppWindow.goFullscreen(!AppWindow.fullscreen) }
            override fun exitFullscreenOrBack() = javax.swing.SwingUtilities.invokeLater { if (AppWindow.fullscreen) AppWindow.goFullscreen(false) }
            override fun ended() = javax.swing.SwingUtilities.invokeLater { nextIn = 10 }
        })
    }
    LaunchedEffect(session) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { session.start() }.onFailure { session.status = "Erreur : ${it.message}" } } }
    DisposableEffect(session) { onDispose { session.close(); AppWindow.goFullscreen(false) } }
    // épisode suivant : compte à rebours dans la barre du haut
    LaunchedEffect(nextIn) {
        if (nextIn < 0) return@LaunchedEffect
        val m = req.meta
        if (m == null || !m.series) { nextIn = -1; return@LaunchedEffect }
        if (next == null) next = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { nextEpisodeMeta(m) } }.getOrNull()
        if (next == null) { nextIn = -1; session.status = "Dernier épisode disponible"; return@LaunchedEffect }
        if (nextIn == 0) { nav.replaceTop(Screen.Player(PlayRequest.of(next!!))); return@LaunchedEffect }
        kotlinx.coroutines.delay(1000); nextIn--
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        if (!AppWindow.fullscreen) Row(Modifier.fillMaxWidth().height(48.dp).background(C.Bg).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BarButton("‹  Retour") { nav.pop() }
            Spacer(Modifier.width(12.dp))
            Text(req.title + if (req.label.isNotEmpty()) "  ·  ${req.label}" else "", color = C.Dim, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (nextIn >= 0 && next != null) {
                Text("Épisode suivant : ${next!!.episode} dans $nextIn s", color = C.Text, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                BarButton("▶ Maintenant") { nav.replaceTop(Screen.Player(PlayRequest.of(next!!))) }
                BarButton("Annuler") { nextIn = -1 }
            } else if (!session.ready) Text(session.status, color = C.Dim, fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            BarButton("⛶  Plein écran (F11)") { AppWindow.goFullscreen(true) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            SwingPanel(background = Color.Black, modifier = Modifier.fillMaxSize(), factory = {
                Canvas().apply {
                    background = java.awt.Color.BLACK
                    addHierarchyListener { if (isDisplayable) session.attach(this) }
                }
            })
        }
    }
}

@Composable
private fun BarButton(t: String, onClick: () -> Unit) =
    Text(t, color = C.Text, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onClick)
        .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp, vertical = 6.dp))
