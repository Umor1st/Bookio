package ru.bookio.bookio.presentation.ui.theme

import androidx.compose.ui.graphics.Color

val MaterialDarkPrimary = Color(0xFFD0BCFF)
val MaterialDarkSecondary = Color(0xFFCCC2DC)
val MaterialDarkTertiary = Color(0xFFEFB8C8)

val MaterialLightPrimary = Color(0xFF6650A4)
val MaterialLightSecondary = Color(0xFF625B71)
val MaterialLightTertiary = Color(0xFF7D5260)

/** Цвета фона, поверхностей и текста экранов авторизации и профиля. */
data class AuthColors(
    val background: Color, val surface: Color, val text: Color, val muted: Color,
    val primary: Color, val link: Color, val fieldSurface: Color, val focusedLabel: Color,
)

/** Цвета каталога и формы управления фондом. */
data class CatalogColors(
    val background: Color, val surface: Color, val text: Color, val muted: Color,
    val primary: Color, val accent: Color, val insetSurface: Color,
    val reviewSurface: Color, val reviewStar: Color,
)

object BookioColors {
    val lightAuth = AuthColors(
        background = Color(0xFFD0BAA3), surface = Color(0xFFFFFDF8), text = Color(0xFF39223C),
        muted = Color(0xFF665A59), primary = Color(0xFF324F4A), link = Color(0xFF324F4A),
        fieldSurface = Color(0xFFFFFDF8), focusedLabel = Color(0xFF6750A4),
    )
    val darkAuth = AuthColors(
        background = Color(0xFF19131E), surface = Color(0xFF2C2432), text = Color(0xFFF4EDEB),
        muted = Color(0xFFCCC2C5), primary = Color(0xFF286D5C), link = Color(0xFFABD9CB),
        fieldSurface = Color(0xFF302735), focusedLabel = Color(0xFFD0BCFF),
    )
    val lightCatalog = CatalogColors(
        background = Color(0xFFD0BAA3), surface = Color(0xFFFFFDF8), text = Color(0xFF39223C),
        muted = Color(0xFF665A59), primary = Color(0xFF324F4A), accent = Color(0xFF324F4A), insetSurface = Color(0xFFE9DCCC),
        reviewSurface = Color(0xFFF7E9DC), reviewStar = Color(0xFFAB7B3E),
    )
    val darkCatalog = CatalogColors(
        background = Color(0xFF1B1520), surface = Color(0xFF302735), text = Color(0xFFF4EDEB),
        muted = Color(0xFFCCC2C5), primary = Color(0xFF286B58), accent = Color(0xFFABD9CB), insetSurface = Color(0xFF1B1520),
        reviewSurface = Color(0xFF49394A), reviewStar = Color(0xFFD8B889),
    )

    val error = Color(0xFFB3261E) // Ошибки ввода и опасные действия.
    val fieldFocus = Color(0xFF6750A4) // Рамка и курсор активного поля.
    val fieldOutline = Color(0xFF79747E) // Рамка неактивного поля.
    val onArtwork = Color.White // Текст и линии на тёмных обложках.
    val transparent = Color.Transparent
    val placeholderCovers = listOf(Color(0xFF324F4A), Color(0xFF39223C), Color(0xFF592B41), Color(0xFF424E34))
    val darkPlaceholderCovers = listOf(Color(0xFF286D5C), Color(0xFF503B55), Color(0xFF704B5D), Color(0xFF4E6047))
}
