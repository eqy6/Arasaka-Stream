package com.tvstream.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Copie des profils entre le téléphone et la TV, par le Wi-Fi (voir Cast) : un texte JSON.
 * Recevoir une copie AJOUTE : rien de ce qui est déjà sur l'appareil n'est effacé.
 */
object Backup {
    private const val TYPE = "arasaka-profils"
    private val LISTS = listOf("list", "films", Follow.SOON)

    fun export(): String {
        val profiles = JSONArray()
        Profiles.list().forEach { p ->
            val o = JSONObject().put("id", p.id).put("name", p.name).put("avatar", p.avatar).put("lang", p.lang)
            o.put("prog", Profiles.raw("prog_${p.id}")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject())
            LISTS.forEach { k -> o.put(k, Profiles.raw("${k}_${p.id}")?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()) }
            o.put("seen", JSONArray(Profiles.rawSet("seen_${p.id}").toList()))
            profiles.put(o)
        }
        return JSONObject().put("type", TYPE).put("version", 1).put("profiles", profiles).toString()
    }

    private fun web(url: String) = url.startsWith("https://") || url.startsWith("http://")

    /** Ajoute les profils reçus et retourne leurs noms. Lève une erreur claire si le texte n'en contient pas. */
    fun merge(text: String): List<String> {
        val root = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optString("type") == TYPE }
            ?: throw IllegalArgumentException("Les données reçues ne sont pas des profils Arasaka.")
        val arr = root.optJSONArray("profiles") ?: JSONArray()
        val names = ArrayList<String>()
        for (i in 0 until minOf(arr.length(), 30)) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim().take(40).ifEmpty { "Profil" }
            val id = o.optString("id").takeIf { Regex("[A-Za-z0-9-]{1,40}").matches(it) }
            // même profil (même appareil), sinon même prénom (téléphone et TV ont chacun créé le leur), sinon nouveau
            val here = Profiles.list().let { l -> l.firstOrNull { it.id == id } ?: l.firstOrNull { it.name.equals(name, true) } }
                ?: Profiles.create(name, o.optInt("avatar"), if (o.optString("lang") == "VOSTFR") "VOSTFR" else "VF")
            mergeProgress(here.id, o.optJSONObject("prog") ?: JSONObject())
            LISTS.forEach { k -> mergeList("${k}_${here.id}", o.optJSONArray(k) ?: JSONArray()) }
            val seen = o.optJSONArray("seen") ?: JSONArray()
            Profiles.putRawSet("seen_${here.id}", Profiles.rawSet("seen_${here.id}") + (0 until seen.length()).map { seen.optString(it) }.filter(::web))
            names += here.name
        }
        if (names.isEmpty()) throw IllegalArgumentException("Aucun profil reçu.")
        return names
    }

    /** Titre commencé des deux côtés : la lecture la plus récente gagne. */
    private fun mergeProgress(id: String, other: JSONObject) {
        val mine = Profiles.raw("prog_$id")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        other.keys().asSequence().toList().forEach { url ->
            val e = other.optJSONObject(url) ?: return@forEach
            if (!web(url) || !web(e.optJSONObject("meta")?.optString("pageUrl").orEmpty())) return@forEach
            if ((mine.optJSONObject(url)?.optLong("at") ?: -1) < e.optLong("at")) mine.put(url, e)
        }
        Profiles.putRaw("prog_$id", mine.toString())
    }

    private fun mergeList(key: String, other: JSONArray) {
        val out = Profiles.raw(key)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
        val have = (0 until out.length()).mapNotNull { out.optJSONObject(it)?.optString("url") }.toHashSet()
        for (i in 0 until other.length()) other.optJSONObject(i)?.let { if (web(it.optString("url")) && have.add(it.optString("url"))) out.put(it) }
        Profiles.putRaw(key, out.toString())
    }
}
