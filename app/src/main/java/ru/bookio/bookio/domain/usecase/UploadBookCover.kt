package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.BookCoverRepository
import ru.bookio.bookio.domain.repository.SelectedBookCover

class UploadBookCover(private val repository: BookCoverRepository) {
    suspend operator fun invoke(bookId: UUID, image: SelectedBookCover) =
        repository.uploadBookCover(bookId, image)
}
