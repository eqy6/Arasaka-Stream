package com.tvstream.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Fiabilité apprise des hébergeurs (Vidara, Voe, Uqload…) sur CET appareil et CETTE connexion :
 * la vidéo a-t-elle démarré, et en combien de temps. Sert à recommander le meilleur lecteur (★).
 */
object PlayerStats {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("player_stats", Context.MODE_PRIVATE) }

    data class Stat(val ok: Int, val fail: Int, val avgMs: Long) {
        /** Score ~ taux de réussite (lissé) pénalisé par la lenteur. */
        val score: Double get() = (ok + 1.0) / (ok + fail + 2.0) - (avgMs.coerceAtMost(60_000) / 60_000.0) * 0.25
    }

    /** Clé d'hébergeur à partir du nom du lecteur (« Lecteur 2 · Voe » → « voe ») ou de l'adresse. */
    fun keyOf(playerName: String?, url: String? = null): String? {
        playerName?.substringAfter("·", "")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { return it }
        val h = url?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: return null
        return h.removePrefix("www.").substringBeforeLast('.').substringAfterLast('.').lowercase().ifEmpty { null }
    }

    private fun read(): JSONObject = runCatching { JSONObject(sp.getString("stats", "{}")!!) }.getOrDefault(JSONObject())

    fun get(key: String?): Stat? {
        if (key == null || !::sp.isInitialized) return null
        val o = read().optJSONObject(key) ?: return null
        return Stat(o.optInt("ok"), o.optInt("fail"), o.optLong("ms"))
    }

    @Synchronized
    private fun update(key: String, ok: Boolean, ms: Long) {
        if (!::sp.isInitialized) return
        val all = read()
        val o = all.optJSONObject(key) ?: JSONObject()
        // fenêtre glissante : les vieilles mesures comptent de moins en moins
        var okN = o.optInt("ok"); var failN = o.optInt("fail")
        if (okN + failN >= 20) { okN = okN * 3 / 4; failN = failN * 3 / 4 }
        if (ok) {
            val prev = o.optLong("ms")
            o.put("ms", if (okN == 0 || prev == 0L) ms else (prev * 2 + ms) / 3)
            okN++
        } else failN++
        o.put("ok", okN).put("fail", failN)
        all.put(key, o)
        sp.edit().putString("stats", all.toString()).apply()
    }

    fun success(key: String?, msToVideo: Long) { if (key != null) update(key, true, msToVideo) }
    fun failure(key: String?) { if (key != null) update(key, false, 0) }

    /** Index du lecteur recommandé parmi `names` (au moins une réussite connue), sinon -1. */
    fun bestIndex(names: List<Pair<String?, String?>>): Int {
        var best = -1; var bestScore = Double.NEGATIVE_INFINITY
        names.forEachIndexed { i, (name, url) ->
            val s = get(keyOf(name, url)) ?: return@forEachIndexed
            if (s.ok == 0) return@forEachIndexed
            if (s.score > bestScore) { bestScore = s.score; best = i }
        }
        return best
    }
}
