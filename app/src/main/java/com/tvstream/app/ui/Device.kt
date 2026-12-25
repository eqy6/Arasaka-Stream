package com.tvstream.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Même app, deux interfaces : TV (télécommande, menu à gauche) ou téléphone (tactile, barre en bas). */
/** Fixé par la variante compilée : APK « tv » ou APK « mobile ». */
@Suppress("UNUSED_PARAMETER")
fun isTvDevice(ctx: Context): Boolean = com.tvstream.app.BuildConfig.IS_TV

data class Dims(
    val pad: Dp,          // marge latérale des pages
    val cardW: Dp,        // largeur des affiches
    val tileW: Dp,        // largeur des tuiles texte
    val bottomInset: Dp,  // place réservée à la barre du bas (téléphone)
)

val TvDims = Dims(pad = 40.dp, cardW = 150.dp, tileW = 360.dp, bottomInset = 0.dp)
val PhoneDims = Dims(pad = 16.dp, cardW = 112.dp, tileW = 280.dp, bottomInset = 112.dp)
/** Tablette tenue à l'horizontale : même app tactile, mais marges, affiches et pages pensées pour la largeur. */
val WideDims = Dims(pad = 32.dp, cardW = 150.dp, tileW = 340.dp, bottomInset = 104.dp)

/** Tablette (petit côté d'au moins 600 dp) à l'horizontale ; les téléphones gardent leur affichage, même tournés. */
fun isWide(c: Configuration): Boolean = c.smallestScreenWidthDp >= 600 && c.screenWidthDp >= 840 && c.screenWidthDp > c.screenHeightDp

val LocalWide = androidx.compose.runtime.compositionLocalOf { false }
val LocalIsTv = staticCompositionLocalOf { true }
val LocalDims = androidx.compose.runtime.compositionLocalOf { TvDims }
/** TV : place à laisser en haut pour la barre d'onglets (0 si elle n'est pas affichée). */
val LocalTopInset = androidx.compose.runtime.compositionLocalOf { 0.dp }
/** TV : élément principal de la page (« Voir la fiche » sur l'accueil), visé par ▼ depuis la barre du haut. */
class MainTarget {
    val fr = androidx.compose.ui.focus.FocusRequester()
    var ready = false          // présent à l'écran
}
val LocalMainTarget = staticCompositionLocalOf { MainTarget() }
/** TV : onglet actif de la barre du haut (Retour y remonte depuis le bas de la page). */
val LocalBarFocus = staticCompositionLocalOf<androidx.compose.ui.focus.FocusRequester?> { null }
