package com.tvstream.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

object Prefs {
    private lateinit var sp: SharedPreferences

    const val FORM_SEARCH = "{form}"

    val SEARCH_PRESETS = listOf(
        "Formulaire du site (recommandé)" to FORM_SEARCH,
        "DLE" to "{base}index.php?do=search&subaction=search&story={q}",
        "WordPress" to "{base}?s={q}",
        "/search/" to "{base}search/{q}",
        "?q=" to "{base}search?q={q}",
    )

    /** Incrémenté à chaque sauvegarde des paramètres → l'UI recharge. */
    var version by mutableIntStateOf(0)
        private set

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("tvstream", Context.MODE_PRIVATE)
        // v2 : la recherche HTTP directe est bloquée par certains sites → formulaire du site par défaut
        if (sp.getInt("schema", 1) < 2) {
            val cur = sp.getString("search_tpl", null)
            if (cur == null || SEARCH_PRESETS.any { it.second == cur }) sp.edit().putString("search_tpl", FORM_SEARCH).apply()
            sp.edit().putInt("schema", 2).apply()
        }
        // v3 : nouveau site d'animés (les vidéos de french-anime étaient presque toutes supprimées)
        if (sp.getInt("schema", 1) < 3) {
            if (sp.getString("anime_base_url", null)?.contains("french-anime.") == true) sp.edit().remove("anime_base_url").apply()
            sp.edit().putInt("schema", 3).apply()
        }
    }

    var baseUrl: String
        get() = sp.getString("base_url", "") ?: ""
        set(v) = sp.edit().putString("base_url", normalizeBase(v)).apply()

    var searchTemplate: String
        get() = sp.getString("search_tpl", FORM_SEARCH) ?: FORM_SEARCH
        set(v) = sp.edit().putString("search_tpl", v.trim()).apply()

    /** Adresse du site : true = détection automatique au lancement, false = URL saisie à la main. */
    var autoDomain: Boolean
        get() = sp.getBoolean("auto_domain", true)
        set(v) = sp.edit().putBoolean("auto_domain", v).apply()

    /** Page d'adresses qui contient _SAFE_PAYLOAD. */
    var domainSource: String
        get() = sp.getString("domain_source", DomainResolver.DEFAULT_SOURCE) ?: DomainResolver.DEFAULT_SOURCE
        set(v) = sp.edit().putString("domain_source", normalizeBase(v)).apply()

    var lastDomainCheck: Long
        get() = sp.getLong("last_domain_check", 0)
        set(v) = sp.edit().putLong("last_domain_check", v).apply()

    /** Site des animés (onglet Animés + recherche). */
    var animeBaseUrl: String
        get() = sp.getString("anime_base_url", AnimeSama.DEFAULT_BASE)?.ifEmpty { null } ?: AnimeSama.DEFAULT_BASE
        set(v) = sp.edit().putString("anime_base_url", normalizeBase(v)).apply()

    var adblock: Boolean
        get() = sp.getBoolean("adblock", true)
        set(v) = sp.edit().putBoolean("adblock", v).apply()

    /** Blocage strict des domaines tiers sur les pages des lecteurs (désactivable si un lecteur casse). */
    var strictPlayers: Boolean
        get() = sp.getBoolean("strict_players", true)
        set(v) = sp.edit().putBoolean("strict_players", v).apply()

    var desktopUa: Boolean
        get() = sp.getBoolean("desktop_ua", false)
        set(v) = sp.edit().putBoolean("desktop_ua", v).apply()

    /** Images, notes et distribution venant de TMDB (sinon : celles du site). */
    var tmdb: Boolean
        get() = sp.getBoolean("tmdb", true)
        set(v) = sp.edit().putBoolean("tmdb", v).apply()

    /** Fin d'un épisode : compte à rebours puis épisode suivant. */
    var autoNext: Boolean
        get() = sp.getBoolean("auto_next", true)
        set(v) = sp.edit().putBoolean("auto_next", v).apply()

    /** Après plusieurs épisodes enchaînés tout seuls : « Tu regardes encore ? ». */
    var askStill: Boolean
        get() = sp.getBoolean("ask_still", true)
        set(v) = sp.edit().putBoolean("ask_still", v).apply()

    /** Lecteurs : meilleure qualité forcée + image un peu plus nette (contraste / netteté). */
    var sharpen: Boolean
        get() = sp.getBoolean("sharpen", true)
        set(v) = sp.edit().putBoolean("sharpen", v).apply()

    /** Un lecteur ne marche pas : le suivant est essayé tout seul. */
    var autoPlayer: Boolean
        get() = sp.getBoolean("auto_player", true)
        set(v) = sp.edit().putBoolean("auto_player", v).apply()

    /** Bouton « Passer l'intro » dans les séries. */
    var skipIntro: Boolean
        get() = sp.getBoolean("skip_intro", true)
        set(v) = sp.edit().putBoolean("skip_intro", v).apply()

    /** Intro et résumé passés sans rien demander. */
    var autoSkip: Boolean
        get() = sp.getBoolean("auto_skip", false)
        set(v) = sp.edit().putBoolean("auto_skip", v).apply()

    /** TV : rester sur une affiche l'agrandit et lance la bande-annonce. */
    var trailerPreview: Boolean
        get() = sp.getBoolean("trailer_preview", true)
        set(v) = sp.edit().putBoolean("trailer_preview", v).apply()

    /** Surveiller les nouveaux épisodes et les films attendus. */
    var alerts: Boolean
        get() = sp.getBoolean("alerts", true)
        set(v) = sp.edit().putBoolean("alerts", v).apply()

    /** Prévenir pour tous les films « Prochainement », pas seulement ceux choisis. */
    var alertAllSoon: Boolean
        get() = sp.getBoolean("alert_all_soon", false)
        set(v) = sp.edit().putBoolean("alert_all_soon", v).apply()

    var lastAlertCheck: Long
        get() = sp.getLong("last_alert_check", 0)
        set(v) = sp.edit().putLong("last_alert_check", v).apply()

    /** Autorisation des notifications déjà demandée d'office une fois. */
    var alertsAsked: Boolean
        get() = sp.getBoolean("alerts_asked", false)
        set(v) = sp.edit().putBoolean("alerts_asked", v).apply()

    /** Adresse IP d'une TV ajoutée à la main pour « Caster ». */
    var castManualHost: String?
        get() = sp.getString("cast_manual_host", null)
        set(v) = sp.edit().putString("cast_manual_host", v).apply()

    fun bump() { version++ }

    fun getString(key: String): String? = sp.getString(key, null)
    fun putString(key: String, value: String) = sp.edit().putString(key, value).apply()

    fun cachedPoster(url: String): String? = sp.getString("poster|$url", null)
    fun cachePoster(url: String, poster: String) = sp.edit().putString("poster|$url", poster).apply()

    val baseHost: String? get() = runCatching { java.net.URI(baseUrl).host?.removePrefix("www.") }.getOrNull()

    fun normalizeBase(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        if (!u.endsWith("/")) u += "/"
        return u
    }

    // --- Épisodes vus ---
    fun markWatched(pageUrl: String, lang: String, episode: String) {
        sp.edit().putString("w|$pageUrl", "$lang|$episode").apply()
        val set = sp.getStringSet("seen|$pageUrl", emptySet())!!.toMutableSet()
        set += "$lang|$episode"
        sp.edit().putStringSet("seen|$pageUrl", set).apply()
    }

    fun lastWatched(pageUrl: String): Pair<String, String>? =
        sp.getString("w|$pageUrl", null)?.split("|", limit = 2)?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun seen(pageUrl: String): Set<String> = sp.getStringSet("seen|$pageUrl", emptySet())!!
}
