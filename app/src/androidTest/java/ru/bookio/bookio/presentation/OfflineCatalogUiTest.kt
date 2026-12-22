package ru.bookio.bookio.presentation

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.ReadCatalogBook
import ru.bookio.bookio.domain.usecase.ReadCatalogBooks
import ru.bookio.bookio.domain.usecase.ReadCatalogGenres
import ru.bookio.bookio.presentation.catalog.*
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

@RunWith(AndroidJUnit4::class)
class OfflineCatalogUiTest : ScreenTestCase() {
    private val reader = Reader()
    private val vm = OfflineCatalogViewModel(ReadCatalogBooks(reader), ReadCatalogGenres(reader), ReadCatalogBook(reader))

    @Test fun cachedPagesAndBookRemainReadOnly() = run {
        var retries = 0
        step("Открываем сохранённый каталог") {
            compose.setContent { BookioTheme { OfflineCatalogRoute(vm, reader.first, null, false, { retries++ }, {}, {}) } }
            text("Без сети").assertIsDisplayed()
            text("Первая книга").assertIsDisplayed()
            text("Остатки и рейтинг указаны на момент загрузки.").assertIsDisplayed()
        }
        step("Подгрузка останавливается после последней сохранённой страницы") {
            tap("Показать ещё")
            compose.waitUntil(5_000) { vm.state.value.books.size == 2 }
            text("Вторая книга").assertIsDisplayed()
            text("Показать ещё").assertDoesNotExist()
            compose.runOnIdle { assertEquals(listOf(20), reader.offsets.toList()) }
        }
        step("Сохранённая карточка открывается без сетевых действий") {
            tap("Первая книга")
            compose.waitUntil(5_000) { vm.state.value.detail != null }
            text("Рейтинг: 4.5").assertIsDisplayed()
            text("Забронировать").assertDoesNotExist()
            text("В архив").assertDoesNotExist()
            tap("Повторить")
            compose.runOnIdle { assertEquals(1, retries) }
        }
    }

    @Test fun emptySnapshotDiffersFromMissingSnapshot() = run {
        step("Открываем каталог с сохранённой страницей") {
            compose.setContent { BookioTheme { OfflineCatalogRoute(vm, reader.first, null, false, {}, {}, {}) } }
            text("Без сети").assertIsDisplayed()
        }
        val search = compose.onNode(hasText("Название или автор") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
        step("Сохранённый пустой результат остаётся обычным пустым состоянием") {
            search.performTextReplacement("пусто")
            compose.waitUntil(5_000) { vm.state.value.search == "пусто" && !vm.state.value.loading && vm.state.value.books.isEmpty() }
            text("Книги не найдены").assertIsDisplayed()
        }
        step("Для отсутствующего снимка нужна сеть") {
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)).performTextReplacement("нет снимка")
            compose.waitUntil(5_000) { vm.state.value.error != null }
            text("Для загрузки нужно подключение к интернету.").assertIsDisplayed()
        }
    }

    private class Reader : CatalogReader {
        private val now = Instant.parse("2026-01-01T10:00:00Z")
        private val one = BookSummary(UUID(0, 1), "Первая книга", listOf("Автор"), emptyList(), null, BookStock(2), true, 4.5)
        private val two = one.copy(id = UUID(0, 2), title = "Вторая книга")
        val offsets = mutableListOf<Int>()
        val first = CatalogReadResult.Snapshot(CachedCatalogPage(CatalogPage(listOf(one), 30, 20, 0), 20), now)

        override suspend fun books(query: BookListQuery, source: CatalogSource): CatalogReadResult<CatalogPage<BookSummary>, CachedCatalogPage<BookSummary>> {
            check(source == CatalogSource.LOCAL_ONLY)
            offsets.add(query.offset)
            return when {
                query.search == "нет снимка" -> CatalogReadResult.NoSnapshot
                query.search == "пусто" -> CatalogReadResult.Snapshot(CachedCatalogPage(CatalogPage(emptyList(), 0, 20, 0), null), now)
                query.offset == 20 -> CatalogReadResult.Snapshot(CachedCatalogPage(CatalogPage(listOf(two), 30, 20, 20), null), now)
                else -> first
            }
        }
        override suspend fun genres(limit: Int, offset: Int, source: CatalogSource): CatalogReadResult<CatalogPage<Genre>, CachedCatalogPage<Genre>> =
            CatalogReadResult.Snapshot(CachedCatalogPage(CatalogPage(emptyList(), 0, limit, offset), null), now)
        override suspend fun book(bookId: UUID, source: CatalogSource): CatalogReadResult<BookDetail, CachedBookDetail> =
            CatalogReadResult.Snapshot(CachedBookDetail(one, "Издательство", 2024, null, "Описание", null, now, now), now)
    }
}
