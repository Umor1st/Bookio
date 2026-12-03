package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.model.User
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookChange
import ru.bookio.bookio.domain.repository.BookCoverRepository
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.repository.UpdateBookParams

class FakeBookRepository internal constructor(
    private val authRepository: AuthRepository,
    books: List<BookDetail> = defaultFakeBooks(),
    private val now: () -> Instant,
    private val refreshReservations: suspend () -> Unit,
) : BookRepository, BookCoverRepository, FavoritesRepository {
    constructor(
        authRepository: AuthRepository,
        books: List<BookDetail> = defaultFakeBooks(),
        now: () -> Instant = { Clock.System.now() },
    ) : this(authRepository, books, now, {})

    private val booksById = books.associateBy { it.summary.id }.toMutableMap()
    private val favoritesByStudent = mutableMapOf<String, MutableSet<UUID>>()
    private val genresByName = mutableMapOf<String, Genre>()
    private val mutex = Mutex()
    private var nextError: BookError? = null
    private var nextCoverFailure: BookCoverUploadResult.Failure? = null

    init {
        books.flatMap { it.summary.genres }.forEach(::resolveGenre)
    }

    suspend fun failNext(error: BookError = BookError.TemporaryFailure) {
        mutex.withLock { nextError = error }
    }

    internal suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        mutex.withLock { nextCoverFailure = failure }
    }

    internal suspend fun reservationBook(bookId: UUID, studentId: String? = null): BookDetail =
        mutex.withLock { booksById.getValue(bookId).withFavoriteFor(studentId) }

    internal suspend fun <T> reserveCopy(
        bookId: UUID,
        studentId: String,
        create: (BookDetail?) -> ReservationResult<T>,
    ): ReservationResult<T> = mutex.withLock {
        val book = booksById[bookId]?.takeIf { it.archivedAt == null }
        val result = create(book?.withFavoriteFor(studentId))
        if (result is ReservationResult.Success) {
            val current = checkNotNull(book)
            val summary = current.summary
            val stock = summary.stock
            val reserved = stock.copy(
                reservedCopies = stock.reservedCopies + 1,
                availableCopies = stock.availableCopies - 1,
            )
            booksById[bookId] = current.copy(summary = summary.copy(stock = reserved))
        }
        result
    }

    internal suspend fun <T> updateReservationStock(
        bookId: UUID,
        reservedDelta: Int,
        borrowedDelta: Int,
        updateReservation: (BookDetail) -> T,
    ): T = mutex.withLock {
        val book = booksById.getValue(bookId)
        val summary = book.summary
        val stock = summary.stock
        val updatedStock = stock.copy(
            reservedCopies = stock.reservedCopies + reservedDelta,
            borrowedCopies = stock.borrowedCopies + borrowedDelta,
            availableCopies = stock.availableCopies - reservedDelta - borrowedDelta,
        )
        val updated = book.copy(summary = summary.copy(stock = updatedStock))
        val result = updateReservation(updated)
        booksById[bookId] = updated
        result
    }

    override suspend fun uploadBookCover(bookId: UUID, image: SelectedBookCover): BookCoverUploadResult =
        mutex.withLock {
            nextCoverFailure?.let {
                nextCoverFailure = null
                return@withLock it
            }
            val user = authRepository.currentSession()?.user
                ?: return@withLock BookCoverUploadResult.ServerRejected(BookCoverServerError.InvalidSession)
            if (user.role != UserRole.LIBRARIAN) {
                return@withLock BookCoverUploadResult.ServerRejected(BookCoverServerError.Forbidden)
            }
            if (user.status != AccountStatus.ACTIVE) {
                return@withLock BookCoverUploadResult.ServerRejected(BookCoverServerError.AccountNotApproved)
            }
            val book = booksById[bookId]?.takeIf { it.archivedAt == null }
                ?: return@withLock BookCoverUploadResult.ServerRejected(BookCoverServerError.BookNotFound)
            val coverUrl = "https://bookio.invalid/media/covers/${UUID.randomUUID()}.webp"
            save(book.copy(summary = book.summary.copy(coverUrl = coverUrl), updatedAt = now()))
            BookCoverUploadResult.Success
        }

    override suspend fun listBooks(query: BookListQuery): BookResult<CatalogPage<BookSummary>> =
        catalogOperation(requiredRole = UserRole.LIBRARIAN.takeIf { query.archived }) {
            if (!validPage(query.limit, query.offset) || query.year?.let { it !in 1..2100 } == true) {
                return@catalogOperation failure(BookError.InvalidData)
            }

            val search = query.search?.trim().orEmpty()
            val author = query.author?.trim()
            val publisher = query.publisher?.trim()
            val matches = booksById.values.asSequence()
                .filter { (it.archivedAt != null) == query.archived }
                .filter {
                    search.isEmpty() || it.summary.title.contains(search, ignoreCase = true) ||
                        it.summary.authors.any { name -> name.contains(search, ignoreCase = true) }
                }
                .filter { author == null || it.summary.authors.any { name -> name.equals(author, ignoreCase = true) } }
                .filter { publisher == null || it.publisher.equals(publisher, ignoreCase = true) }
                .filter { query.year == null || it.publicationYear == query.year }
                .filter {
                    query.genreIds.isEmpty() ||
                        it.summary.genres.any { name -> genresByName.getValue(name.lowercase()).id in query.genreIds }
                }
                .sortedWith(bookOrder)
                .map { it.summary }
                .toList()
            BookResult.Success(matches.page(query.limit, query.offset))
        }

    override suspend fun getBook(bookId: UUID): BookResult<BookDetail> = catalogOperation { user ->
        val book = booksById[bookId]
        if (book == null || book.archivedAt != null && user.role != UserRole.LIBRARIAN) {
            return@catalogOperation failure(BookError.BookNotFound)
        }
        BookResult.Success(book.withFavoriteFor(user.id.takeIf { user.role == UserRole.STUDENT }))
    }

    override suspend fun listFavorites(limit: Int, offset: Int): BookResult<CatalogPage<BookSummary>> =
        catalogOperation(requiredRole = UserRole.STUDENT) { student ->
            if (!validPage(limit, offset)) return@catalogOperation failure(BookError.InvalidData)
            val matches = favoritesByStudent[student.id].orEmpty()
                .map(booksById::getValue)
                .filter { it.archivedAt == null }
                .sortedWith(bookOrder)
                .map { it.summary }
            BookResult.Success(matches.page(limit, offset))
        }

    override suspend fun addFavorite(bookId: UUID): BookResult<Unit> =
        catalogOperation(requiredRole = UserRole.STUDENT) { student ->
            booksById[bookId]?.takeIf { it.archivedAt == null }
                ?: return@catalogOperation failure(BookError.BookNotFound)
            favoritesByStudent.getOrPut(student.id) { mutableSetOf() }.add(bookId)
            BookResult.Success(Unit)
        }

    override suspend fun removeFavorite(bookId: UUID): BookResult<Unit> =
        catalogOperation(requiredRole = UserRole.STUDENT) { student ->
            if (bookId !in booksById) return@catalogOperation failure(BookError.BookNotFound)
            favoritesByStudent[student.id]?.remove(bookId)
            BookResult.Success(Unit)
        }

    override suspend fun listGenres(limit: Int, offset: Int): BookResult<CatalogPage<Genre>> =
        catalogOperation {
            if (!validPage(limit, offset)) return@catalogOperation failure(BookError.InvalidData)
            val genres = booksById.values.asSequence()
                .filter { it.archivedAt == null }
                .flatMap { it.summary.genres.asSequence() }
                .map { genresByName.getValue(it.lowercase()) }
                .distinctBy { it.id }
                .sortedWith(genreOrder)
                .toList()
            BookResult.Success(genres.page(limit, offset))
        }

    override suspend fun createBook(params: CreateBookParams): BookResult<BookDetail> =
        catalogOperation(requiredRole = UserRole.LIBRARIAN) {
            val title = requiredText(params.title, 255)
            val authors = normalizeNames(params.authors, 200)
            val genres = normalizeGenres(params.genres)
            val publisher = requiredText(params.publisher, 200)
            val year = normalizeYear(params.publicationYear)
            val total = normalizeTotal(params.totalCopies)
            val series = optionalText(params.series, 200)
            val description = optionalText(params.description, 5000)
            val isbn = normalizeIsbn(params.isbn)
            isbnConflict(isbn)?.let { return@catalogOperation failure(it) }

            val time = now()
            val summary = BookSummary(
                id = UUID.randomUUID(),
                title = title,
                authors = authors,
                genres = genreNames(genres),
                coverUrl = null,
                stock = BookStock(total),
                acceptingReservations = params.acceptingReservations,
            )
            save(BookDetail(summary, publisher, year, series, description, isbn, time, time))
        }

    override suspend fun updateBook(bookId: UUID, params: UpdateBookParams): BookResult<BookDetail> =
        catalogOperation(requiredRole = UserRole.LIBRARIAN) {
            if (params == UpdateBookParams()) return@catalogOperation failure(BookError.InvalidData)
            val title = params.title.normalize { requiredText(it, 255) }
            val authors = params.authors.normalize { normalizeNames(it, 200) }
            val genres = params.genres.normalize(::normalizeGenres)
            val publisher = params.publisher.normalize { requiredText(it, 200) }
            val year = params.publicationYear.normalize(::normalizeYear)
            val total = params.totalCopies.normalize(::normalizeTotal)
            val series = params.series.normalize { optionalText(it, 200) }
            val description = params.description.normalize { optionalText(it, 5000) }
            val isbn = params.isbn.normalize(::normalizeIsbn)

            val book = booksById[bookId]?.takeIf { it.archivedAt == null }
                ?: return@catalogOperation failure(BookError.BookNotFound)
            val isbnAfter = isbn.orExisting(book.isbn)
            isbnConflict(isbnAfter, excluding = bookId)?.let { return@catalogOperation failure(it) }
            val stock = book.summary.stock
            val totalAfter = total.orExisting(stock.totalCopies)
            val available = totalAfter - stock.reservedCopies.toLong() - stock.borrowedCopies
            if (available < 0) return@catalogOperation failure(BookError.StockBelowCommitted)

            val summary = book.summary.copy(
                title = title.orExisting(book.summary.title),
                authors = authors.orExisting(book.summary.authors),
                genres = genres.normalize(::genreNames).orExisting(book.summary.genres),
                stock = stock.copy(totalCopies = totalAfter, availableCopies = available.toInt()),
                acceptingReservations = params.acceptingReservations.orExisting(book.summary.acceptingReservations),
            )
            save(book.copy(
                summary = summary,
                publisher = publisher.orExisting(book.publisher),
                publicationYear = year.orExisting(book.publicationYear),
                series = series.orExisting(book.series),
                description = description.orExisting(book.description),
                isbn = isbnAfter,
                updatedAt = now(),
            ))
        }

    override suspend fun archiveBook(bookId: UUID): BookResult<Unit> =
        catalogOperation(requiredRole = UserRole.LIBRARIAN) {
            val book = booksById[bookId] ?: return@catalogOperation failure(BookError.BookNotFound)
            if (book.archivedAt == null) {
                val stock = book.summary.stock
                if (stock.reservedCopies > 0 || stock.borrowedCopies > 0) {
                    return@catalogOperation failure(BookError.BookHasActiveReservations)
                }
                val time = now()
                save(book.copy(
                    summary = book.summary.copy(acceptingReservations = false),
                    archivedAt = time,
                    updatedAt = time,
                ))
            }
            BookResult.Success(Unit)
        }

    override suspend fun restoreBook(bookId: UUID): BookResult<BookDetail> =
        catalogOperation(requiredRole = UserRole.LIBRARIAN) {
            val book = booksById[bookId] ?: return@catalogOperation failure(BookError.BookNotFound)
            if (book.archivedAt == null) return@catalogOperation BookResult.Success(book)

            save(book.copy(
                summary = book.summary.copy(acceptingReservations = false),
                archivedAt = null,
                updatedAt = now(),
            ))
        }

    private suspend fun <T> catalogOperation(
        requiredRole: UserRole? = null,
        action: (User) -> BookResult<T>,
    ): BookResult<T> {
        // Reservation changes acquire the reservation lock before the book lock.
        refreshReservations()
        return mutex.withLock {
            nextError?.let {
                nextError = null
                return@withLock failure(it)
            }
            val user = authRepository.currentSession()?.user ?: return@withLock failure(BookError.InvalidSession)
            if (requiredRole != null && user.role != requiredRole) return@withLock failure(BookError.Forbidden)
            if (user.status != AccountStatus.ACTIVE) return@withLock failure(BookError.AccountNotApproved)
            try {
                action(user)
            } catch (_: InvalidBookData) {
                failure(BookError.InvalidData)
            }
        }
    }

    private fun BookDetail.withFavoriteFor(studentId: String?): BookDetail =
        copy(isFavorite = studentId != null && summary.id in favoritesByStudent[studentId].orEmpty())

    private fun save(book: BookDetail): BookResult.Success<BookDetail> {
        booksById[book.summary.id] = book
        return BookResult.Success(book)
    }

    private fun isbnConflict(isbn: String?, excluding: UUID? = null): BookError.IsbnAlreadyExists? {
        if (isbn == null) return null
        return booksById.values.firstOrNull { it.summary.id != excluding && it.isbn == isbn }
            ?.let { BookError.IsbnAlreadyExists(it.summary.id, archived = it.archivedAt != null) }
    }

    private fun resolveGenre(name: String): Genre {
        val key = name.lowercase()
        return genresByName.getOrPut(key) { Genre(UUID.nameUUIDFromBytes(key.toByteArray()), name) }
    }

    private fun genreNames(names: List<String>): List<String> =
        names.map(::resolveGenre).sortedWith(genreOrder).map { it.name }
}

private fun failure(error: BookError) = BookResult.Failure(error)

private fun validPage(limit: Int, offset: Int) = limit in 1..100 && offset >= 0

private fun <T> List<T>.page(limit: Int, offset: Int) =
    CatalogPage(drop(offset).take(limit), size, limit, offset)

private val bookOrder = compareByDescending<BookDetail> { it.createdAt }.thenBy { it.summary.id.toString() }
private val genreOrder = compareBy<Genre>({ it.name.lowercase() }, { it.id.toString() })

private fun <T> BookChange<T>.normalize(transform: (T) -> T): BookChange<T> = when (this) {
    BookChange.Unchanged -> BookChange.Unchanged
    is BookChange.Set -> BookChange.Set(transform(value))
}

private fun <T> BookChange<T>.orExisting(existing: T): T = when (this) {
    BookChange.Unchanged -> existing
    is BookChange.Set -> value
}
