package ru.bookio.bookio.presentation.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.util.UUID
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.time.Instant
import ru.bookio.bookio.R
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.ReadCatalogBook
import ru.bookio.bookio.domain.usecase.ReadCatalogBooks
import ru.bookio.bookio.domain.usecase.ReadCatalogGenres
import ru.bookio.bookio.presentation.ui.theme.*

@HiltViewModel
class OfflineCatalogViewModel @Inject constructor(
    private val books: ReadCatalogBooks,
    private val genres: ReadCatalogGenres,
    private val book: ReadCatalogBook,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CatalogState())
    val state = mutableState.asStateFlow()
    private val mutableLoadedAt = MutableStateFlow<Instant?>(null)
    val loadedAt = mutableLoadedAt.asStateFlow()
    private val mutableDetailLoadedAt = MutableStateFlow<Instant?>(null)
    val detailLoadedAt = mutableDetailLoadedAt.asStateFlow()
    private val invalidSession = Channel<Unit>(Channel.BUFFERED)
    val sessionExpired = invalidSession.receiveAsFlow()
    private var nextOffset: Int? = null
    private var initialized = false
    private var job: Job? = null
    private var detailJob: Job? = null
    private var genresJob: Job? = null
    private var selectedId: UUID? = null
    private var loadGeneration = 0
    private var detailGeneration = 0

    fun currentSeed() = OfflineCatalogSeed(state.value, selectedId)

    fun reset() {
        loadGeneration++
        detailGeneration++
        job?.cancel()
        detailJob?.cancel()
        genresJob?.cancel()
        initialized = false
        nextOffset = null
        selectedId = null
        mutableLoadedAt.value = null
        mutableDetailLoadedAt.value = null
        mutableState.value = CatalogState()
    }

    private suspend fun errorMessage(error: BookError): Int {
        if (error == BookError.InvalidSession) invalidSession.send(Unit)
        return when (error) {
            BookError.InvalidSession -> R.string.ui_sessiya_zavershena_voydite_snova
            BookError.AccountNotApproved -> R.string.ui_akkaunt_eschyo_ne_podtverzhdyon
            BookError.BookNotFound -> R.string.ui_kniga_ne_naydena
            BookError.TemporaryFailure -> R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit_2
            else -> R.string.ui_ne_udalos_zagruzit_dannye_poprobuyte_eschyo_raz
        }
    }

    fun initialize(first: CatalogReadResult.Snapshot<CachedCatalogPage<BookSummary>>?, seed: OfflineCatalogSeed?) {
        if (initialized) return
        initialized = true
        if (seed != null) {
            mutableState.value = CatalogState(search = seed.state.search, author = seed.state.author, publisher = seed.state.publisher,
                year = seed.state.year, selectedGenres = seed.state.selectedGenres, sort = seed.state.sort, archived = seed.state.archived)
            load()
            seed.bookId?.let { selectedId = it; loadDetail(it) }
        } else if (first != null) {
            nextOffset = first.value.nextOffset
            mutableLoadedAt.value = first.loadedAt
            mutableState.update { it.copy(books = first.value.page.items, hasMore = nextOffset != null) }
        } else load()
        loadGenres()
    }

    fun accept(intent: CatalogIntent) {
        when (intent) {
            is CatalogIntent.Search -> { loadGeneration++; mutableState.update { it.copy(search = intent.value) }; job?.cancel(); job = viewModelScope.launch { delay(350); load() } }
            is CatalogIntent.Author -> mutableState.update { it.copy(author = intent.value) }
            is CatalogIntent.Publisher -> mutableState.update { it.copy(publisher = intent.value) }
            is CatalogIntent.Year -> mutableState.update { it.copy(year = intent.value.filter(Char::isDigit).take(4)) }
            is CatalogIntent.Genres -> mutableState.update { it.copy(selectedGenres = intent.value) }
            CatalogIntent.OpenFilters -> mutableState.update { it.copy(filtersOpen = true) }
            CatalogIntent.CloseFilters -> mutableState.update { it.copy(filtersOpen = false) }
            CatalogIntent.RetryGenres -> loadGenres()
            CatalogIntent.ApplyFilters -> { mutableState.update { it.copy(filtersOpen = false) }; load() }
            CatalogIntent.Reset -> { mutableState.update { it.copy(search = "", author = "", publisher = "", year = "", selectedGenres = emptySet(), filtersOpen = false) }; load() }
            CatalogIntent.CycleSort -> { mutableState.update { it.copy(sort = when (it.sort) { BookSort.DEFAULT -> BookSort.RATING_DESC; BookSort.RATING_DESC -> BookSort.RATING_ASC; BookSort.RATING_ASC -> BookSort.DEFAULT }) }; load() }
            CatalogIntent.LoadMore -> if (!state.value.loading && !state.value.loadingMore && nextOffset != null) load(true)
            is CatalogIntent.OpenBook -> { selectedId = intent.id; loadDetail(intent.id) }
            CatalogIntent.RetryBook -> selectedId?.let(::loadDetail)
            CatalogIntent.CloseBook -> { detailGeneration++; detailJob?.cancel(); selectedId = null; mutableState.update { it.copy(detailOpen = false, detail = null, detailError = null) } }
            else -> Unit
        }
    }

    private fun load(more: Boolean = false) {
        job?.cancel()
        val generation = ++loadGeneration
        val s = state.value
        val query = BookListQuery(search = s.search.trim().ifEmpty { null }, author = s.author.trim().ifEmpty { null },
            publisher = s.publisher.trim().ifEmpty { null }, year = s.year.toIntOrNull(), genreIds = s.selectedGenres,
            sort = s.sort, archived = s.archived, offset = if (more) nextOffset ?: return else 0)
        if (!more) { nextOffset = null; mutableLoadedAt.value = null }
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null, books = if (more) it.books else emptyList(), hasMore = more && it.hasMore) }
        job = viewModelScope.launch {
            val result = books(query, CatalogSource.LOCAL_ONLY)
            if (generation != loadGeneration) return@launch
            when (result) {
                is CatalogReadResult.Snapshot -> {
                    nextOffset = result.value.nextOffset
                    mutableLoadedAt.value = result.loadedAt
                    mutableState.update { it.copy(books = if (more) it.books + result.value.page.items else result.value.page.items, loading = false, loadingMore = false, hasMore = nextOffset != null) }
                }
                CatalogReadResult.NoSnapshot -> mutableState.update { it.copy(loading = false, loadingMore = false, hasMore = false, error = R.string.catalog_offline_no_snapshot) }
                is CatalogReadResult.Failure -> { val message = errorMessage(result.error); mutableState.update { it.copy(loading = false, loadingMore = false, hasMore = false, error = message) } }
                is CatalogReadResult.Server -> Unit
            }
        }
    }

    private fun loadGenres() {
        genresJob?.cancel()
        genresJob = viewModelScope.launch {
            val all = mutableListOf<ru.bookio.bookio.domain.model.Genre>()
            var offset = 0
            mutableState.update { it.copy(genresLoading = true, genresError = false) }
            while (true) {
                when (val result = genres(100, offset, CatalogSource.LOCAL_ONLY)) {
                    is CatalogReadResult.Snapshot -> {
                        all += result.value.page.items
                        val next = result.value.nextOffset
                        if (next == null || next <= offset) break
                        offset = next
                    }
                    is CatalogReadResult.Failure -> {
                        errorMessage(result.error)
                        mutableState.update { it.copy(genresLoading = false, genresError = true) }
                        return@launch
                    }
                    else -> { mutableState.update { it.copy(genresLoading = false, genresError = true) }; return@launch }
                }
            }
            mutableState.update { it.copy(genres = all.distinctBy { genre -> genre.id }, genresLoading = false) }
        }
    }

    private fun loadDetail(id: UUID) {
        detailJob?.cancel()
        val generation = ++detailGeneration
        mutableDetailLoadedAt.value = null
        mutableState.update { it.copy(detailOpen = true, detailLoading = true, detail = null, detailError = null) }
        detailJob = viewModelScope.launch {
            val result = book(id, CatalogSource.LOCAL_ONLY)
            if (generation != detailGeneration) return@launch
            when (result) {
                is CatalogReadResult.Snapshot -> {
                    val b = result.value
                    mutableDetailLoadedAt.value = result.loadedAt
                    val detail = BookDetail(b.summary, b.publisher, b.publicationYear, b.series, b.description, b.isbn, b.createdAt, b.updatedAt)
                    mutableState.update { it.copy(detail = detail, detailLoading = false) }
                }
                CatalogReadResult.NoSnapshot -> mutableState.update { it.copy(detailLoading = false, detailError = R.string.catalog_offline_no_snapshot) }
                is CatalogReadResult.Failure -> { val message = errorMessage(result.error); mutableState.update { it.copy(detailLoading = false, detailError = message) } }
                is CatalogReadResult.Server -> Unit
            }
        }
    }
}

