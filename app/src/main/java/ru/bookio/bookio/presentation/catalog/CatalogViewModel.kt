package ru.bookio.bookio.presentation.catalog

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.bookio.bookio.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.UpdateBookParams
import ru.bookio.bookio.domain.repository.BookChange
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.RemoveFavorite
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.CatalogReadResult
import ru.bookio.bookio.domain.repository.CatalogSource
import ru.bookio.bookio.domain.usecase.ReadCatalogBooks
import ru.bookio.bookio.domain.usecase.ReadCatalogBook
import ru.bookio.bookio.domain.usecase.ReadCatalogGenres
import kotlin.time.Duration.Companion.milliseconds

data class BookForm(val title: String = "", val authors: String = "", val genres: String = "", val publisher: String = "", val year: String = "", val copies: String = "1", val isbn: String = "", val series: String = "", val description: String = "", val accepting: Boolean = true)
enum class BookFormField { TITLE, AUTHORS, GENRES, PUBLISHER, YEAR, COPIES, ISBN, SERIES, DESCRIPTION }

fun BookForm.fieldError(field: BookFormField): Int? {
    fun names(value: String, max: Int, limit: Int? = null): Boolean {
        val entries = value.split(',').map(String::trim)
        return entries.isNotEmpty() && entries.all { it.isNotEmpty() && it.length <= max } && (limit == null || entries.size <= limit)
    }
    return when (field) {
        BookFormField.TITLE -> if (title.trim().length !in 1..255) R.string.book_error_title else null
        BookFormField.AUTHORS -> if (!names(authors, 200)) R.string.book_error_authors else null
        BookFormField.GENRES -> if (!names(genres, 80, 10)) R.string.book_error_genres else null
        BookFormField.PUBLISHER -> if (publisher.trim().length !in 1..200) R.string.book_error_publisher else null
        BookFormField.YEAR -> if (year.toIntOrNull() !in 1..2100) R.string.book_error_year else null
        BookFormField.COPIES -> if (copies.toIntOrNull() == null || copies.toIntOrNull()!! < 0) R.string.book_error_copies else null
        BookFormField.ISBN -> if (isbn.isNotBlank() && !Regex("(?:[0-9Xx -]{10,32})").matches(isbn)) R.string.book_error_isbn else null
        BookFormField.SERIES -> if (series.trim().length > 200) R.string.book_error_series else null
        BookFormField.DESCRIPTION -> if (description.trim().length > 5000) R.string.book_error_description else null
    }
}
fun BookForm.isValid(): Boolean = BookFormField.entries.all { fieldError(it) == null }

data class CatalogState(
    val books: List<BookSummary> = emptyList(), val genres: List<Genre> = emptyList(), val genresLoading: Boolean = false, val genresError: Boolean = false,
    val search: String = "", val author: String = "", val publisher: String = "", val year: String = "",
    val selectedGenres: Set<UUID> = emptySet(), val filtersOpen: Boolean = false,
    val sort: BookSort = BookSort.DEFAULT,
    val loading: Boolean = false, val loadingMore: Boolean = false, val hasMore: Boolean = false,
    val error: Int? = null, val detail: BookDetail? = null, val detailOpen: Boolean = false,
    val detailLoading: Boolean = false, val detailError: Int? = null, val favoriteBusy: Boolean = false, val favoriteError: Int? = null,
    val archived: Boolean = false, val form: BookForm? = null, val editingId: UUID? = null,
    val actionBusy: Boolean = false, val actionError: Int? = null, val archiveConfirmation: Boolean = false,
    val touchedFormFields: Set<BookFormField> = emptySet(),
    val coverUri: String? = null, val coverFailure: Int? = null,
    val coverRefreshRequired: Boolean = false, val savedBookPendingCover: BookDetail? = null,
)
sealed interface CatalogIntent {
    data class Search(val value: String) : CatalogIntent
    data class Author(val value: String) : CatalogIntent
    data class Publisher(val value: String) : CatalogIntent
    data class Year(val value: String) : CatalogIntent
    data class Genres(val value: Set<UUID>) : CatalogIntent
    data object OpenFilters : CatalogIntent
    data object RetryGenres : CatalogIntent
    data object CloseFilters : CatalogIntent
    data object ApplyFilters : CatalogIntent
    data object CycleSort : CatalogIntent
    data object Reset : CatalogIntent
    data object Retry : CatalogIntent
    data class RestoreOfflineQuery(val seed: OfflineCatalogSeed) : CatalogIntent
    data object LoadMore : CatalogIntent
    data class OpenBook(val id: UUID) : CatalogIntent
    data object CloseBook : CatalogIntent
    data object RetryBook : CatalogIntent
    data object ToggleFavorite : CatalogIntent
    data class CoverBookUpdated(val book: BookDetail) : CatalogIntent
    data class ReviewUpdated(val bookId: UUID, val result: ru.bookio.bookio.domain.model.ReviewWriteResult) : CatalogIntent
    data class SetArchived(val archived: Boolean) : CatalogIntent
    data object Create : CatalogIntent
    data object Edit : CatalogIntent
    data class ChangeForm(val form: BookForm, val field: BookFormField? = null) : CatalogIntent
    data object CloseForm : CatalogIntent
    data object SaveBook : CatalogIntent
    data class SelectCover(val image: SelectedBookCover, val uri: String) : CatalogIntent
    data object RemoveCover : CatalogIntent
    data object RetryCover : CatalogIntent
    data object ContinueWithoutCover : CatalogIntent
    data object ConfirmArchive : CatalogIntent
    data object DismissArchive : CatalogIntent
    data object Archive : CatalogIntent
    data object RestoreBook : CatalogIntent
    data object DismissActionError : CatalogIntent
}
data class OfflineCatalogSeed(val state: CatalogState, val bookId: UUID?)
sealed interface CatalogEffect { data object SignInRequired : CatalogEffect; data class LocalRead(val seed: OfflineCatalogSeed) : CatalogEffect }

