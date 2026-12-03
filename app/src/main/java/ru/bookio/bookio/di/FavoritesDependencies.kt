package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ListFavorites
import ru.bookio.bookio.domain.usecase.RemoveFavorite

class FavoritesDependencies(repository: FavoritesRepository) {
    val listFavorites = ListFavorites(repository)
    val addFavorite = AddFavorite(repository)
    val removeFavorite = RemoveFavorite(repository)
}
