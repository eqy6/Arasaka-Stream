package com.tvstream.app.ui

import android.content.Context
import com.tvstream.app.data.Detail
import com.tvstream.app.data.Episode
import com.tvstream.app.data.LangGroup
import com.tvstream.app.data.Player
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Progress
import com.tvstream.app.data.Repository
import com.tvstream.app.data.WatchMeta
import com.tvstream.app.player.PlayerActivity

/** Construit les infos de reprise d'une lecture lancée depuis une fiche. */
fun buildMeta(d: Detail, lang: LangGroup?, epIndex: Int, ep: Episode?, playerIndex: Int, p: Player, episodePage: String?) = WatchMeta(
    pageUrl = d.url, title = d.title, poster = d.poster, series = d.langs.isNotEmpty(),
    lang = lang?.lang?.takeIf { ep != null }, episode = ep?.name, episodeIndex = if (ep != null) epIndex else -1,
    episodeClick = ep?.click, episodePage = episodePage,
    playerIndex = playerIndex, playerName = p.name, playerClick = p.click, playerUrl = p.url,
)

/** Page à ouvrir pour ce lecteur quand ce n'est pas la fiche : page de l'épisode, ou de la langue choisie (Anime-Sama). */
fun episodePageFor(ep: Episode?, p: Player): String? =
    ep?.pageUrl?.takeIf { ep.players.isEmpty() || p.click?.tag == com.tvstream.app.data.AnimeSama.SELECT }

/** Minute de reprise pour cette lecture (même épisode, pas terminé), et le lecteur choisi devient celui de la reprise. */
fun resumeSeekFor(meta: WatchMeta): Double {
    val prog = Profiles.progressFor(meta.pageUrl)
    val same = prog != null && !prog.completed && prog.meta.episode == meta.episode && prog.meta.lang == meta.lang
    // autre lecteur choisi : il devient celui de la reprise, à la même minute
    if (same && (prog!!.meta.playerIndex != meta.playerIndex || prog.meta.playerName != meta.playerName)) Profiles.switchProgressPlayer(meta)
    return if (same) prog!!.position else 0.0
}

/** Lance la lecture en reprenant la position si c'est le même épisode (et pas terminé). */
fun playWithResume(ctx: Context, meta: WatchMeta) {
    PlayerActivity.startWatch(ctx, meta, resumeSeekFor(meta))
}

/**
 * « Reprendre » : même épisode, même langue, même serveur, même minute.
 * Si l'épisode était terminé → épisode suivant, même serveur.
 * Retourne false s'il faut plutôt ouvrir la fiche.
 */
suspend fun resumeProgress(
    ctx: Context, p: Progress,
    launch: suspend (WatchMeta, Double) -> Unit = { m, seek -> PlayerActivity.startWatch(ctx, m, seek) },
): Boolean {
    if (!p.completed) { launch(p.meta, p.position); return true }
    val next = runCatching { nextEpisodeMeta(p.meta) }.getOrNull() ?: return false
    launch(next, 0.0)
    return true
}

/** Compte à rebours de 10 s avant l'épisode suivant : il finit quelques secondes avant la fin (la position n'arrive que toutes les 3 s). */
internal fun nextCountdownAt(duration: Double): Double = duration - 16

/** À partir de quelle seconde proposer l'épisode suivant : début du générique s'il est connu, sinon 1 min 30 avant la fin. */
internal fun nextOfferAt(duration: Double, credits: Double?): Double = credits ?: (duration - 90)

