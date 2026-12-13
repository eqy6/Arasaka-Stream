package com.tvstream.app.data

data class MediaItem(
    val url: String,
    val title: String,
    val poster: String?,
    val badges: List<String> = emptyList(),   // VF, VOSTFR, HD, "08 Final"...
    val subtitle: String? = null,              // "Saison 2 French · Episode 06", titre original...
) {
    val isTextOnly get() = poster == null
}

data class Section(val title: String, val items: List<MediaItem>, val moreUrl: String? = null)

data class NavLink(val title: String, val url: String)

data class HomeData(
    val sections: List<Section>,
    val films: NavLink?,
    val series: NavLink?,
    val animes: NavLink?,
    val genres: List<NavLink>,
    val extraLinks: List<NavLink>,
)

data class PageData(val title: String?, val items: List<MediaItem>, val nextPage: String?)

/** Élément à cliquer dans la vraie page (CSS + repli texte/ordinal). */
data class ClickTarget(val selector: String, val tag: String, val text: String, val ordinal: Int)

/** url = embed direct si connu ; sinon click = lecteur à déclencher dans la page (lien chiffré). */
data class Player(val name: String, val url: String?, val click: ClickTarget? = null, val host: String? = null)

data class Episode(val name: String, val number: Int?, val players: List<Player>, val pageUrl: String?, val click: ClickTarget? = null)

data class LangGroup(val lang: String, val episodes: List<Episode>)

data class Detail(
    val url: String,
    val title: String,
    val poster: String?,
    val badges: List<String>,
    val year: String?,
    val duration: String?,
    val genres: List<String>,
    val synopsis: String?,
    val info: List<Pair<String, String>>,
    val players: List<Player>,
    val langs: List<LangGroup>,
    val seasons: List<NavLink>,
    val quality: String? = null,
    val version: String? = null,
)

class ChallengeException(msg: String) : Exception(msg)
