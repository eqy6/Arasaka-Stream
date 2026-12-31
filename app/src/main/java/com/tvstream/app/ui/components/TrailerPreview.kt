package com.tvstream.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.tvstream.app.BuildConfig
import com.tvstream.app.data.MediaItem
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Tmdb
import com.tvstream.app.ui.theme.Ambient
import com.tvstream.app.ui.theme.TvColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * TV : rester deux secondes sur une affiche l'agrandit et lance la bande-annonce dedans (lecteur officiel de YouTube).
 * Le grand cadre est posé par-dessus la page : elle ne bouge pas, et la sélection reste sur la carte (OK ouvre la fiche).
 */
object TrailerPreview {
    internal class Shown(val owner: Any, val item: MediaItem, val info: Tmdb.Info, val from: Rect)

    internal var shown by mutableStateOf<Shown?>(null)
    /** Faux quand un film, une fenêtre ou une autre appli est par-dessus. */
    internal var allowed = false

    internal fun close(owner: Any) { if (shown?.owner === owner) shown = null }
}

/** À poser sur une carte. Sans effet sur téléphone. */
fun Modifier.trailerPreview(item: MediaItem): Modifier = if (BuildConfig.IS_TV) then(PreviewElement(item)) else this

private data class PreviewElement(val item: MediaItem) : ModifierNodeElement<PreviewNode>() {
    override fun create() = PreviewNode(item)
    override fun update(node: PreviewNode) { node.item = item }
}

private class PreviewNode(var item: MediaItem) : Modifier.Node(), FocusEventModifierNode {
    private var had = false
    private var job: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus == had) return
        had = focusState.hasFocus
        if (had) start() else stop()
    }

    private fun start() {
        job?.cancel()
        if (!Prefs.trailerPreview) return
        job = coroutineScope.launch {
            // rien n'est demandé tant qu'on ne fait que passer
            delay(900)
            val asked = System.nanoTime()
            val info = Tmdb.forCard(item) ?: return@launch
            if (info.backdrop == null && info.trailers.isEmpty()) return@launch
            delay((1100 - (System.nanoTime() - asked) / 1_000_000).coerceAtLeast(0))
            if (!isAttached || !had || !TrailerPreview.allowed) return@launch
            val c = requireLayoutCoordinates()
            val at = c.positionInRoot()
            TrailerPreview.shown = TrailerPreview.Shown(this@PreviewNode, item, info, Rect(at.x, at.y, at.x + c.size.width, at.y + c.size.height))
        }
    }

    private fun stop() { job?.cancel(); TrailerPreview.close(this) }

    override fun onDetach() { had = false; stop() }
}

private val WIDTH = 440.dp
private val VIDEO = WIDTH * 0.5625f
private val HEIGHT = VIDEO + 112.dp

