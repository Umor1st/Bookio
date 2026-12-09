package ru.bookio.bookio.presentation.catalog

import java.util.UUID
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookSort

/** Данные, общие для поиска и просмотра книг обеими ролями. */
data class CatalogBrowseState(
    val books: List<BookSummary>, val genres: List<Genre>, val search: String,
    val author: String, val publisher: String, val year: String, val selectedGenres: Set<UUID>,
    val filtersOpen: Boolean, val loading: Boolean, val loadingMore: Boolean,
    val hasMore: Boolean, val error: String?, val sort: BookSort = BookSort.DEFAULT, val genresLoading: Boolean = false, val genresError: Boolean = false,
)
data class BookDetailsState(val open: Boolean, val loading: Boolean, val error: String?, val book: BookDetail?, val favoriteBusy: Boolean = false, val favoriteError: String? = null)
data class StudentCatalogState(val browse: CatalogBrowseState, val details: BookDetailsState)
data class LibrarianCatalogState(
    val browse: CatalogBrowseState, val details: BookDetailsState, val archived: Boolean,
    val form: BookForm?, val editingId: UUID?, val actionBusy: Boolean,
    val actionError: String?, val archiveConfirmation: Boolean, val touchedFormFields: Set<BookFormField>,
    val coverUri: String?, val coverFailure: String?, val coverRefreshRequired: Boolean, val savedBookPendingCover: BookDetail?,
)

internal fun CatalogState.browseState() = CatalogBrowseState(books, genres, search, author, publisher, year, selectedGenres, filtersOpen, loading, loadingMore, hasMore, error, sort, genresLoading, genresError)
internal fun CatalogState.detailsState() = BookDetailsState(detailOpen, detailLoading, detailError, detail, favoriteBusy, favoriteError)
internal fun CatalogState.studentState() = StudentCatalogState(browseState(), detailsState())
internal fun CatalogState.librarianState() = LibrarianCatalogState(browseState(), detailsState(), archived, form, editingId, actionBusy, actionError, archiveConfirmation, touchedFormFields, coverUri, coverFailure, coverRefreshRequired, savedBookPendingCover)
