package com.tvstream.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * « Caster » du téléphone vers la TV sur le même réseau Wi-Fi.
 * La TV (app ouverte) écoute sur PORT et s'annonce en mDNS (_arasaka._tcp) ; le téléphone la trouve,
 * lui envoie la lecture (fiche, épisode, lecteur, minute) puis les commandes (pause, ±10 s…).
 * Protocole : une ligne JSON par requête, une ligne JSON en réponse.
 */
object Cast {
    const val PORT = 8742
    private const val SERVICE_TYPE = "_arasaka._tcp."
    private val main = Handler(Looper.getMainLooper())

    // ================================================================ TV : serveur
    /** Actions côté TV (branchées par PlayerActivity / l'app). */
    interface TvHandler {
        fun play(meta: WatchMeta, seek: Double)
        fun command(cmd: String, value: Int)
        fun status(): JSONObject
        /** Recherche tapée sur le téléphone : affichée sur la TV. */
        fun search(query: String)
    }

    /**
     * TV : copie de profils demandée par un téléphone. Elle attend l'accord de la personne devant la TV
     * (`give` = la TV donne ses profils, sinon elle reçoit ceux du téléphone).
     */
    class ProfileAsk(val give: Boolean, val answer: (Boolean) -> Unit)
    var profileAsk by mutableStateOf<ProfileAsk?>(null)
    private const val ASK_SECONDS = 45L
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Affiche la question sur la TV et attend la réponse. */
    private fun approved(give: Boolean): Boolean {
        if (!asking.compareAndSet(false, true)) return false      // une question à la fois
        val done = java.util.concurrent.CountDownLatch(1)
        val yes = java.util.concurrent.atomic.AtomicBoolean(false)
        try {
            main.post { profileAsk = ProfileAsk(give) { ok -> yes.set(ok); profileAsk = null; done.countDown() } }
            done.await(ASK_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            return yes.get()
        } finally { main.post { profileAsk = null }; asking.set(false) }
    }

    /** TV : dernière recherche reçue du téléphone (l'écran principal l'ouvre puis la remet à null). */
    var incomingSearch by mutableStateOf<String?>(null)
    @Volatile var tvHandler: TvHandler? = null
    private var server: ServerSocket? = null

    fun startServer(ctx: Context) {
        if (server != null) return
        Thread({
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
                server = ss
                main.post { register(ctx) }
                while (!ss.isClosed) {
                    val s = runCatching { ss.accept() }.getOrNull() ?: continue
                    Thread({ serve(s) }, "cast-client").start()
                }
            } catch (e: Exception) {
                android.util.Log.w("TVStream", "CAST serveur : $e"); server = null
            }
        }, "cast-server").apply { isDaemon = true }.start()
    }

    private fun serve(s: Socket) = s.use {
        runCatching {
            s.soTimeout = 5000
            val line = s.getInputStream().bufferedReader().readLine() ?: return@runCatching
            val req = JSONObject(line)
            val h = tvHandler
            val resp = when (req.optString("cmd")) {
                "hello" -> JSONObject().put("ok", true).put("name", deviceName()).put("version", com.tvstream.app.BuildConfig.VERSION_NAME)
                "play" -> {
                    val meta = Profiles.metaFromJson(req.getJSONObject("meta"))
                    if (!(meta.pageUrl.startsWith("http://") || meta.pageUrl.startsWith("https://"))) JSONObject().put("ok", false)
                    else { main.post { h?.play(meta, req.optDouble("seek", 0.0)) }; JSONObject().put("ok", h != null) }
                }
                "status" -> h?.status() ?: JSONObject().put("active", false)
                "search" -> {
                    val q = req.optString("q").trim().take(100)
                    if (q.length < 2) JSONObject().put("ok", false)
                    else { main.post { h?.search(q) }; JSONObject().put("ok", h != null) }
                }
                "toggle", "play_", "pause", "seek", "seekTo", "stop" -> {
                    main.post { h?.command(req.optString("cmd"), req.optInt("value")) }; JSONObject().put("ok", true)
                }
                "profilesTo" -> {
                    val names = if (approved(give = false)) runCatching { Backup.merge(req.getString("data")) }.getOrNull() else null
                    if (names != null) Profiles.rebase(listOf(Prefs.baseUrl, Prefs.animeBaseUrl))
                    JSONObject().put("ok", names != null).put("names", names?.joinToString(", "))
                }
                "profilesFrom" -> if (approved(give = true)) JSONObject().put("ok", true).put("data", Backup.export()) else JSONObject().put("ok", false)
                else -> JSONObject().put("ok", false)
            }
            s.getOutputStream().write((resp.toString() + "\n").toByteArray())
            s.getOutputStream().flush()
        }
    }