@Composable
fun OfflineCatalogRoute(viewModel: OfflineCatalogViewModel, first: CatalogReadResult.Snapshot<CachedCatalogPage<BookSummary>>?, seed: OfflineCatalogSeed?, busy: Boolean, onRetry: (OfflineCatalogSeed) -> Unit, onLogout: () -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val loadedAt by viewModel.loadedAt.collectAsStateWithLifecycle()
    val detailLoadedAt by viewModel.detailLoadedAt.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.initialize(first, seed) }
    LaunchedEffect(viewModel) { viewModel.sessionExpired.collect { onSignInRequired() } }
    DisposableEffect(viewModel) { onDispose { viewModel.reset() } }
    val c = bookioCatalogColors()
    val retry = { onRetry(viewModel.currentSeed()) }
    BackHandler(enabled = state.detailOpen) { viewModel.accept(CatalogIntent.CloseBook) }
    CatalogFilters(state.browseState(), c, viewModel::accept)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.catalog_offline_status), color = c.text)
                (if (state.detailOpen) detailLoadedAt else loadedAt)?.let { instant ->
                    val formatted = remember(instant) { DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(instant.toEpochMilliseconds())) }
                    Text(stringResource(R.string.catalog_offline_updated, formatted), color = c.muted, fontSize = BookioTextSize.helper)
                }
                Text(stringResource(R.string.catalog_offline_values), color = c.muted, fontSize = BookioTextSize.helper)
            }
            TextButton(onClick = retry, enabled = !busy) { Text(stringResource(R.string.ui_povtorit)) }
        }
        if (state.detailOpen) {
            Column(Modifier.weight(1f)) {
                BookDetailsScreen(state.detailsState(), c, { if (it == CatalogIntent.RetryBook) retry() else viewModel.accept(it) }, details = { book ->
                    Text(stringResource(R.string.catalog_offline_rating, book.summary.averageRating?.toString() ?: "—"), color = c.accent)
                    Text(stringResource(R.string.book_stock_available, book.summary.stock.availableCopies.toString()), color = c.accent)
                }, actions = {})
            }
        } else {
            Text(stringResource(R.string.nav_catalog), Modifier.padding(16.dp), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
            CatalogSearch(state.browseState(), c, viewModel::accept)
            CatalogBookGrid(state.browseState(), c, { if (it == CatalogIntent.Retry) retry() else viewModel.accept(it) }, Modifier.weight(1f))
        }
        TextButton(onClick = onLogout, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.catalog_offline_logout)) }
    }
}
