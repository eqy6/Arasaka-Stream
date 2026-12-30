package com.tvstream.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tvstream.app.data.Prefs
import com.tvstream.app.data.Profiles
import com.tvstream.app.data.ReleaseCalendar
import com.tvstream.app.data.Tmdb
import com.tvstream.app.ui.Entry
import com.tvstream.app.ui.Load
import com.tvstream.app.ui.LocalDims
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.LocalNav
import com.tvstream.app.ui.LocalWide
import com.tvstream.app.ui.Screen
import com.tvstream.app.ui.components.ErrorView
import com.tvstream.app.ui.components.Loading
import com.tvstream.app.ui.components.PageHeader
import com.tvstream.app.ui.components.TvFocusable
import com.tvstream.app.ui.components.TvLazyRow
import com.tvstream.app.ui.components.TvScrollPage
import com.tvstream.app.ui.components.rememberRowEntry
import com.tvstream.app.ui.components.rememberTvListState
import com.tvstream.app.ui.components.rememberTvScroll
import com.tvstream.app.ui.components.rememberWide
import com.tvstream.app.ui.components.tvPage
import com.tvstream.app.ui.rememberLoad
import com.tvstream.app.ui.theme.Ambient
import com.tvstream.app.ui.theme.TvColors
import com.tvstream.app.ui.theme.ambientBackground
import java.time.LocalDate

/** Calendrier des sorties, jour par jour. TV et tablette : la date à gauche, une rangée par jour. Téléphone : une liste. */
@Composable
fun CalendarScreen(entry: Entry) {
    val nav = LocalNav.current
    val back = "Retour" to { nav.pop(); Unit }
    if (!Tmdb.enabled) return ErrorView("Le calendrier a besoin des « Images et infos TMDB ». Tu peux les activer dans Réglages, Lecture.",
        listOf("Ouvrir les réglages" to { nav.replace(Screen.Settings) }, back), "Calendrier")
    val today = remember { LocalDate.now() }
    @Suppress("UNUSED_VARIABLE") val v = Profiles.version
    val (state, retry) = rememberLoad(entry, "cal|$today|${Prefs.version}|${ReleaseCalendar.key()}") { ReleaseCalendar.load(today) }
    when (state) {
        Load.Loading -> Loading()
        is Load.Error -> ErrorView(state.message, listOf("Réessayer" to retry, back))
        is Load.Ok -> if (state.data.isEmpty()) ErrorView("Aucune sortie annoncée pour l'instant.\nLes séries que tu commences, et celles que tu ajoutes à ta liste, s'affichent ici dès qu'un épisode a une date.", listOf(back), "Calendrier")
            else Days(entry, state.data, today)
    }
}

@Composable
private fun Days(entry: Entry, days: List<ReleaseCalendar.Day>, today: LocalDate) {
    val big = LocalIsTv.current || LocalWide.current
    val pad = LocalDims.current.pad
    val list = rememberTvListState()
    val scroll = rememberTvScroll(list, cards = false)
    Box(Modifier.fillMaxSize().ambientBackground(0.5f)) {
        TvScrollPage(scroll) {
            LazyColumn(Modifier.fillMaxSize().tvPage(scroll), list,
                contentPadding = PaddingValues(top = if (LocalIsTv.current) 32.dp else 8.dp, bottom = 40.dp + LocalDims.current.bottomInset)) {
                item(key = "top") {
                    PageHeader("Calendrier", "Dates de première diffusion. Sur le site, l'épisode peut arriver un peu plus tard.", Modifier.padding(horizontal = pad))
                }
                itemsIndexed(days, key = { _, d -> d.date.toString() }) { i, d -> if (big) WideDay(entry, d, today, i == 0) else PhoneDay(d, today) }
            }
        }
    }
}

/** Feuille de calendrier : mois en haut, numéro du jour en grand. Celle d'aujourd'hui est en couleur. */
@Composable
private fun Leaf(d: LocalDate, today: Boolean, big: Boolean) {
    val accent = Ambient.tint.accent
    Column(Modifier.width(if (big) 76.dp else 54.dp).clip(RoundedCornerShape(if (big) 16.dp else 13.dp)).background(if (today) accent else Color.White.copy(alpha = 0.1f)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(ReleaseCalendar.month(d), fontSize = if (big) 14.sp else 11.sp, lineHeight = if (big) 18.sp else 14.sp, fontWeight = FontWeight.Bold,
            color = if (today) TvColors.Ink else accent, modifier = Modifier.padding(top = if (big) 8.dp else 6.dp))
        Text("${d.dayOfMonth}", fontSize = if (big) 34.sp else 24.sp, lineHeight = if (big) 38.sp else 27.sp, fontWeight = FontWeight.ExtraBold,
            color = if (today) TvColors.Ink else TvColors.Text, modifier = Modifier.padding(bottom = if (big) 8.dp else 6.dp))
    }
}

@Composable
private fun WideDay(entry: Entry, day: ReleaseCalendar.Day, today: LocalDate, first: Boolean) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = LocalDims.current.pad, top = 14.dp)) {
        Column(Modifier.width(128.dp).padding(top = 12.dp)) {
            Leaf(day.date, day.date == today, true)
            Text(ReleaseCalendar.dayName(day.date, today), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 1, modifier = Modifier.padding(top = 10.dp))
            ReleaseCalendar.inDays(day.date, today)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim) }
        }
        val rowState = rememberLazyListState()
        val row = rememberRowEntry(rowState, entry.focusKey) { it.startsWith("c|${day.date}|") }
        TvLazyRow(row.modifier.weight(1f), rowState, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(start = 14.dp, end = LocalDims.current.pad, top = 12.dp, bottom = 12.dp)) {
            itemsIndexed(day.events, key = { _, e -> e.item.url + e.label }) { i, e ->
                val key = "c|${day.date}|${e.item.url}${e.label}"
                val image = rememberWide(e.item)
                Column(Modifier.width(236.dp)) {
                    TvFocusable({ nav.push(Screen.Detail(e.item.url, e.item.title, e.item.poster)) }, Modifier.width(236.dp).height(133.dp), RoundedCornerShape(14.dp), 1.05f,
                        focusRequester = row.at(key, i), requestInitialFocus = entry.focusKey == key || (entry.focusKey == null && first && i == 0),
                        onFocused = { entry.focusKey = key; row.focused(key); Ambient.follow(ctx, image) }) {
                        AsyncImage(image, e.item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(TvColors.SurfaceHi))
                    }
                    EventText(e, Modifier.padding(top = 9.dp))
                }
            }
        }
    }
}

@Composable
private fun PhoneDay(day: ReleaseCalendar.Day, today: LocalDate) {
    val nav = LocalNav.current
    Column(Modifier.fillMaxWidth().padding(horizontal = LocalDims.current.pad).padding(top = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Leaf(day.date, day.date == today, false)
            Column(Modifier.padding(start = 14.dp)) {
                Text(ReleaseCalendar.dayName(day.date, today), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = TvColors.Text)
                ReleaseCalendar.inDays(day.date, today)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim) }
            }
        }
        day.events.forEach { e ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f))
                .clickable { nav.push(Screen.Detail(e.item.url, e.item.title, e.item.poster)) }, verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(rememberWide(e.item), null, contentScale = ContentScale.Crop, modifier = Modifier.width(136.dp).height(82.dp).background(TvColors.SurfaceHi))
                EventText(e, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun EventText(e: ReleaseCalendar.Event, modifier: Modifier) = Column(modifier) {
    Text(e.item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TvColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(e.label, style = MaterialTheme.typography.bodyMedium, color = TvColors.Text.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    e.name?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TvColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
