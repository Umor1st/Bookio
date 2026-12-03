package ru.bookio.bookio.presentation.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Размеры и насыщенность текста экранов Bookio; единое место для правок типографики. */
object BookioTextSize {
    val navigationLabel = 11.sp
    val caption = 12.sp
    val helper = 13.sp
    val bodySmall = 14.sp
    val body = 16.sp
    val helperLineHeight = 17.sp
    val sectionTitle = 20.sp
    val profileName = 21.sp
    val sheetTitle = 22.sp
    val cardTitle = 23.sp
    val title = 24.sp
    val toolbarTitle = 26.sp
    val screenTitle = 28.sp
    val brand = 30.sp
    val headingLineHeight = 34.sp
    val emptyStateIcon = 36.sp
    val statusIcon = 40.sp
}

object BookioFontWeight {
    val regular = FontWeight.Normal
    val medium = FontWeight.Medium
    val semibold = FontWeight.SemiBold
    val bold = FontWeight.Bold
}

// Set of Material typography styles to start with
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
    /* Other default text styles to override
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
    */
)
