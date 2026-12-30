package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tvstream.app.data.Detail
import com.tvstream.app.data.HomeData
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.Repository
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ArasakaWordmark
import com.tvstream.app.ui.components.Avatar
import com.tvstream.app.ui.components.Chip
import com.tvstream.app.ui.components.OverFade
import com.tvstream.app.ui.components.largePoster
import com.tvstream.app.ui.components.rememberPoster
import com.tvstream.app.ui.components.rememberReadyItem
import com.tvstream.app.ui.components.rememberTmdbInfo
import com.tvstream.app.ui.theme.Ambient
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.ambientBackground

/** Accueil téléphone : logo et profil, grande affiche, raccourcis, Reprendre, puis la mosaïque. */
@Composable
internal fun PhoneHomeContent(entry: Entry, home: HomeData) {
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    LazyColumn(
        Modifier.fillMaxSize().ambientBackground(0.5f), state = rememberLazyListState(),
        contentPadding = PaddingValues(bottom = 32.dp + LocalDims.current.bottomInset),
    ) {
        item(key = "ptop") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = LocalDims.current.pad, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (com.tvstream.app.BuildConfig.DISCORD) {
                    DiscordBadge(40.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Arasaka sur Discord") { nav.push(Screen.Discord) })
                    Spacer(Modifier.width(12.dp))
                }
                ArasakaWordmark(Modifier.width(150.dp).height(28.dp))
                Spacer(Modifier.weight(1f))
                Profiles.current?.let { p ->
                    Avatar(p.avatar, 40.dp, Modifier.clip(CircleShape).clickable(onClickLabel = "Changer de profil") { nav.resetTo(Screen.Profiles) })
                }
            }
        }
        item(key = "phero") { PhoneHero(home) }
        item(key = "pshort") {
            val shortcuts = buildList {
                home.films?.let { add("Films" to { nav.push(Screen.Browse("Films", it.url)) }) }
                home.series?.let { add("Séries" to { nav.push(Screen.Browse("Séries", it.url)) }) }
                if (home.genres.isNotEmpty()) add("Genres" to { nav.push(Screen.Genres(home.genres)) })
                add("Calendrier" to { nav.push(Screen.Calendar) })
                home.extraLinks.take(3).forEach { l -> add(l.title to { nav.push(Screen.Browse(l.title, l.url)) }) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = LocalDims.current.pad, vertical = 14.dp)) {
                items(shortcuts.size) { i ->
                    val (label, action) = shortcuts[i]
                    Chip(label, action, padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
        item(key = "news") { NewsRow(entry) }
        item(key = "resume") { ResumeRow(entry) }
        homeSections(entry, home)
    }
}

/** Grande affiche : change seule toutes les 7 s, ou d'un balayage du doigt. Ses couleurs donnent le ton de la page. */
@Composable
private fun PhoneHero(home: HomeData) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val items = remember(home) { heroItems(home) }
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }   // relance le minuteur après un balayage
    LaunchedEffect(items, tick) {
        while (true) {
            // un film est en cours : le bandeau ne travaille plus derrière
            if (com.tvstream.app.player.PlayerActivity.current?.get() != null) { kotlinx.coroutines.delay(3_000); continue }
            kotlinx.coroutines.delay(4_000)
            runCatching { Repository.detail(items[(idx + 1) % items.size].url) }   // titre suivant prêt d'avance
            kotlinx.coroutines.delay(3_000); idx = (idx + 1) % items.size
        }
    }
    val item = rememberReadyItem(items, idx)
    val detail by produceState<Detail?>(null, item.url) { value = runCatching { Repository.detail(item.url) }.getOrNull() }
    val tm = rememberTmdbInfo(item.url)
    val poster = rememberPoster(item)
    LaunchedEffect(poster) { Ambient.follow(ctx, poster) }

    val wide = com.tvstream.app.ui.LocalWide.current
    val screenH = LocalConfiguration.current.screenHeightDp
    Box(
        Modifier.fillMaxWidth().padding(horizontal = LocalDims.current.pad).height((screenH * 0.56f).coerceIn(320f, 520f).dp).clip(RoundedCornerShape(26.dp))
            .pointerInput(items) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total < -80) { idx = (idx + 1) % items.size; tick++ }
                        else if (total > 80) { idx = (idx - 1 + items.size) % items.size; tick++ }
                    },
                ) { _, dx -> total += dx }
            }
            .clickable { nav.push(Screen.Detail(item.url, item.title, item.poster)) }
    ) {
        OverFade(item, Modifier.fillMaxSize(), 500, "phoneHero") { it ->
            // tablette à l'horizontale : image large du titre, l'affiche en hauteur serait coupée
            val large = if (wide) com.tvstream.app.ui.components.rememberWide(it) else null
            val poster = largePoster(rememberPoster(it))
            val image = if (large != null) largePoster(large.replace("/w780/", "/w1280/")) else poster
            AsyncImage(image, it.title, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().background(TvColors.Surface))
        }
        if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.8f), 0.4f to Color.Black.copy(alpha = 0.45f), 0.75f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 0.92f to Color.Black.copy(alpha = if (wide) 0.6f else 0.88f))))
        // texte : remplacé d'un coup (deux titres superposés seraient illisibles)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (wide) 0.56f else 1f).padding(if (wide) 32.dp else 18.dp)) {
            if (wide && tm?.logo != null) AsyncImage(tm.logo, item.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.width(360.dp).height(if (screenH < 700) 80.dp else 120.dp))
            else Text(com.tvstream.app.data.Tmdb.cleanTitle(item.title), fontSize = if (wide) 42.sp else 28.sp, lineHeight = if (wide) 45.sp else 31.sp, fontWeight = FontWeight.ExtraBold,
                color = TvColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            InfoLine(tm?.rating, listOfNotNull(detail?.year, detail?.duration, detail?.genres?.firstOrNull()), Modifier.padding(top = if (wide) 14.dp else 6.dp).height(22.dp))
            if (wide) (detail?.synopsis ?: tm?.overview)?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = TvColors.Text, maxLines = if (screenH < 700) 2 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(24.dp)).background(TvColors.Ivory)
                    .clickable { nav.push(Screen.Detail(item.url, item.title, item.poster)) }.padding(horizontal = 24.dp, vertical = 13.dp)) {
                    Text("Voir la fiche", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = TvColors.Ink)
                }
                val listed = Profiles.inList(item.url)
                Chip(if (listed) "Dans ma liste" else "Ma liste", { Profiles.toggleList(item.url, item.title, item.poster) }, selected = listed,
                    padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp))
            }
        }
    }
}