@HiltViewModel
class CatalogViewModel @Inject constructor(private val listBooks: ListBooks, private val getBook: GetBook, private val listGenres: ListGenres,
    private val createBook: CreateBook, private val updateBook: UpdateBook, private val archiveBook: ArchiveBook, private val restoreBook: RestoreBook,
    private val uploadBookCover: UploadBookCover? = null, private val addFavorite: AddFavorite? = null, private val removeFavorite: RemoveFavorite? = null,
    private val readCatalogBooks: ReadCatalogBooks? = null, private val readCatalogBook: ReadCatalogBook? = null, private val readCatalogGenres: ReadCatalogGenres? = null) : ViewModel() {
    private val mutableState = MutableStateFlow(CatalogState())
    val state = mutableState.asStateFlow()
    private val effectChannel = kotlinx.coroutines.channels.Channel<CatalogEffect>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()
    private var searchJob: Job? = null
    private var loadJob: Job? = null
    private var detailJob: Job? = null
    private var loadedQuery: BookListQuery? = null
    private var loadGeneration = 0
    private var detailGeneration = 0
    private var genresGeneration = 0
    private var selectedBook: UUID? = null
    private var selectedCover: SelectedBookCover? = null
    private var localTransition = false
    private suspend fun enterLocal() {
        if (localTransition) return
        localTransition = true
        loadGeneration++
        detailGeneration++
        genresGeneration++
        mutableState.update { it.copy(loading = false, loadingMore = false, detailLoading = false, genresLoading = false) }
        effectChannel.send(CatalogEffect.LocalRead(OfflineCatalogSeed(state.value, selectedBook)))
    }
    init { load(); loadGenres() }
    fun accept(intent: CatalogIntent) { when (intent) {
        is CatalogIntent.Search -> { loadGeneration++; loadJob?.cancel(); mutableState.update { it.copy(search = intent.value) }; searchJob?.cancel(); searchJob = viewModelScope.launch { delay(
            350.milliseconds
        ); load() } }
        is CatalogIntent.Author -> mutableState.update { it.copy(author = intent.value) }
        is CatalogIntent.Publisher -> mutableState.update { it.copy(publisher = intent.value) }
        is CatalogIntent.Year -> mutableState.update { it.copy(year = intent.value.filter(Char::isDigit).take(4)) }
        is CatalogIntent.Genres -> mutableState.update { it.copy(selectedGenres = intent.value) }
        CatalogIntent.OpenFilters -> mutableState.update { it.copy(filtersOpen = true) }
        CatalogIntent.RetryGenres -> loadGenres()
        CatalogIntent.CloseFilters -> mutableState.update { it.copy(filtersOpen = false) }
        CatalogIntent.ApplyFilters -> { mutableState.update { it.copy(filtersOpen = false) }; load() }
        CatalogIntent.CycleSort -> { mutableState.update { it.copy(sort = when (it.sort) { BookSort.DEFAULT -> BookSort.RATING_DESC; BookSort.RATING_DESC -> BookSort.RATING_ASC; BookSort.RATING_ASC -> BookSort.DEFAULT }) }; load() }
        CatalogIntent.Reset -> { mutableState.update { it.copy(search = "", author = "", publisher = "", year = "", selectedGenres = emptySet(), filtersOpen = false) }; load() }
        CatalogIntent.Retry -> { localTransition = false; load(); if (state.value.genres.isEmpty()) loadGenres() }
        is CatalogIntent.RestoreOfflineQuery -> {
            searchJob?.cancel()
            detailGeneration++
            detailJob?.cancel()
            selectedBook = null
            localTransition = false
            val previous = intent.seed.state
            mutableState.update { it.copy(search = previous.search, author = previous.author, publisher = previous.publisher,
                year = previous.year, selectedGenres = previous.selectedGenres, sort = previous.sort, archived = previous.archived,
                detailOpen = false, detail = null, detailError = null, filtersOpen = false) }
            load()
            if (state.value.genres.isEmpty()) loadGenres()
        }
        CatalogIntent.LoadMore -> if (!state.value.loading && !state.value.loadingMore && state.value.hasMore) load(true)
        is CatalogIntent.OpenBook -> { selectedBook = intent.id; loadDetail(intent.id) }
        CatalogIntent.CloseBook -> { val wasOpen = state.value.detailOpen; detailGeneration++; detailJob?.cancel(); selectedBook = null; mutableState.update { it.copy(detailOpen = false, detail = null, detailError = null) }; if (wasOpen) load() }
        CatalogIntent.RetryBook -> selectedBook?.let(::loadDetail)
        CatalogIntent.ToggleFavorite -> toggleFavorite()
        is CatalogIntent.ReviewUpdated -> mutableState.update { s ->
            fun update(book: BookSummary) = if (book.id == intent.bookId) book.copy(averageRating = intent.result.averageRating, reviewCount = intent.result.reviewCount) else book
            s.copy(books = s.books.map(::update), detail = s.detail?.let { book -> if (book.summary.id == intent.bookId) book.copy(summary = update(book.summary), myReview = intent.result.myReview) else book })
        }
        is CatalogIntent.CoverBookUpdated -> { selectedBook = intent.book.summary.id; mutableState.update { it.copy(detail = intent.book, detailOpen = true, detailLoading = false, detailError = null) }; load() }
        is CatalogIntent.SetArchived -> { mutableState.update { it.copy(archived = intent.archived, detailOpen = false, detail = null) }; load() }
        CatalogIntent.Create -> { selectedCover = null; mutableState.update { it.copy(form = BookForm(), editingId = null, actionError = null, touchedFormFields = emptySet(), coverUri = null, coverFailure = null, coverRefreshRequired = false, savedBookPendingCover = null) } }
        CatalogIntent.Edit -> state.value.detail?.let { book -> selectedCover = null; mutableState.update { it.copy(editingId = book.summary.id, actionError = null, coverUri = null, coverFailure = null, coverRefreshRequired = false, savedBookPendingCover = null, touchedFormFields = emptySet(), form = BookForm(book.summary.title, book.summary.authors.joinToString(", "), book.summary.genres.joinToString(", "), book.publisher, book.publicationYear.toString(), book.summary.stock.totalCopies.toString(), book.isbn.orEmpty(), book.series.orEmpty(), book.description.orEmpty(), book.summary.acceptingReservations)) } }
        is CatalogIntent.ChangeForm -> mutableState.update { it.copy(form = intent.form, touchedFormFields = intent.field?.let { field -> it.touchedFormFields + field } ?: it.touchedFormFields) }
        CatalogIntent.CloseForm -> if (!state.value.actionBusy) { val saved = state.value.savedBookPendingCover; if (saved != null) finishBook(saved) else { selectedCover = null; mutableState.update { it.copy(form = null, actionError = null, coverUri = null) } } }
        CatalogIntent.SaveBook -> saveBook()
        is CatalogIntent.SelectCover -> if (!state.value.actionBusy && !state.value.coverRefreshRequired) { selectedCover = intent.image; mutableState.update { it.copy(coverUri = intent.uri, coverFailure = if (it.savedBookPendingCover != null) R.string.ui_kniga_sohranena_zagruzite_vybrannuyu_oblozhku else null) } }
        CatalogIntent.RemoveCover -> if (!state.value.actionBusy && state.value.savedBookPendingCover == null) { selectedCover = null; mutableState.update { it.copy(coverUri = null) } }
        CatalogIntent.RetryCover -> if (!state.value.actionBusy) state.value.savedBookPendingCover?.let { book -> val refreshOnly = state.value.coverRefreshRequired; mutableState.update { it.copy(actionBusy = true) }; viewModelScope.launch { processCover(book, refreshOnly) } }
        CatalogIntent.ContinueWithoutCover -> if (!state.value.actionBusy) state.value.savedBookPendingCover?.let(::finishBook)
        CatalogIntent.ConfirmArchive -> mutableState.update { it.copy(archiveConfirmation = true) }
        CatalogIntent.DismissArchive -> mutableState.update { it.copy(archiveConfirmation = false) }
        CatalogIntent.Archive -> changeArchive(false)
        CatalogIntent.RestoreBook -> changeArchive(true)
        CatalogIntent.DismissActionError -> mutableState.update { it.copy(actionError = null) }
    } }
    private fun toggleFavorite() {
        val book = state.value.detail ?: return
        if (state.value.favoriteBusy) return
        val add = addFavorite ?: return
        val remove = removeFavorite ?: return
        mutableState.update { it.copy(favoriteBusy = true, favoriteError = null) }
        viewModelScope.launch {
            when (val result = if (book.isFavorite) remove(book.summary.id) else add(book.summary.id)) {
                is BookResult.Success -> mutableState.update { current -> current.copy(favoriteBusy = false, detail = if (current.detail?.summary?.id == book.summary.id) current.detail.copy(isFavorite = !book.isFavorite) else current.detail) }
                is BookResult.Failure -> { mutableState.update { it.copy(favoriteBusy = false, favoriteError = message(result.error)) }; if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired) }
            }
        }
    }
    private fun loadGenres() {
        if (state.value.genresLoading) return
        val generation = ++genresGeneration
        mutableState.update { it.copy(genresLoading = true, genresError = false) }
        viewModelScope.launch {
            val genres = mutableListOf<Genre>()
            var offset = 0
            while (true) {
                val result = readCatalogGenres?.invoke(100, offset, CatalogSource.SERVER_WITH_FALLBACK)
                    ?: when (val old = listGenres(limit = 100, offset = offset)) { is BookResult.Success -> CatalogReadResult.Server(old.value); is BookResult.Failure -> CatalogReadResult.Failure(old.error) }
                if (generation != genresGeneration || localTransition) return@launch
                when (result) {
                    is CatalogReadResult.Server -> {
                        val page = result.value
                        genres.addAll(page.items)
                        offset += page.items.size
                        if (page.items.isEmpty() || offset >= page.total) {
                            mutableState.update { it.copy(genres = genres.distinctBy(Genre::id), genresLoading = false) }
                            return@launch
                        }
                    }
                    is CatalogReadResult.Snapshot, CatalogReadResult.NoSnapshot -> { mutableState.update { it.copy(genresLoading = false) }; enterLocal(); return@launch }
                    is CatalogReadResult.Failure -> {
                        mutableState.update { it.copy(genres = genres.distinctBy(Genre::id), genresLoading = false, genresError = true) }
                        if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired)
                        return@launch
                    }
                }
            }
        }
    }
    private fun load(more: Boolean = false) {
        loadJob?.cancel()
        val generation = ++loadGeneration
        val s = state.value
        val offset = if (more) s.books.size else 0
        val query = BookListQuery(search = s.search.trim().ifEmpty { null }, author = s.author.trim().ifEmpty { null },
            publisher = s.publisher.trim().ifEmpty { null }, year = s.year.toIntOrNull(), genreIds = s.selectedGenres, archived = s.archived, offset = offset, sort = s.sort)
        // Keep only results for the same query; a different filter must never show stale matches.
        val sameQuery = loadedQuery == query.copy(offset = 0)
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null, books = if (more || sameQuery) it.books else emptyList(), hasMore = if (more || sameQuery) it.hasMore else false) }
        loadJob = viewModelScope.launch {
            val result = readCatalogBooks?.invoke(query, CatalogSource.SERVER_WITH_FALLBACK)
                ?: when (val old = listBooks(query)) { is BookResult.Success -> CatalogReadResult.Server(old.value); is BookResult.Failure -> CatalogReadResult.Failure(old.error) }
            if (generation != loadGeneration || localTransition) return@launch
            when (result) {
            is CatalogReadResult.Server -> { loadedQuery = query.copy(offset = 0); mutableState.update { val books = if (more) it.books + result.value.items else result.value.items; it.copy(books = books, loading = false, loadingMore = false, hasMore = books.size < result.value.total && result.value.items.isNotEmpty()) } }
            is CatalogReadResult.Snapshot, CatalogReadResult.NoSnapshot -> { mutableState.update { it.copy(loading = false, loadingMore = false) }; enterLocal() }
            is CatalogReadResult.Failure -> { mutableState.update { it.copy(loading = false, loadingMore = false, error = message(result.error), hasMore = if (result.error == BookError.TemporaryFailure) false else it.hasMore) }; if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired) }
        } }
    }
    private fun loadDetail(id: UUID) {
        detailJob?.cancel(); val generation = ++detailGeneration; mutableState.update { it.copy(detailOpen = true, detail = null, detailLoading = true, detailError = null) }
        detailJob = viewModelScope.launch {
            val result = readCatalogBook?.invoke(id, CatalogSource.SERVER_WITH_FALLBACK)
                ?: when (val old = getBook(id)) { is BookResult.Success -> CatalogReadResult.Server(old.value); is BookResult.Failure -> CatalogReadResult.Failure(old.error) }
            if (generation != detailGeneration || localTransition) return@launch
            when (result) {
            is CatalogReadResult.Server -> mutableState.update { it.copy(detail = result.value, detailLoading = false) }
            is CatalogReadResult.Snapshot, CatalogReadResult.NoSnapshot -> { mutableState.update { it.copy(detailLoading = false) }; enterLocal() }
            is CatalogReadResult.Failure -> { mutableState.update { it.copy(detailLoading = false, detailError = message(result.error)) }; if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired) }
        } }
    }
    private fun message(error: BookError) = when (error) {
        BookError.TemporaryFailure -> R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit_2
        BookError.BookNotFound -> R.string.ui_kniga_ne_naydena
        BookError.InvalidSession -> R.string.ui_sessiya_zavershena_voydite_snova
        BookError.AccountNotApproved -> R.string.ui_akkaunt_eschyo_ne_podtverzhdyon
        BookError.BookHasActiveReservations -> R.string.ui_u_knigi_est_aktivnye_zayavki_zavershite_ih_pered_arhivi
        BookError.StockBelowCommitted -> R.string.ui_kolichestvo_ekzemplyarov_menshe_chisla_zarezervirovanny
        is BookError.IsbnAlreadyExists -> R.string.ui_kniga_s_takim_isbn_uzhe_suschestvuet
        BookError.InvalidData -> R.string.ui_proverte_zapolnenie_poley_knigi
        else -> R.string.ui_ne_udalos_zagruzit_dannye_poprobuyte_eschyo_raz
    }

    private fun saveBook() {
        val s = state.value; val form = s.form ?: return
        if (s.actionBusy) return
        if (!form.isValid()) { mutableState.update { it.copy(touchedFormFields = BookFormField.entries.toSet()) }; return }
        val year = form.year.toIntOrNull(); val copies = form.copies.toIntOrNull()
        if (year == null || copies == null || form.title.isBlank() || form.authors.isBlank() || form.genres.isBlank() || form.publisher.isBlank()) {
            mutableState.update { it.copy(actionError = R.string.ui_zapolnite_nazvanie_avtora_zhanr_izdatelstvo_god_i_kolic) }; return
        }
        val authors = form.authors.split(',').map(String::trim).filter(String::isNotEmpty)
        val genres = form.genres.split(',').map(String::trim).filter(String::isNotEmpty)
        mutableState.update { it.copy(actionBusy = true, actionError = null) }
        viewModelScope.launch {
            val result = if (s.editingId == null) createBook(CreateBookParams(form.title.trim(), authors, genres, form.publisher.trim(), year, copies, form.accepting, form.series.trim().ifEmpty { null }, form.description.trim().ifEmpty { null }, form.isbn.trim().ifEmpty { null }))
            else updateBook(s.editingId, UpdateBookParams(title = BookChange.Set(form.title.trim()), authors = BookChange.Set(authors), genres = BookChange.Set(genres), publisher = BookChange.Set(form.publisher.trim()), publicationYear = BookChange.Set(year), totalCopies = BookChange.Set(copies), acceptingReservations = BookChange.Set(form.accepting), series = BookChange.Set(form.series.trim().ifEmpty { null }), description = BookChange.Set(form.description.trim().ifEmpty { null }), isbn = BookChange.Set(form.isbn.trim().ifEmpty { null })))
            when (result) {
                is BookResult.Success -> {
                    if (selectedCover != null) {
                        mutableState.update { it.copy(savedBookPendingCover = result.value) }
                        processCover(result.value, refreshOnly = false)
                    } else finishBook(result.value)
                }
                is BookResult.Failure -> { mutableState.update { it.copy(actionBusy = false, actionError = message(result.error)) }; if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired) }
            }
        }
    }
    private fun finishBook(book: BookDetail) {
        selectedBook = book.summary.id
        selectedCover = null
        mutableState.update { it.copy(actionBusy = false, form = null, detail = book, detailOpen = true, coverUri = null, coverFailure = null, coverRefreshRequired = false, savedBookPendingCover = null) }
        load()
        loadGenres()
    }

    private suspend fun processCover(book: BookDetail, refreshOnly: Boolean) {
        mutableState.update { it.copy(actionBusy = true, coverFailure = null) }
        if (!refreshOnly) {
            val image = selectedCover
            val result = if (image != null && uploadBookCover != null) uploadBookCover.invoke(book.summary.id, image) else BookCoverUploadResult.PreparationFailed
            if (result != BookCoverUploadResult.Success) {
                val message = when (result) {
                    BookCoverUploadResult.PreparationFailed -> R.string.ui_ne_udalos_obrabotat_izobrazhenie_vyberite_drugoy_fayl
                    BookCoverUploadResult.NetworkFailure -> R.string.ui_net_svyazi_s_serverom_povtorite_zagruzku_oblozhki
                    is BookCoverUploadResult.ServerRejected -> when (result.error) {
                        BookCoverServerError.InvalidSession -> R.string.ui_sessiya_zavershena_voydite_snova
                        BookCoverServerError.InvalidImage, BookCoverServerError.UnsupportedMediaType -> R.string.ui_format_izobrazheniya_ne_podderzhivaetsya
                        BookCoverServerError.PayloadTooLarge -> R.string.ui_izobrazhenie_slishkom_bolshoe
                        else -> R.string.ui_ne_udalos_zagruzit_oblozhku_poprobuyte_eschyo_raz
                    }
                    else -> R.string.ui_ne_udalos_zagruzit_oblozhku_2
                }
                mutableState.update { it.copy(actionBusy = false, coverFailure = message, coverRefreshRequired = false) }
                if (result is BookCoverUploadResult.ServerRejected && result.error == BookCoverServerError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired)
                return
            }
            mutableState.update { it.copy(coverRefreshRequired = true) }
        }
        when (val result = getBook(book.summary.id)) {
            is BookResult.Success -> finishBook(result.value)
            is BookResult.Failure -> {
                mutableState.update { it.copy(actionBusy = false, coverFailure = R.string.ui_oblozhka_zagruzhena_no_ne_udalos_obnovit_kartochku_knig, coverRefreshRequired = true) }
                if (result.error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired)
            }
        }
    }
    private fun changeArchive(restore: Boolean) {
        val id = state.value.detail?.summary?.id ?: return
        if (state.value.actionBusy) return
        mutableState.update { it.copy(actionBusy = true, actionError = null, archiveConfirmation = false) }
        viewModelScope.launch {
            val error = if (restore) (restoreBook(id) as? BookResult.Failure)?.error else (archiveBook(id) as? BookResult.Failure)?.error
            mutableState.update { it.copy(actionBusy = false, detailOpen = error != null, detail = if (error == null) null else it.detail, actionError = error?.let(::message)) }
            if (error == null) load() else if (error == BookError.InvalidSession) effectChannel.send(CatalogEffect.SignInRequired)
        }
    }
}

