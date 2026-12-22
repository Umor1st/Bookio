package ru.bookio.bookio.presentation

import androidx.compose.ui.test.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import ru.bookio.bookio.R
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.presentation.bookcovers.BookCoverIntent
import ru.bookio.bookio.presentation.bookcovers.BookCoverRoute
import ru.bookio.bookio.presentation.bookcovers.BookCoverViewModel
import ru.bookio.bookio.presentation.catalog.*
import ru.bookio.bookio.presentation.favorites.*
import ru.bookio.bookio.presentation.reservations.IssuedBooksStatus
import ru.bookio.bookio.presentation.reviews.*
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

@RunWith(AndroidJUnit4::class)
class CatalogAndReviewsUiTest : ScreenTestCase() {
    @Test fun standaloneCoverScreenRetriesFailedUpload() = run {
        val auth = FakeAuthRepository()
        val fake = FakeCatalogFixture(auth)
        val book = runBlocking {
            Login(auth)(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD))
            (ListBooks(fake.bookRepository)() as BookResult.Success).value.items.first()
        }
        val model = BookCoverViewModel(UploadBookCover(fake.bookRepository), GetBook(fake.bookRepository))
        val image = SelectedBookCover { error("Тестовый репозиторий не читает файл") }
        val actions = mutableStateListOf<String>()
        step("До выбора изображения доступно открытие системного выбора файла") {
            compose.setContent {
                BookioTheme {
                    BookCoverRoute(book.id, model, { image }, { actions.add("back") },
                        { detail -> if (detail.summary.coverUrl != null) actions.add("saved") }, {})
                }
            }
            button("Выбрать на устройстве").assertIsEnabled()
            text("Сохранить обложку").assertDoesNotExist()
        }
        step("После ошибки выбранная обложка сохраняется, а повтор завершает загрузку") {
            runBlocking { fake.bookRepository.failNextCoverUpload(BookCoverUploadResult.NetworkFailure) }
            compose.runOnIdle { model.accept(BookCoverIntent.Select(image)) }
            button("Выбрать другую").assertIsEnabled()
            tap("Сохранить обложку")
            text("Не удалось загрузить обложку").assertIsDisplayed()
            tap("Повторить загрузку")
            compose.waitUntil(5_000) { actions.contains("saved") }
            tap("‹   Обложка книги")
            compose.runOnIdle { assertEquals(listOf("saved", "back"), actions) }
        }
    }

    @Test fun reservationAvailabilityLoadingErrorAndUnavailableStock() = run {
        val actions = mutableListOf<Any>()
        val book = UiFixture.book
        val show = screen(book to IssuedBooksStatus.Loading) { (detail, status) ->
            CatalogScreen(CatalogState(detailOpen = true, detail = detail).studentState(), {}, {},
                onReserve = {}, issuedBooksStatus = status, onRetryIssuedBooks = { actions.add("retry") })
        }
        step("Пока выдачи проверяются, бронирование заблокировано") {
            button("Проверяем выдачи…").performScrollTo().assertIsNotEnabled()
            show(book to IssuedBooksStatus.Error)
            button("Не удалось проверить выдачи").performScrollTo().assertIsNotEnabled()
            expect(actions, "Повторить проверку", "retry", scroll = true)
        }
        step("Нет экземпляров или выдача приостановлена") {
            val noStock = book.copy(summary = book.summary.copy(stock = ru.bookio.bookio.domain.model.BookStock(0)))
            show(noStock to IssuedBooksStatus.Ready)
            button("Недоступно").performScrollTo().assertIsNotEnabled()
            val suspended = book.copy(summary = book.summary.copy(acceptingReservations = false))
            show(suspended to IssuedBooksStatus.Ready)
            button("Недоступно").performScrollTo().assertIsNotEnabled()
            text("Бронирование приостановлено библиотекарем").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun studentCatalogSearchFiltersAndDetails() = run {
        val actions = mutableListOf<Any>()
        val initial = CatalogState()
        val book = UiFixture.book
        val search = mutableStateOf("")
        val show = screen(initial) {
            CatalogScreen(it.copy(search = search.value).studentState(), { intent ->
                actions.add(intent)
                if (intent is CatalogIntent.Search) search.value = intent.value
            }, {}, onReserve = { selected -> actions.add(selected) })
        }
        step("Каталог показывает пустое состояние, загрузку, ошибку и книгу") {
            text("Книги не найдены").assertIsDisplayed()
            expect(actions, "Сбросить фильтры", CatalogIntent.Reset)
            show(initial.copy(loading = true))
            progress()
            show(initial.copy(error = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Повторить", CatalogIntent.Retry)
            show(initial.copy(books = listOf(book.summary), hasMore = true))
            expect(actions, book.summary.title, CatalogIntent.OpenBook(book.summary.id))
            expect(actions, "Показать ещё", CatalogIntent.LoadMore)
        }
        step("Поиск, сортировка и фильтры отправляют действия") {
            compose.onNodeWithContentDescription("Фильтры каталога").performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.OpenFilters, actions.last()) }
            compose.onNodeWithContentDescription("Сортировка", substring = true).performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.CycleSort, actions.last()) }
            compose.onNode(hasText("Название или автор") and SemanticsMatcher.keyIsDefined(
                androidx.compose.ui.semantics.SemanticsActions.SetText,
            )).performTextInput("Роман")
            compose.runOnIdle { assertEquals(CatalogIntent.Search("Роман"), actions.last()) }
            show(initial.copy(filtersOpen = true))
            expect(actions, "Сбросить", CatalogIntent.Reset, scroll = true)
            tap("Применить", scroll = true)
            compose.runOnIdle { assertEquals(CatalogIntent.ApplyFilters, actions.last()) }
            expect(actions, "×", CatalogIntent.CloseFilters)
        }
        step("Карточка книги открывает бронирование и позволяет добавить книгу в избранное") {
            show(initial.copy(detailOpen = true, detailLoading = true))
            progress()
            show(initial.copy(detailOpen = true, detailError = R.string.ui_kniga_nedostupna_obnovite_kartochku))
            expect(actions, "Повторить", CatalogIntent.RetryBook)
            show(initial.copy(detailOpen = true, detail = book))
            compose.onNodeWithContentDescription("Добавить в избранное").performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.ToggleFavorite, actions.last()) }
            expect(actions, "Забронировать", book.summary, scroll = true)
            show(initial.copy(detailOpen = true, detail = book.copy(isFavorite = true)))
            compose.onNodeWithContentDescription("Удалить из избранного").assertIsEnabled().performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.ToggleFavorite, actions.last()) }
            expect(actions, "←", CatalogIntent.CloseBook)
        }
    }

    @Test fun librarianCatalogArchiveAndCoverRecovery() = run {
        val actions = mutableListOf<Any>()
        val initial = CatalogState()
        val book = UiFixture.book
        val show = screen(initial) { LibrarianCatalogScreen(it.librarianState(), actions::add, {}) }
        step("Каталог открывает архив и добавление") {
            expect(actions, "Архив", CatalogIntent.SetArchived(true))
            expect(actions, "+ Добавить", CatalogIntent.Create)
            show(initial.copy(archived = true))
            compose.onNode(hasText("Каталог") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.SetArchived(false), actions.last()) }
        }
        step("Из карточки можно открыть редактирование, архивировать и восстановить") {
            val detail = initial.copy(detailOpen = true, detail = book)
            show(detail)
            compose.onNodeWithContentDescription("Редактировать книгу").performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.Edit, actions.last()) }
            expect(actions, "В архив", CatalogIntent.ConfirmArchive, scroll = true)
            show(detail.copy(archiveConfirmation = true))
            expect(actions, "Отмена", CatalogIntent.DismissArchive)
            val confirm = compose.onNode(hasText("В архив") and hasAnyAncestor(isDialog()))
            confirm.performClick()
            compose.runOnIdle { assertEquals(CatalogIntent.Archive, actions.last()) }
            show(detail.copy(archived = true))
            expect(actions, "Восстановить", CatalogIntent.RestoreBook, scroll = true)
        }
        step("При сбое загрузки обложки доступны повтор и продолжение") {
            val saved = initial.copy(savedBookPendingCover = book, form = BookForm())
            show(saved.copy(actionBusy = true))
            progress()
            text("Книга сохранена").assertIsDisplayed()
            show(saved.copy(coverFailure = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Повторить загрузку", CatalogIntent.RetryCover)
            expect(actions, "Продолжить без обложки", CatalogIntent.ContinueWithoutCover)
            show(saved.copy(coverRefreshRequired = true))
            expect(actions, "Обновить карточку", CatalogIntent.RetryCover)
            expect(actions, "Продолжить", CatalogIntent.ContinueWithoutCover)
        }
    }

    @Test fun bookFormValidationAndCoverControls() = run {
        val actions = mutableListOf<Any>()
        val initial = CatalogState(form = BookForm())
        val show = screen(initial) {
            LibrarianBookForm(it.librarianState(), bookioCatalogColors(), actions::add, { actions.add("picker") })
        }
        step("Пустую форму сохранить нельзя") {
            text("Добавление книги").assertIsDisplayed()
            expect(actions, "Добавить обложку", "picker")
            button("Сохранить книгу").performScrollTo().assertIsNotEnabled()
        }
        step("Заполненная форма доступна для сохранения, при загрузке кнопка заблокирована") {
            val valid = initial.copy(form = BookForm("Книга", "Автор", "Роман", "АСТ", "2024"))
            show(valid)
            expect(actions, "Сохранить книгу", CatalogIntent.SaveBook, scroll = true)
            show(valid.copy(actionBusy = true))
            button("Сохраняем…").performScrollTo().assertIsNotEnabled()
            show(valid.copy(editingId = UiFixture.summary.id, coverUri = "content://test/cover"))
            text("Редактирование книги").performScrollTo().assertIsDisplayed()
            expect(actions, "Изменить обложку", "picker", scroll = true)
            expect(actions, "Удалить", CatalogIntent.RemoveCover, scroll = true)
            expect(actions, "←", CatalogIntent.CloseForm, scroll = true)
        }
    }

    @Test fun favoritesLoadingRetryAndBookSelection() = run {
        val actions = mutableListOf<Any>()
        val book = UiFixture.summary
        val show = screen(FavoritesState()) {
            FavoritesScreen(it, actions::add, { actions.add("catalog") }, { actions.add("profile") },
                { actions.add("reservations") }, { id -> actions.add(id) })
        }
        step("Избранное показывает пустой список, загрузку и ошибку") {
            text("В избранном пока пусто").assertIsDisplayed()
            expect(actions, "В каталог", "catalog")
            show(FavoritesState(loading = true))
            progress()
            show(FavoritesState(error = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Повторить", FavoritesIntent.Load)
        }
        step("Из списка открываются книга и соседние разделы") {
            show(FavoritesState(books = listOf(book), hasMore = true))
            expect(actions, book.title, book.id)
            expect(actions, "Показать ещё", FavoritesIntent.LoadMore)
            show(FavoritesState(books = listOf(book), error = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Обновить список", FavoritesIntent.Load)
            expect(actions, "Каталог", "catalog")
            expect(actions, "Профиль", "profile")
            expect(actions, "Брони", "reservations")
        }
    }

    @Test fun reviewEditorAndDeletionStates() = run {
        val actions = mutableListOf<Any>()
        val initial = ReviewsState()
        val review = UiFixture.review
        val show = screen(initial to UiFixture.book) { (state, book) ->
            ReviewsSection(book, state, actions::add, student = true)
        }
        step("Отзывы загружаются, а при ошибке доступны повтор и новая рецензия") {
            text("Рецензий пока нет.").assertIsDisplayed()
            expect(actions, "Написать рецензию", ReviewsIntent.Edit(null))
            show(initial.copy(loading = true) to UiFixture.book)
            progress()
            show(initial.copy(listError = ReviewError.TEMPORARY_FAILURE) to UiFixture.book)
            expect(actions, "Повторить", ReviewsIntent.Reload)
            show(initial.copy(reviews = listOf(review), hasMore = true) to UiFixture.book)
            expect(actions, "Показать ещё", ReviewsIntent.LoadMore)
        }
        step("Редактор блокирует сохранение пустой рецензии") {
            show(initial.copy(editing = true) to UiFixture.book)
            text("Новая рецензия").assertIsDisplayed()
            button("Сохранить").assertIsNotEnabled()
            compose.onAllNodes(hasText("☆") and hasClickAction())[3].performClick()
            compose.runOnIdle { assertEquals(ReviewsIntent.Rating(4), actions.last()) }
            show(initial.copy(editing = true, rating = 4, text = review.text) to UiFixture.book)
            expect(actions, "Сохранить", ReviewsIntent.Save)
            expect(actions, "Отмена", ReviewsIntent.CloseEditor)
        }
        step("Свою рецензию можно изменить и удалить после подтверждения") {
            val own = UiFixture.book.copy(myReview = review)
            show(initial to own)
            expect(actions, "Изменить", ReviewsIntent.Edit(review))
            expect(actions, "Удалить", ReviewsIntent.AskDelete)
            show(initial.copy(confirmingDelete = true) to own)
            expect(actions, "Отмена", ReviewsIntent.CancelDelete)
            compose.onNode(hasText("Удалить") and hasAnyAncestor(isDialog())).performClick()
            compose.runOnIdle { assertEquals(ReviewsIntent.Delete, actions.last()) }
            show(initial.copy(confirmingDelete = true, busy = true) to own)
            button("Удаляем…").assertIsNotEnabled()
        }
    }
}
