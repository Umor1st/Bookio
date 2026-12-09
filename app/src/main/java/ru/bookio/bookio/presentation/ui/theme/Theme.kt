package ru.bookio.bookio.presentation.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Палитры экранов следуют системной светлой или тёмной теме, в том числе в Preview. */
@Composable
fun bookioAuthColors(): AuthColors = if (isSystemInDarkTheme()) BookioColors.darkAuth else BookioColors.lightAuth

@Composable
fun bookioCatalogColors(): CatalogColors = if (isSystemInDarkTheme()) BookioColors.darkCatalog else BookioColors.lightCatalog

private val DarkColorScheme = darkColorScheme(
    primary = BookioColors.darkCatalog.primary,
    onPrimary = BookioColors.onArtwork,
    secondary = MaterialDarkSecondary,
    tertiary = MaterialDarkTertiary
)

private val LightColorScheme = lightColorScheme(
    primary = BookioColors.lightCatalog.primary,
    onPrimary = BookioColors.onArtwork,
    secondary = MaterialLightSecondary,
    tertiary = MaterialLightTertiary
)

@Composable
fun BookioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
