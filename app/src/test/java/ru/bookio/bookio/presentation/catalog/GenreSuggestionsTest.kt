package ru.bookio.bookio.presentation.catalog

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.bookio.bookio.domain.model.Genre

class GenreSuggestionsTest {
    private val genres = listOf("Мемуары", "Детектив", "Фэнтези", "Фантастика", "Сказка")
        .mapIndexed { index, name -> Genre(UUID(0, index.toLong()), name) }

    @Test fun popularAvailableGenresComeFirstWithoutInventingGenres() {
        assertEquals(listOf("Фантастика", "Фэнтези", "Детектив", "Сказка", "Мемуары"), genreSuggestions(genres, "").map(Genre::name))
    }

    @Test fun searchesIgnoringCaseWhitespaceAndYo() {
        assertEquals(listOf("Фэнтези"), genreSuggestions(genres, "  фЭНТЕЗИ ").map(Genre::name))
        assertEquals(listOf("Детектив"), genreSuggestions(genres, "тЕк").map(Genre::name))
        assertEquals(emptyList<Genre>(), genreSuggestions(genres, "отсутствует"))
    }
}
