package com.tvstream.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.tvstream.app.adblock.AdBlocker
import com.tvstream.app.data.Http
import com.tvstream.app.data.Prefs

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        com.tvstream.app.discord.DiscordPresence.init(this)
        val profPrefs = getSharedPreferences("tvstream_profiles", MODE_PRIVATE)
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        com.tvstream.app.data.Profiles.init(object : com.tvstream.app.data.Profiles.Store {
            override fun get(key: String) = profPrefs.getString(key, null)
            override fun put(key: String, value: String?) { profPrefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
            override fun getSet(key: String): Set<String> = profPrefs.getStringSet(key, emptySet())!!
            override fun putSet(key: String, value: Set<String>) = profPrefs.edit().putStringSet(key, value).apply()
            override fun onMain(f: () -> Unit) { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) f() else mainHandler.post(f) }
        })
        com.tvstream.app.data.Profiles.rebase(listOf(Prefs.baseUrl, Prefs.animeBaseUrl))
        com.tvstream.app.data.PlayerStats.init(this)
        deleteSharedPreferences("tmdb")     // anciennes correspondances (cartes sans année ni saison)
        val tmdbPrefs = getSharedPreferences("tmdb2", MODE_PRIVATE)
        com.tvstream.app.data.Tmdb.siteYear = { com.tvstream.app.data.Repository.detail(it).year }
        com.tvstream.app.data.Tmdb.init(object : com.tvstream.app.data.Tmdb.Store {
            override fun get(key: String) = tmdbPrefs.getString(key, null)
            override fun put(key: String, value: String) = tmdbPrefs.edit().putString(key, value).apply()
        }, BuildConfig.TMDB_TOKEN) { Prefs.tmdb }
        com.tvstream.app.data.WebSearch.appContext = this
        Http.init(this)
        AdBlocker.init(this)
        if (BuildConfig.IS_TV) startCastReceiver()
        // build debug uniquement : inspection des WebView via chrome://inspect
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        }
    }

    /** TV : reçoit les lectures « castées » depuis l'app du téléphone (même Wi-Fi). */
    private fun startCastReceiver() {
        val app = this
        com.tvstream.app.data.Cast.tvHandler = object : com.tvstream.app.data.Cast.TvHandler {
            override fun play(meta: com.tvstream.app.data.WatchMeta, seek: Double) {
                com.tvstream.app.player.PlayerActivity.current?.get()?.finish()
                android.widget.Toast.makeText(app, "📱 Lecture envoyée par le téléphone : ${meta.title}", android.widget.Toast.LENGTH_SHORT).show()
                com.tvstream.app.player.PlayerActivity.startWatch(app, meta, seek)
            }
            override fun command(cmd: String, value: Int) { com.tvstream.app.player.PlayerActivity.current?.get()?.remote(cmd, value) }
            override fun search(query: String) {
                // la vidéo en cours se ferme : la recherche s'affiche dans l'app
                com.tvstream.app.player.PlayerActivity.current?.get()?.let { it.remote("stop", 0) }
                android.widget.Toast.makeText(app, "📱 Recherche envoyée par le téléphone : $query", android.widget.Toast.LENGTH_SHORT).show()
                com.tvstream.app.data.Cast.incomingSearch = query
            }
            override fun status(): org.json.JSONObject =
                com.tvstream.app.player.PlayerActivity.current?.get()?.remoteStatus() ?: org.json.JSONObject().put("active", false)
        }
        com.tvstream.app.data.Cast.startServer(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(Http.imageClient)
            .crossfade(true)
            .build()
}
