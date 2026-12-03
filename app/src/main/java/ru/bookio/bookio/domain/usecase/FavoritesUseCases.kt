package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.FavoritesRepository

class ListFavorites(private val repository: FavoritesRepository) {
    suspend operator fun invoke(limit: Int = 20, offset: Int = 0) = repository.listFavorites(limit, offset)
}

class AddFavorite(private val repository: FavoritesRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.addFavorite(bookId)
}

class RemoveFavorite(private val repository: FavoritesRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.removeFavorite(bookId)
}
