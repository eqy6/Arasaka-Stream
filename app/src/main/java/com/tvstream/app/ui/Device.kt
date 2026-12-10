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

val LocalIsTv = staticCompositionLocalOf { true }
val LocalDims = staticCompositionLocalOf { TvDims }
/** TV : place à laisser en haut pour la barre d'onglets (0 si elle n'est pas affichée). */
val LocalTopInset = androidx.compose.runtime.compositionLocalOf { 0.dp }
