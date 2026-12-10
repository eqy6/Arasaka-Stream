package com.tvstream.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tvstream.app.R

/** Images de profil choisies par l'utilisateur (res/drawable-nodpi/avatar_XX). */
val AVATARS = listOf(
    R.drawable.avatar_01, R.drawable.avatar_02, R.drawable.avatar_03, R.drawable.avatar_04,
    R.drawable.avatar_05, R.drawable.avatar_06, R.drawable.avatar_07, R.drawable.avatar_08,
    R.drawable.avatar_09, R.drawable.avatar_10, R.drawable.avatar_11, R.drawable.avatar_12,
    R.drawable.avatar_13,
)

@Composable
fun Avatar(index: Int, size: Dp = 96.dp, modifier: Modifier = Modifier) {
    val i = ((index % AVATARS.size) + AVATARS.size) % AVATARS.size
    Image(
        painter = painterResource(AVATARS[i]),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size),
    )
}
