package com.tvstream.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvstream.app.adblock.AdBlocker
import com.tvstream.app.data.ClickTarget
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.util.Base64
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
)

/**
 * Navigateur de lecture : Edge (ou Chrome / Brave) déjà installé sur le PC, ouvert en fenêtre « application »
 * (sans barre d'adresse) avec un profil à part, et piloté par le protocole DevTools :
 * bloqueur, inject.js dans chaque cadre, vrais clics (pilotage des pages), pont page → app.
 * (Le Chromium libre intégrable ne lit pas le H.264 des lecteurs : d'où ce choix.)
 */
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

/** Une lecture dans la fenêtre du navigateur. */
class PlayerSession(val req: PlayRequest, private val onClosed: () -> Unit) {
    private var _status by mutableStateOf("Ouverture du lecteur…")
    var status: String get() = _status; set(v) { _status = v; log("état : $v") }
    private fun log(m: String) { if (System.getenv("ARASAKA_PLAY") != null) System.err.println("lecteur: $m") }
    private var process: Process? = null
    private var cdp: Cdp? = null
    @Volatile private var pageSession: String? = null
    @Volatile private var mainFrameId: String? = null
    @Volatile private var driverStarted = false
    @Volatile private var mainUrl = ""
    @Volatile private var frameServed = false
    @Volatile private var closed = false
    private val allowedHosts = ConcurrentHashMap.newKeySet<String>()

    init {
        listOfNotNull(req.pageUrl, req.directUrl, Config.baseUrl, Config.animeBaseUrl).forEach { u ->
            runCatching { URI(u).host }.getOrNull()?.let { allowedHosts += it.removePrefix("www.") }
        }
    }

    private fun root(h: String) = h.removePrefix("www.").split('.').takeLast(2).joinToString(".")
    private fun allowed(host: String) = allowedHosts.any { root(it) == root(host) }

    fun start() {
        val exe = Browser.exe() ?: run { status = "Aucun navigateur compatible trouvé (Edge, Chrome ou Brave)."; return }
        log("navigateur : $exe")
        val port = ServerSocket(0).use { it.localPort }
        val profile = File(Config.dir, "player-profile").apply { mkdirs() }
        process = ProcessBuilder(
            exe.absolutePath, "--remote-debugging-port=$port", "--user-data-dir=${profile.absolutePath}",
            "--no-first-run", "--no-default-browser-check", "--disable-features=Translate,msEdgeSidebarV2",
            "--autoplay-policy=no-user-gesture-required", "--start-maximized",
            // fenêtre « application » (sans onglets ni barre d'adresse) : il faut une vraie page, about:blank est ignoré
            "--app=data:text/html;charset=utf-8,%3Ctitle%3EArasaka%3C%2Ftitle%3E%3Cbody%20style%3D%22background%3A%23000%22%3E",
        ).redirectErrorStream(true).start().also { p -> Thread { runCatching { p.inputStream.copyTo(java.io.OutputStream.nullOutputStream()) } }.start() }
        // adresse DevTools du navigateur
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
        log("devtools : $url")
        val c = Cdp(url, ::onEvent) { if (!closed) { closed = true; onClosed() } }
        cdp = c
        c.send("Target.setDiscoverTargets", JSONObject().put("discover", true))
        // la page « about:blank » de la fenêtre
        val targets = c.send("Target.getTargets").get(5, TimeUnit.SECONDS).getJSONArray("targetInfos")
        val page = (0 until targets.length()).map { targets.getJSONObject(it) }.first { it.getString("type") == "page" }
        val sid = c.send("Target.attachToTarget", JSONObject().put("targetId", page.getString("targetId")).put("flatten", true))
            .get(5, TimeUnit.SECONDS).getString("sessionId")
        pageSession = sid
        setup(sid, isPage = true)
        c.send("Page.getFrameTree", JSONObject(), sid).get(5, TimeUnit.SECONDS).let {
            mainFrameId = it.getJSONObject("frameTree").getJSONObject("frame").getString("id")
        }
        // lien direct : la page du site est remplacée par un cadre plein écran (Fetch → réponse fournie)
        c.send("Page.navigate", JSONObject().put("url", req.pageUrl), sid)
        status = if (req.directUrl != null) "Lecture en cours dans la fenêtre du lecteur." else "Recherche du lecteur sur la page…"
    }

