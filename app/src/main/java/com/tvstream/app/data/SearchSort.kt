package com.tvstream.app.data

import java.text.Normalizer

/**
 * Remet dans l'ordre les résultats d'une recherche : les titres d'une même saga sont regroupés
 * (à la place du premier d'entre eux, l'ordre de pertinence des sagas est gardé), puis triés par
 * numéro (saison, partie, suite « 2 », « VI »…) et par année.
 */
object SearchSort {
    private val ROMAN = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6, "vii" to 7, "viii" to 8, "ix" to 9, "x" to 10)
    private val SEASON = Regex("""\b(saison|season)\s+(\d{1,3})\b""")
    private val KEYWORD = Regex("""\b(partie|part|chapitre|chapter|volume|vol|tome|livre|book|film|movie)\s+(\d{1,3}|ii|iii|iv|vi|vii|viii|ix|x|v)\b""")
    private val YEAR = Regex("""\b(19[3-9]\d|20[0-4]\d)\b""")
    private val TRAILING_NUM = Regex("""\s(\d{1,2})$""")
    private val TRAILING_ROMAN = Regex("""\s(ii|iii|iv|vi|vii|viii|ix|x|v)$""")

    /** series = saisons d'une série : groupe à part des films du même nom (« Scream » film / série). */
    data class Key(val base: String, val num: Int, val year: Int, val series: Boolean = false) {
        val group get() = if (series) "$base#serie" else base
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun numOf(s: String) = s.toIntOrNull() ?: ROMAN[s] ?: 0

    fun key(title: String, subtitle: String? = null): Key {
        val full = norm(title)
        // titre de la saga = avant « : » ou « - » (« Hunger Games : La Révolte », « Stranger Things - Saison 4 »)
        val head = title.split(Regex("""\s[-–—|]\s|:""")).first()
        var base = norm(head)
        val year = YEAR.findAll(full).lastOrNull()?.value?.toInt() ?: 0
        base = base.replace(YEAR, " ").replace(Regex("\\s+"), " ").trim()

        val season = SEASON.find(full) ?: subtitle?.let { SEASON.find(norm(it)) }
        var num = season?.groupValues?.get(2)?.toInt() ?: KEYWORD.find(full)?.groupValues?.get(2)?.let(::numOf)
        // le mot-clé peut être dans le titre de la saga lui-même (« X Saison 2 ») : on le retire
        (SEASON.find(base) ?: KEYWORD.find(base))?.let { base = base.substring(0, it.range.first).trim() }
        if (num == null) {
            (TRAILING_NUM.find(base) ?: TRAILING_ROMAN.find(base))?.let { m ->
                num = numOf(m.groupValues[1]); base = base.substring(0, m.range.first).trim()
            }
        }
        if (base.isEmpty()) base = full
        return Key(base, num ?: 0, year, series = season != null)
    }

    fun sort(items: List<MediaItem>): List<MediaItem> {
        val keys = items.map { key(it.title, it.subtitle) }
        val groupRank = HashMap<String, Int>()
        keys.forEachIndexed { i, k -> groupRank.putIfAbsent(k.group, i) }
        return items.indices.sortedWith(
            compareBy<Int>({ groupRank[keys[it].group] }, { keys[it].num }, { keys[it].year }, { it })
        ).map { items[it] }
    }
}
