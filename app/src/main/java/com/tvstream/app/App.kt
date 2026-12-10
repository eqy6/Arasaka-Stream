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
        com.tvstream.app.data.Profiles.init(this)
        com.tvstream.app.data.WebSearch.appContext = this
        Http.init(this)
        AdBlocker.init(this)
        // build debug uniquement : inspection des WebView via chrome://inspect
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(Http.imageClient)
            .crossfade(true)
            .build()
}
