package ru.bookio.bookio.presentation.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

@Composable
fun BookioFloatingLabel(text: String, floating: Boolean, surface: Color) {
    val modifier = if (floating) Modifier.drawBehind {
        val gap = 4.dp.toPx()
        val left = -gap
        val right = size.width + gap
        val radius = size.height / 2
        val shape = Path().apply {
            moveTo(left, size.height)
            lineTo(left, radius)
            quadraticTo(left, 0f, left + radius, 0f)
            lineTo(right - radius, 0f)
            quadraticTo(right, 0f, right, radius)
            lineTo(right, size.height)
            close()
        }
        drawPath(shape, surface)
    }.padding(horizontal = 4.dp) else Modifier
    Text(text, modifier = modifier)
}