    /** Adresse IPv4 locale de l'appareil (affichée sur la TV pour l'ajout manuel). */
    fun localIp(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun deviceName(): String = (android.os.Build.MODEL ?: "TV").let { "Arasaka · $it" }

    private fun register(ctx: Context) {
        runCatching {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply { serviceName = deviceName(); serviceType = SERVICE_TYPE; port = PORT }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) { android.util.Log.i("TVStream", "CAST annoncé : ${i.serviceName}") }
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { android.util.Log.w("TVStream", "CAST annonce échouée $e") }
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            })
        }
    }

    // ================================================================ Téléphone : client
    data class Device(val name: String, val host: String, val port: Int = PORT)

    val devices = mutableStateListOf<Device>()
    /** TV choisie : tant qu'elle est définie, « ▶ Lecteur » envoie la lecture sur la TV. */
    var target by mutableStateOf<Device?>(null)
    private var discovering: NsdManager.DiscoveryListener? = null

    fun startDiscovery(ctx: Context) {
        if (discovering != null) return
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        // TV ajoutée à la main (adresse IP) : gardée entre les lancements
        Prefs.castManualHost?.let { h -> if (devices.none { it.host == h }) devices += Device("TV ($h)", h) }
        val resolveQueue = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        fun next() {
            if (resolving) return
            val info = resolveQueue.removeFirstOrNull() ?: return
            resolving = true
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, e: Int) { main.post { resolving = false; next() } }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    @Suppress("DEPRECATION") val host = i.host?.hostAddress
                    main.post {
                        if (host != null && devices.none { it.host == host }) devices += Device(i.serviceName, host, i.port)
                        resolving = false; next()
                    }
                }
            })
        }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { discovering = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceFound(i: NsdServiceInfo) { main.post { resolveQueue += i; next() } }
            override fun onServiceLost(i: NsdServiceInfo) {
                main.post { devices.removeAll { it.name == i.serviceName && it.host != Prefs.castManualHost } }
            }
        }
        discovering = l
        runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { discovering = null }
    }

    fun stopDiscovery(ctx: Context) {
        val l = discovering ?: return
        discovering = null
        runCatching { (ctx.getSystemService(Context.NSD_SERVICE) as NsdManager).stopServiceDiscovery(l) }
    }

    /** Envoie une requête à la TV ; null si injoignable. */
    suspend fun send(dev: Device, req: JSONObject, waitMs: Int = 4000): JSONObject? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(dev.host, dev.port), 3000)
                s.soTimeout = waitMs
                s.getOutputStream().write((req.toString() + "\n").toByteArray()); s.getOutputStream().flush()
                s.getInputStream().bufferedReader().readLine()?.let { JSONObject(it) }
            }
        }.getOrNull()
    }

    /** Lance la lecture sur la TV choisie. */
    suspend fun play(meta: WatchMeta, seek: Double): Boolean {
        val dev = target ?: return false
        val r = send(dev, JSONObject().put("cmd", "play").put("meta", Profiles.metaToJson(meta)).put("seek", seek))
        return r?.optBoolean("ok") == true
    }

    suspend fun command(cmd: String, value: Int = 0): JSONObject? {
        val dev = target ?: return null
        return send(dev, JSONObject().put("cmd", cmd).put("value", value))
    }

    /** Affiche une recherche sur la TV (taper au clavier du téléphone plutôt qu'à la télécommande). */
    suspend fun search(query: String): Boolean {
        val dev = target ?: return false
        return send(dev, JSONObject().put("cmd", "search").put("q", query))?.optBoolean("ok") == true
    }

    /** Copie des profils avec la TV choisie ; retourne le message à afficher. */
    suspend fun copyProfiles(toTv: Boolean): String {
        val dev = target ?: return "Aucune TV choisie."
        val wait = (ASK_SECONDS.toInt() + 8) * 1000
        val req = if (toTv) JSONObject().put("cmd", "profilesTo").put("data", Backup.export()) else JSONObject().put("cmd", "profilesFrom")
        val r = send(dev, req, wait) ?: return "La TV ne répond pas. Ouvre Arasaka sur la TV, sur le même Wi-Fi."
        if (!r.optBoolean("ok")) return "Rien n'a été copié : la demande n'a pas été acceptée sur la TV. Si aucune question ne s'y affiche, mets Arasaka à jour sur la TV."
        if (toTv) return "C'est copié sur la TV : ${r.optString("names")}."
        return runCatching {
            val names = Backup.merge(r.getString("data"))
            Profiles.rebase(listOf(Prefs.baseUrl, Prefs.animeBaseUrl))
            "C'est copié ici : ${names.joinToString(", ")}."
        }.getOrElse { it.message ?: "Copie impossible." }
    }

    /** Se déconnecter : les lectures repartent sur le téléphone. */
    fun disconnect() { target = null }

    /** Retire une TV de la liste (et l'oublie si elle avait été ajoutée par son adresse IP). */
    fun forget(dev: Device) {
        if (target?.host == dev.host) target = null
        if (Prefs.castManualHost == dev.host) Prefs.castManualHost = null
        devices.removeAll { it.host == dev.host }
    }

    /** Ajoute une TV par son adresse IP (si la découverte automatique ne marche pas sur la box). */
    suspend fun addManual(host: String): Device? {
        val h = host.trim()
        if (h.isEmpty()) return null
        val hello = send(Device(h, h), JSONObject().put("cmd", "hello")) ?: return null
        val d = Device(hello.optString("name", "TV ($h)"), h)
        Prefs.castManualHost = h
        withContext(Dispatchers.Main) { devices.removeAll { it.host == h }; devices += d }
        return d
    }
}