    private val bridgeJs = """
        (function(){ if (window.TvBridge) return;
          function q(s){ try { window.arasakaBridge(s); } catch(e) {} }
          window.TvBridge = {
            onProgress: function(a, b){ q('progress|' + a + '|' + b); },
            onVideo: function(a){ q('video|' + a); },
            onDead: function(){ q('dead'); },
            onVideoHost: function(h, d){ q('host|' + h); },
            onFullscreenExit: function(){ q('fsexit'); },
            onEnded: function(){ q('ended'); },
            onPlayerUrl: function(u){ q('playerurl|' + u); },
            tapCss: function(x, y, w){ q('tap|' + x + '|' + y + '|' + w); }
          };
        })();
        window.__tvEnhance = true;
    """.trimIndent()

    private val blockedPatterns: JSONArray by lazy {
        JSONArray(AdBlocker.hostList().flatMap { listOf("*://$it/*", "*://*.$it/*") })
    }

    /** Réglages d'une session (page ou iframe d'un autre site) : pont, scripts, bloqueur, cadres enfants. */
    private fun setup(sid: String, isPage: Boolean) {
        val c = cdp ?: return
        c.send("Runtime.enable", JSONObject(), sid)   // sinon les appels du pont (bindingCalled) ne remontent pas
        c.send("Runtime.addBinding", JSONObject().put("name", "arasakaBridge"), sid)
        c.send("Page.enable", JSONObject(), sid)
        c.send("Page.addScriptToEvaluateOnNewDocument", JSONObject().put("source", bridgeJs + "\n" + Res.injectJs).put("runImmediately", true), sid)
        c.send("Network.enable", JSONObject(), sid)
        c.send("Network.setBlockedURLs", JSONObject().put("urls", blockedPatterns), sid)
        // documents (page et cadres) : redirections de pub refusées, cadre du lecteur direct fourni par l'app
        if (isPage) c.send("Fetch.enable", JSONObject().put("patterns", JSONArray().put(JSONObject().put("urlPattern", "*").put("resourceType", "Document"))), sid)
        c.send("Target.setAutoAttach", JSONObject().put("autoAttach", true).put("waitForDebuggerOnStart", true).put("flatten", true), sid)
        c.send("Runtime.runIfWaitingForDebugger", JSONObject(), sid)
    }

