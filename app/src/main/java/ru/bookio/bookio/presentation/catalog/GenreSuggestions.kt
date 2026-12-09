package ru.bookio.bookio.presentation.catalog

import java.util.Locale
import ru.bookio.bookio.domain.model.Genre

private val popularGenres = listOf(
    "классика", "классическая литература", "фантастика", "фэнтези", "приключения",
    "детектив", "роман", "сказка", "поэзия", "историческая литература",
    "научная литература", "биография", "драма", "ужасы",
)

private fun normalizedGenre(text: String): String = text.trim().lowercase(Locale.ROOT).replace('ё', 'е')

internal fun genreSuggestions(genres: List<Genre>, query: String): List<Genre> {
    val search = normalizedGenre(query)
    return genres.filter { normalizedGenre(it.name).contains(search) }
        .sortedWith(compareBy<Genre> { genre -> popularGenres.indexOf(normalizedGenre(genre.name)).let { if (it < 0) Int.MAX_VALUE else it } }
            .thenBy { normalizedGenre(it.name) })
}
