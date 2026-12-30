package com.tvstream.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate

/** Calendrier des sorties : prochains épisodes des séries et animés suivis, et films attendus (dates TMDB). */
object ReleaseCalendar {
    private const val DAYS = 60L

    /** [label] = « Saison 2 · Épisode 5 », [name] = titre de l'épisode s'il est connu. */
    data class Event(val item: MediaItem, val date: LocalDate, val label: String, val name: String?)
    data class Day(val date: LocalDate, val events: List<Event>)

    /** Titres suivis par le profil : change quand il faut recharger la page. */
    fun key(): String = (Follow.series(Profiles.current?.id) + Follow.films(Profiles.current?.id)).joinToString("|") { it.url }

    suspend fun load(today: LocalDate = LocalDate.now()): List<Day> {
        val id = Profiles.current?.id
        val series = Follow.series(id); val films = Follow.films(id)
        if (series.isEmpty() && films.isEmpty()) return emptyList()
        val (shows, movies) = coroutineScope {
            val a = series.map { s -> async { Tmdb.forWatch(WatchMeta(s.url, s.title, s.poster, true))?.first?.let { s to it } } }
            val b = films.map { f -> async { Tmdb.forWatch(WatchMeta(f.url, f.title, f.poster, false))?.first?.let { f to it } } }
            a.awaitAll().filterNotNull() to b.awaitAll().filterNotNull()
        }
        if (shows.isEmpty() && movies.isEmpty()) throw Exception("Les dates n'ont pas pu être chargées. Vérifie la connexion.")
        val last = today.plusDays(DAYS)
        val events = coroutineScope {
            // plusieurs saisons d'une même série : une seule fois
            shows.filter { it.second.tv }.groupBy { it.second.id }.values.map { same ->
                async { episodes(same.map { it.first }, Tmdb.airings(same[0].second, today), today, last) }
            }.awaitAll().flatten()
        } + movies.filter { !it.second.tv }.mapNotNull { (f, info) ->
            val date = day(info.release)?.takeIf { it in today..last } ?: return@mapNotNull null
            Event(MediaItem(f.url, Tmdb.cleanTitle(f.title), f.poster.orEmpty()), date, "Film · sortie au cinéma", null)
        }
        return events.groupBy { it.date }.toSortedMap().map { (d, l) -> Day(d, l) }
    }

    private fun day(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Épisodes d'une série, un seul élément par jour (« Épisodes 1 à 8 » quand tout sort d'un coup). [items] : ses fiches suivies, la dernière regardée d'abord. */
    internal fun episodes(items: List<Profiles.ListItem>, airings: List<Tmdb.Airing>, from: LocalDate, to: LocalDate): List<Event> =
        airings.mapNotNull { a -> day(a.date)?.takeIf { it in from..to }?.let { it to a } }
            .groupBy({ it.first to it.second.season }, { it.second }).map { (k, eps) ->
                val (date, season) = k
                val sorted = eps.sortedBy { it.episode }
                // la fiche de la bonne saison si elle est suivie
                val f = items.firstOrNull { Tmdb.seasonIn(it.title, it.url) == season } ?: items[0]
                val number = if (sorted.size == 1) "Épisode ${sorted[0].episode}" else "Épisodes ${sorted.first().episode} à ${sorted.last().episode}"
                Event(MediaItem(f.url, Tmdb.cleanTitle(f.title), f.poster.orEmpty()), date, if (season > 0) "Saison $season · $number" else "Spécial · $number", sorted.singleOrNull()?.name)
            }

    /** « Aujourd'hui », « Demain », sinon le jour de la semaine. */
    fun dayName(d: LocalDate, today: LocalDate): String = when (d.toEpochDay() - today.toEpochDay()) {
        0L -> "Aujourd'hui"
        1L -> "Demain"
        else -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.FRANCE).replaceFirstChar { it.uppercase() }
    }

    fun inDays(d: LocalDate, today: LocalDate): String? = (d.toEpochDay() - today.toEpochDay()).takeIf { it > 1 }?.let { "dans $it jours" }

    fun month(d: LocalDate): String = d.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.FRANCE).trimEnd('.')
}
