package ru.bookio.bookio.data.local

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import ru.bookio.bookio.domain.repository.SelectedBookCover

fun ContentResolver.selectedBookCover(uri: Uri): SelectedBookCover = SelectedBookCover {
    openInputStream(uri) ?: throw IOException("Cannot open selected cover")
}