    private fun onEvent(method: String, p: JSONObject, sid: String?) {
        val c = cdp ?: return
        when (method) {
            // nouvelle fenêtre / onglet ouvert par la page = pub : fermé tout de suite
            "Target.targetCreated" -> {
                val t = p.getJSONObject("targetInfo")
                if (t.getString("type") == "page" && t.optString("openerId").isNotEmpty()) c.send("Target.closeTarget", JSONObject().put("targetId", t.getString("targetId")))
            }
            "Target.attachedToTarget" -> {
                val child = p.getString("sessionId")
                if (p.getJSONObject("targetInfo").getString("type") == "iframe") setup(child, isPage = false)
                else c.send("Runtime.runIfWaitingForDebugger", JSONObject(), child)
            }
            "Target.targetDestroyed" -> {}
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
            // adresse de la page principale (le pilote ne démarre que sur la page du site, pas sur la page vide de départ)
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

    private fun targetJson(t: ClickTarget) = JSONObject().put("sel", t.selector).put("tag", t.tag).put("text", t.text).put("ord", t.ordinal).toString()

    private fun onBridge(parts: List<String>) {
        if (parts[0] != "progress" || System.getenv("ARASAKA_PLAY") != null) System.err.println("lecteur: ${parts.joinToString("|").take(160)}")
        when (parts[0]) {
            "playerurl" -> {
                val src = parts.getOrNull(1).orEmpty()
                if (src.isEmpty()) { status = "Lecteur non trouvé automatiquement : clique-le sur la page."; return }
                runCatching { URI(src).host }.getOrNull()?.let { allowedHosts += it.removePrefix("www.") }
                eval(Res.theaterJs.replace("SRC_ARG", JSONObject.quote(src)))
                status = "Lecture en cours dans la fenêtre du lecteur."
                startIfPaused()
            }
            "tap" -> {
                // vrai clic souris (les sites refusent les clics simulés en JS)
                val x = parts.getOrNull(1)?.toDoubleOrNull() ?: return
                val y = parts.getOrNull(2)?.toDoubleOrNull() ?: return
                listOf("mousePressed", "mouseReleased").forEach { t ->
                    cdp?.send("Input.dispatchMouseEvent", JSONObject().put("type", t).put("x", x).put("y", y).put("button", "left").put("clickCount", 1), pageSession)
                }
            }
            "progress" -> lastProgress = System.currentTimeMillis()
            "video" -> { status = "Lecture en cours dans la fenêtre du lecteur."; if (req.directUrl != null) startIfPaused() }
            "dead" -> status = "Lecteur indisponible (vidéo supprimée ou absente) : ferme la fenêtre et choisis un autre lecteur."
        }
    }

    @Volatile private var lastProgress = 0L
    @Volatile private var kicked = false

    /** Lecteur affiché mais vidéo à l'arrêt (lecture auto refusée) : vrai clic au centre, comme le doigt / OK sur la TV. */
    private fun startIfPaused() {
        if (kicked) return
        kicked = true
        Thread {
            Thread.sleep(3500)
            if (closed || System.currentTimeMillis() - lastProgress < 5000) return@Thread
            val c = cdp ?: return@Thread
            val m = runCatching { c.send("Page.getLayoutMetrics", JSONObject(), pageSession).get(3, TimeUnit.SECONDS).getJSONObject("cssVisualViewport") }.getOrNull() ?: return@Thread
            val x = m.getDouble("clientWidth") / 2; val y = m.getDouble("clientHeight") / 2
            log("clic au centre ($x, $y)")
            listOf("mousePressed", "mouseReleased").forEach { t ->
                c.send("Input.dispatchMouseEvent", JSONObject().put("type", t).put("x", x).put("y", y).put("button", "left").put("clickCount", 1), pageSession)
            }
        }.apply { isDaemon = true }.start()
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { cdp?.send("Browser.close") }
        process?.let { p -> Thread { if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroy(); runCatching { cdp?.close() } }.start() }
        onClosed()
    }
}

object Res {
    val injectJs: String by lazy { read("/inject.js") }
    val driverJs: String by lazy { read("/driver.js") }
    val theaterJs: String by lazy { read("/theater.js") }
    private fun read(p: String) = Res::class.java.getResourceAsStream(p)!!.bufferedReader().readText()
}

/** Écran affiché dans l'app pendant la lecture (la vidéo est dans la fenêtre du navigateur). */
@Composable
fun PlayerScreen(nav: Nav, req: PlayRequest) {
    val session = remember(req) { PlayerSession(req) { javax.swing.SwingUtilities.invokeLater { if (nav.current is Screen.Player) nav.pop() } } }
    LaunchedEffect(session) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { session.start() }.onFailure { session.status = "Erreur : ${it.message}" } } }
    DisposableEffect(session) { onDispose { session.close() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 620.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(req.title, color = C.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (req.label.isNotEmpty()) Text(req.label, color = C.Dim, fontSize = 15.sp)
            Spacer(Modifier.height(18.dp))
            Text(session.status, color = C.Text.copy(alpha = 0.85f), fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("F11 : plein écran · ferme la fenêtre pour revenir ici", color = C.Dim, fontSize = 13.sp)
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pill("■  Arrêter la lecture") { session.close() } }
        }
    }
}
