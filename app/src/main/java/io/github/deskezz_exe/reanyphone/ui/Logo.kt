package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import io.github.deskezz_exe.reanyphone.R

/** The logo on a light tile, like the launcher icon: the dark phone would vanish on the dark screen. */
@Composable
fun LogoTile(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(Color(0xFFF5F1EC)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.logo_full), contentDescription = null, Modifier.padding(size * 0.12f))
    }
}
