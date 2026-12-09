package ru.bookio.bookio.presentation.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ru.bookio.bookio.presentation.bookcovers.RemoteCoverImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.ui.theme.BookioFontWeight
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.CatalogColors

@Composable internal fun BookCard(book: BookSummary, colors: CatalogColors, librarian: Boolean = false, onClick: () -> Unit) {
    Surface(color = colors.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column {
            Box {
                BookCover(book, Modifier.fillMaxWidth().height(220.dp))
                if (!librarian) Text("★ ${book.averageRating?.let { String.format(java.util.Locale.getDefault(), "%.1f", it) } ?: "—"}", Modifier.align(Alignment.BottomStart).padding(7.dp).background(colors.surface, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp), color = colors.accent, fontSize = BookioTextSize.navigationLabel)
            }
            Column(Modifier.padding(8.dp)) {
                Text(book.title, color = colors.text, fontWeight = BookioFontWeight.medium, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = BookioTextSize.bodySmall)
                Text(book.authors.joinToString(", "), color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = BookioTextSize.caption)
            }
        }
    }
}

@Composable internal fun BookCover(book: BookSummary, modifier: Modifier, framed: Boolean = true) {
    val covers = if (isSystemInDarkTheme()) BookioColors.darkPlaceholderCovers else BookioColors.placeholderCovers
    val index = (book.id.hashCode().toLong().let { if (it < 0) -it else it } % covers.size).toInt()
    val frame = if (framed) Modifier.padding(8.dp).border(1.dp, BookioColors.onArtwork.copy(alpha = 0.6f), RoundedCornerShape(2.dp)) else Modifier
    RemoteCoverImage(book.coverUrl, book.title, modifier.clip(RoundedCornerShape(8.dp)).background(covers[index])) {
        Box(Modifier.fillMaxSize().then(frame).padding(12.dp)) {
            Text(book.title.uppercase(), color = BookioColors.onArtwork, fontWeight = BookioFontWeight.medium, maxLines = 5, overflow = TextOverflow.Ellipsis, fontSize = BookioTextSize.bodySmall)
        }
    }
}
