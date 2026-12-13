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
    val d = runCatching { Repository.detail(p.meta.pageUrl) }.getOrNull() ?: return false
    val g = d.langs.firstOrNull { it.lang == p.meta.lang } ?: d.langs.firstOrNull() ?: return false
    val idx = p.meta.episodeIndex + 1
    val next = g.episodes.getOrNull(idx) ?: return false
    val plIdx = p.meta.playerIndex.takeIf { it in next.players.indices } ?: 0
    val pl = next.players.getOrNull(plIdx) ?: return false
    launch(buildMeta(d, g, idx, next, plIdx, pl, null), 0.0)
    return true
}

fun fmtTime(sec: Double): String {
    val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
}