/** À poser une seule fois, par-dessus les pages. */
@Composable
fun TrailerPreviewHost() {
    val ctx = LocalContext.current
    val player = remember { TrailerWeb(ctx) }
    val owner = LocalLifecycleOwner.current
    val front = LocalWindowInfo.current.isWindowFocused
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumed = true
            if (e == Lifecycle.Event.ON_PAUSE) resumed = false
            // un film commence : toute la mémoire pour lui
            if (e == Lifecycle.Event.ON_STOP) player.release()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o); player.release() }
    }
    LaunchedEffect(front, resumed) {
        TrailerPreview.allowed = front && resumed
        if (!TrailerPreview.allowed) TrailerPreview.shown = null
    }

    val wanted = TrailerPreview.shown
    var last by remember { mutableStateOf<TrailerPreview.Shown?>(null) }      // encore affiché pendant la fermeture
    var open by remember { mutableStateOf(false) }                            // agrandi : la vidéo peut arriver
    val grow = remember { Animatable(0f) }
    LaunchedEffect(wanted) {
        open = false
        if (wanted != null) {
            grow.snapTo(0f); last = wanted
            grow.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
            open = true
        } else {
            player.stop()
            grow.animateTo(0f, tween(170))
            last = null
        }
    }
    // posé à l'ouverture seulement : il passe avant le « Retour » de la page
    if (wanted != null) BackHandler { TrailerPreview.shown = null }

    val s = last ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val w = with(d) { WIDTH.toPx() }; val h = with(d) { HEIGHT.toPx() }; val edge = with(d) { 24.dp.toPx() }
        val left = (s.from.center.x - w / 2).coerceIn(edge, maxOf(edge, constraints.maxWidth - w - edge))
        val top = (s.from.center.y - h / 2).coerceIn(edge, maxOf(edge, constraints.maxHeight - h - edge))
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier.offset { IntOffset(left.toInt(), top.toInt()) }.size(WIDTH, HEIGHT)
                .graphicsLayer {
                    // part du milieu de la carte et prend sa place
                    val g = grow.value
                    val small = (s.from.height / h).coerceIn(0.4f, 0.95f)
                    scaleX = small + (1f - small) * g; scaleY = scaleX
                    translationX = (s.from.center.x - left - w / 2) * (1f - g)
                    translationY = (s.from.center.y - top - h / 2) * (1f - g)
                    alpha = (g * 2.5f).coerceAtMost(1f)
                }
                .clip(shape).background(TvColors.Surface).border(3.dp, Ambient.tint.accent, shape).padding(3.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(VIDEO)) {
                AsyncImage(s.info.backdrop?.replace("/w1280/", "/w780/") ?: s.info.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (open && s.info.trailers.isNotEmpty()) AndroidView({ player.start(s.info.trailers) }, Modifier.fillMaxSize())
            }
            // le texte est sous la vidéo : rien ne doit la recouvrir
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(s.info.title.ifEmpty { s.item.title }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s.info.rating.takeIf { it > 0 }?.let { "★ " + String.format(Locale.FRANCE, "%.1f", it) }, s.info.year, s.info.genres.take(2).joinToString(", ").ifEmpty { null })
                    .joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Ambient.tint.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                s.info.overview?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** Un seul lecteur YouTube, gardé un moment entre deux affiches (la vidéo suivante part plus vite), puis libéré. */
private class TrailerWeb(private val ctx: Context) {
    private var web: WebView? = null
    private var on = false
    private var ready = false
    private var ids = emptyList<String>()
    private val ui = Handler(Looper.getMainLooper())
    private val free = Runnable { release() }

    fun start(list: List<String>): View {
        ui.removeCallbacks(free)
        val w = web ?: create().also { web = it }
        (w.parent as? ViewGroup)?.removeView(w)
        w.animate().cancel(); w.alpha = 0f
        w.onResume()
        on = true; ids = list
        if (ready) play()
        return w
    }

    private fun play() { web?.evaluateJavascript("show([${ids.joinToString(",") { "'$it'" }}])", null) }

    fun stop() {
        if (!on) return
        on = false
        web?.let { it.animate().cancel(); it.alpha = 0f; it.evaluateJavascript("hide()") { _ -> if (!on) web?.onPause() } }
        ui.removeCallbacks(free); ui.postDelayed(free, 60_000)
    }

    fun release() {
        ui.removeCallbacks(free)
        on = false; ready = false
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() = WebView(ctx).apply {
        // taille du cadre : sinon la page se croit haute de 0 et la vidéo reste noire
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.BLACK)
        // la sélection reste sur la carte
        isFocusable = false; isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        addJavascriptInterface(Bridge(), "Trailer")
        webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame
            // mémoire reprise par la TV : on garde l'image, l'app ne se ferme pas
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { if (view === web) release(); return true }
        }
        // YouTube exige de savoir quelle app lit la vidéo (adresse d'origine)
        val origin = "https://${BuildConfig.APPLICATION_ID}"
        loadDataWithBaseURL("$origin/", """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="p"></div><script>
var p,ids=[],i=0,on=false;
function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',
playerVars:{autoplay:1,controls:0,disablekb:1,playsinline:1,fs:0,rel:0,hl:'fr',iv_load_policy:3,origin:'$origin'},
events:{onReady:function(){Trailer.ready();setInterval(captions,1000)},
onError:function(e){Trailer.log('erreur '+e.data);if(on&&++i<ids.length)p.loadVideoById(ids[i])},
onStateChange:function(e){if(!on){if(e.data==1)p.stopVideo();return}if(e.data==1)Trailer.playing();if(e.data==0)Trailer.ended()}}})}
function show(l){ids=l;i=0;on=true;p.loadVideoById(l[0])}
function hide(){on=false;if(p&&p.stopVideo)p.stopVideo()}
function captions(){try{if(!on||p.getCurrentTime()>10)return;var t=p.getOption('captions','track');if(t&&t.kind=='asr'&&/^fr/.test(t.languageCode||''))p.unloadModule('captions')}catch(e){}}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>""", "text/html", "utf-8", null)
    }

    private inner class Bridge {
        @JavascriptInterface fun ready() = ui.post { if (web != null) { ready = true; if (on) play() } }
        @JavascriptInterface fun playing() = ui.post { if (on) { log("lecture"); web?.animate()?.alpha(1f)?.setDuration(350)?.start() } }
        @JavascriptInterface fun ended() = ui.post { if (on) web?.animate()?.alpha(0f)?.setDuration(350)?.start() }
        @JavascriptInterface fun log(m: String) { android.util.Log.i("TVStream", "APERCU $m") }
    }
}
