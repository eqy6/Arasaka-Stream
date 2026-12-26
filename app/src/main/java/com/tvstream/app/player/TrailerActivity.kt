package com.tvstream.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.tvstream.app.BuildConfig

/**
 * Bande-annonce en plein écran, avec le lecteur officiel de YouTube.
 * Vidéo refusée hors de YouTube : la suivante de la liste, sinon l'appli YouTube.
 * Télécommande : OK = pause, gauche / droite = 10 s, Retour = fermer.
 */
class TrailerActivity : ComponentActivity() {
    companion object {
        fun start(ctx: Context, ids: List<String>) {
            if (ids.isNotEmpty()) ctx.startActivity(Intent(ctx, TrailerActivity::class.java).putExtra("ids", ids.toTypedArray()))
        }
    }

    private lateinit var web: WebView
    private val ui = Handler(Looper.getMainLooper())
    private val ids by lazy { intent.getStringArrayExtra("ids")?.toList().orEmpty() }
    private var index = 0
    private val tooLong = Runnable { log("rien après 20 s"); openYoutube() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ids.isEmpty()) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            addJavascriptInterface(Bridge(), "Trailer")
            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565)
            }
            webViewClient = object : WebViewClient() {
                // « Regarder sur YouTube », lien d'une pub : hors de l'app
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    if (request.hasGesture()) openOutside(request.url)
                    return true
                }
            }
        }
        setContentView(web)
        load()
    }

    private fun load() {
        ui.removeCallbacks(tooLong); ui.postDelayed(tooLong, 20_000)
        log("essai ${ids[index]}")
        // YouTube exige de savoir quelle app lit la vidéo (adresse d'origine), sinon « erreur 153 »
        val origin = "https://${BuildConfig.APPLICATION_ID}"
        web.loadDataWithBaseURL("$origin/", """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="p"></div><script>
var p;function onYouTubeIframeAPIReady(){p=new YT.Player('p',{videoId:'${ids[index]}',width:'100%',height:'100%',
playerVars:{autoplay:1,playsinline:1,fs:0,rel:0,hl:'fr',origin:'$origin'},
events:{onReady:function(){p.playVideo();setInterval(captions,1000)},onError:function(e){Trailer.error(e.data)},onStateChange:function(e){Trailer.state(e.data)},onApiChange:captions}})}
// sous-titres automatiques en français = vidéo déjà parlée en français : inutiles
// (YouTube les remet au démarrage : coupés pendant 10 s de lecture, ensuite le bouton CC reste libre)
function captions(){try{if(p.getCurrentTime()>10)return;var t=p.getOption('captions','track');if(t&&t.kind=='asr'&&/^fr/.test(t.languageCode||''))p.unloadModule('captions')}catch(e){}}
function cmd(c,v){if(!p||!p.getPlayerState)return;if(c=='toggle'){p.getPlayerState()==1?p.pauseVideo():p.playVideo()}
else if(c=='pause')p.pauseVideo();else p.seekTo(Math.max(0,p.getCurrentTime()+v),true)}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>""", "text/html", "utf-8", null)
    }

    private inner class Bridge {
        @JavascriptInterface fun error(code: Int) = ui.post {
            log("erreur $code")
            if (isFinishing) return@post
            if (index < ids.lastIndex) { index++; load() } else openYoutube()
        }
        @JavascriptInterface fun state(s: Int) = ui.post {
            log("état $s")
            if (s == 1 || s == 3) ui.removeCallbacks(tooLong)
            if (s == 0) finish()
        }
    }

    private fun openYoutube() {
        if (isFinishing) return
        openOutside(Uri.parse("https://www.youtube.com/watch?v=${ids[0]}"))
        finish()
    }

    private fun openOutside(url: Uri) {
        if (url.scheme != "https" && url.scheme != "http") return
        if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
            Toast.makeText(applicationContext, "Bande-annonce impossible à lire ici.", Toast.LENGTH_LONG).show()
    }

    private fun js(c: String, v: Int = 0) = web.evaluateJavascript("cmd('$c',$v)", null)

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val act: (() -> Unit)? = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> ({ if (e.repeatCount == 0) js("toggle") })
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> ({ js("seek", -10) })
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> ({ js("seek", 10) })
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> ({})
            else -> null
        }
        if (act == null) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) act()
        return true
    }

    override fun onPause() { super.onPause(); if (::web.isInitialized) { js("pause"); web.onPause() } }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); if (::web.isInitialized) web.destroy(); super.onDestroy() }

    private fun log(m: String) = android.util.Log.i("TVStream", "BANDE_ANNONCE $m").let { }
}