/** Épisode suivant, même langue, même lecteur (par nom ; Vidora reste Vidora) si possible. */
suspend fun nextEpisodeMeta(m: WatchMeta): WatchMeta? {
    val d = Repository.detail(m.pageUrl)
    val g = d.langs.firstOrNull { it.lang == m.lang } ?: d.langs.firstOrNull() ?: return null
    val idx = m.episodeIndex + 1
    val ep = g.episodes.getOrNull(idx) ?: return null
    if (m.playerName == com.tvstream.app.data.Tmdb.VIDORA_NAME) {
        val info = com.tvstream.app.data.Tmdb.forDetail(d)
        com.tvstream.app.data.Tmdb.vidoraPlayer(info, d, ep)?.let { return buildMeta(d, g, idx, ep, m.playerIndex, it, null) }
    }
    if (com.tvstream.app.data.Tmdb.isFluxoraName(m.playerName)) {
        val info = com.tvstream.app.data.Tmdb.forDetail(d)
        com.tvstream.app.data.Tmdb.fluxoraPlayerByName(info, d, ep, m.playerName)?.let { return buildMeta(d, g, idx, ep, m.playerIndex, it, null) }
    }
    // lecteurs de l'épisode : sur la fiche, ou sur la page de l'épisode
    val players = ep.players.ifEmpty { ep.pageUrl?.let { runCatching { Repository.detail(it).players }.getOrNull() } ?: emptyList() }
    val plIdx = players.indexOfFirst { it.name == m.playerName }.takeIf { it >= 0 }
        ?: m.playerIndex.takeIf { it in players.indices } ?: 0
    val pl = players.getOrNull(plIdx) ?: return null
    return buildMeta(d, g, idx, ep, plIdx, pl, episodePageFor(ep, pl))
}

/** Un lecteur essayé, pour ne pas y revenir (numéro sur la page, ou nom pour Vidora / Fluxora). */
fun playerKey(m: WatchMeta): String = m.playerName?.takeIf { isEmbedName(it) } ?: "n${m.playerIndex}"

private fun isEmbedName(name: String) = name == com.tvstream.app.data.Tmdb.VIDORA_NAME || com.tvstream.app.data.Tmdb.isFluxoraName(name)

private fun isVo(text: String?) = text != null && Regex("(?i)vost|\\bvo\\b").containsMatchIn(text)

/** Ordre d'essai des lecteurs restants : le plus fiable sur cet appareil d'abord, puis l'ordre du site. */
internal fun nextPlayers(count: Int, tried: Set<String>, score: (Int) -> Double?): List<Int> =
    (0 until count).filter { "n$it" !in tried }.sortedByDescending { score(it) ?: 0.5 }

/**
 * Lecteur suivant pour le même film ou épisode, dans la même langue ; null quand tous ont été essayés.
 * Vidora est en VO et Fluxora en VF : on ne passe jamais de l'une à l'autre sans que l'utilisateur le demande.
 */
suspend fun nextPlayerMeta(m: WatchMeta, tried: Set<String>): WatchMeta? {
    val tmdb = com.tvstream.app.data.Tmdb
    val d = Repository.detail(m.pageUrl)
    val vo = when {
        m.playerName == tmdb.VIDORA_NAME || m.playerName == tmdb.FLUXORA_VO_NAME -> true
        m.playerName == tmdb.FLUXORA_VF_NAME -> false
        m.series -> isVo(m.lang)
        else -> isVo(d.version)
    }
    var group: LangGroup? = null; var ep: Episode? = null
    if (m.series) {
        val same = d.langs.firstOrNull { it.lang == m.lang }
        group = same?.takeIf { isVo(it.lang) == vo } ?: d.langs.firstOrNull { isVo(it.lang) == vo && m.episodeIndex in it.episodes.indices } ?: same ?: return null
        ep = group.episodes.getOrNull(m.episodeIndex) ?: return null
    }
    val siteVo = if (m.series) isVo(group?.lang) else isVo(d.version)
    val site = if (ep == null) d.players else ep.players.ifEmpty { ep.pageUrl?.let { runCatching { Repository.detail(it).players }.getOrNull() } ?: emptyList() }
    if (siteVo == vo) nextPlayers(site.size, tried) { com.tvstream.app.data.PlayerStats.get(com.tvstream.app.data.PlayerStats.keyOf(site[it].name, site[it].url))?.score }
        .firstOrNull()?.let { return buildMeta(d, group, m.episodeIndex, ep, it, site[it], episodePageFor(ep, site[it])) }
    if (com.tvstream.app.data.AnimeSama.isSpecial(d)) return null
    val name = if (vo) tmdb.VIDORA_NAME else tmdb.FLUXORA_VF_NAME
    if (name in tried) return null
    val info = tmdb.forDetail(d)
    val embed = (if (vo) tmdb.vidoraPlayer(info, d, ep) else tmdb.fluxoraPlayer(info, d, ep, "vf")) ?: return null
    return buildMeta(d, group, m.episodeIndex, ep, site.size + if (vo) 0 else 1, embed, null)
}

fun fmtTime(sec: Double): String {
    val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}
