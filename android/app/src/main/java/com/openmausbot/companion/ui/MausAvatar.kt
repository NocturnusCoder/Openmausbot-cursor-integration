package com.openmausbot.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openmausbot.companion.ui.theme.MausPalette

@Composable
fun MausAvatar(colorName: String, size: Dp, modifier: Modifier = Modifier) {
    val fill = MausPalette.color(colorName)
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.72f)) {
            val w = this.size.width
            val h = this.size.height
            drawCircle(Color.White.copy(alpha = 0.92f), radius = w * 0.13f, center = Offset(w * 0.35f, h * 0.42f))
            drawCircle(Color.White.copy(alpha = 0.92f), radius = w * 0.13f, center = Offset(w * 0.62f, h * 0.42f))
            drawCircle(Color(0xFF1A1A1A), radius = w * 0.055f, center = Offset(w * 0.37f, h * 0.44f))
            drawCircle(Color(0xFF1A1A1A), radius = w * 0.055f, center = Offset(w * 0.64f, h * 0.44f))
        }
    }
}
