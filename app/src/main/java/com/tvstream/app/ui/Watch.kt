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

fun fmtTime(sec: Double): String {
    val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}
