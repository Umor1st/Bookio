package ru.bookio.bookio.di

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.model.ReviewWriteResult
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
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.ReviewResult
import ru.bookio.bookio.domain.repository.SaveMyReviewParams
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.repository.UpdateBookParams

class FakeBookRepository internal constructor(
    private val authRepository: AuthRepository,
    books: List<BookDetail> = defaultFakeBooks(),
    private val now: () -> Instant,
    private val refreshReservations: suspend () -> Unit,
    initialReviews: List<BookReview> = emptyList(),
) : BookRepository, BookCoverRepository, FavoritesRepository, ReviewRepository {
    constructor(
        authRepository: AuthRepository,
        books: List<BookDetail> = defaultFakeBooks(),
        now: () -> Instant = { Clock.System.now() },
    ) : this(authRepository, books, now, {})

    private val booksById = books.associateBy { it.summary.id }.toMutableMap()
    private val favoritesByStudent = mutableMapOf<String, MutableSet<UUID>>()
    private val issuedBooksByStudent = mutableMapOf<String, MutableSet<UUID>>()
    private val reviewsByBook = mutableMapOf<UUID, MutableMap<String, BookReview>>()
    private val genresByName = mutableMapOf<String, Genre>()
    private val mutex = Mutex()
    private var nextError: BookError? = null
    private var nextCoverFailure: BookCoverUploadResult.Failure? = null

    init {
        books.flatMap { it.summary.genres }.forEach(::resolveGenre)
        for ((bookId, reviews) in initialReviews.groupBy { it.bookId }) {
            // У авторов предзаполненных рецензий нет учётных записей для входа.
            reviewsByBook[bookId] = reviews.associateBy { it.id.toString() }.toMutableMap()
            updateReviewSummary(booksById.getValue(bookId), myReview = null)
        }
    }

    suspend fun failNext(error: BookError = BookError.TemporaryFailure) {
        mutex.withLock { nextError = error }
    }

    internal suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        mutex.withLock { nextCoverFailure = failure }
    }

    internal suspend fun reservationBook(bookId: UUID, studentId: String? = null): BookDetail =
        mutex.withLock { booksById.getValue(bookId).withStudentContext(studentId) }

    internal suspend fun <T> reserveCopy(
        bookId: UUID,
        studentId: String,
        create: (BookDetail?) -> ReservationResult<T>,
    ): ReservationResult<T> = mutex.withLock {
        val book = booksById[bookId]?.takeIf { it.archivedAt == null }
        val result = create(book?.withStudentContext(studentId))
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
        issuedToStudentId: String? = null,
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
        if (issuedToStudentId != null) {
            issuedBooksByStudent.getOrPut(issuedToStudentId) { mutableSetOf() }.add(bookId)
        }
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
            val order = when (query.sort) {
                BookSort.DEFAULT -> bookOrder
                BookSort.RATING_DESC -> ratingOrder(reverseOrder())
                BookSort.RATING_ASC -> ratingOrder(naturalOrder())
            }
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
                .sortedWith(order)
                .map { it.summary }
                .toList()
            BookResult.Success(matches.page(query.limit, query.offset))
        }

    override suspend fun getBook(bookId: UUID): BookResult<BookDetail> = catalogOperation { user ->
        val book = booksById[bookId]
        if (book == null || book.archivedAt != null && user.role != UserRole.LIBRARIAN) {
            return@catalogOperation failure(BookError.BookNotFound)
        }
        BookResult.Success(book.withStudentContext(user.id.takeIf { user.role == UserRole.STUDENT }))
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

    override suspend fun listBookReviews(
        bookId: UUID,
        limit: Int,
        offset: Int,
    ): ReviewResult<CatalogPage<BookReview>> = reviewOperation {
        if (!validPage(limit, offset)) return@reviewOperation ReviewResult.Failure(ReviewError.INVALID_DATA)
        val book = booksById[bookId]?.takeIf { it.archivedAt == null }
            ?: return@reviewOperation ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND)
        val reviews = reviewsByBook[book.summary.id].orEmpty().values.sortedWith(
            compareByDescending<BookReview> { it.createdAt }.thenBy { it.id.toString() },
        )
        ReviewResult.Success(reviews.page(limit, offset))
    }

    override suspend fun saveMyReview(params: SaveMyReviewParams): ReviewResult<ReviewWriteResult> =
        reviewOperation(requiredRole = UserRole.STUDENT) { student ->
            val text = params.text.trim()
            if (text.codePointCount(0, text.length) !in 1..1000) {
                return@reviewOperation ReviewResult.Failure(ReviewError.INVALID_DATA)
            }
            val bookId = params.bookId
            val book = booksById[bookId]?.takeIf { it.archivedAt == null }
                ?: return@reviewOperation ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND)
            if (!canReview(bookId, student.id)) {
                return@reviewOperation ReviewResult.Failure(ReviewError.REVIEW_NOT_ALLOWED)
            }
            val reviews = reviewsByBook.getOrPut(bookId) { mutableMapOf() }
            val existing = reviews[student.id]
            val rating = params.rating.stars
            val review = when {
                existing == null -> {
                    val time = now()
                    val lastName = student.lastName
                    val initial = lastName.substring(0, lastName.offsetByCodePoints(0, 1))
                    BookReview(UUID.randomUUID(), "${student.firstName} $initial.", bookId, rating, text, time, time)
                }
                existing.rating == rating && existing.text == text -> existing
                else -> existing.copy(rating = rating, text = text, updatedAt = now())
            }
            reviews[student.id] = review
            ReviewResult.Success(updateReviewSummary(book, review))
        }

    override suspend fun deleteMyReview(bookId: UUID): ReviewResult<ReviewWriteResult> =
        reviewOperation(requiredRole = UserRole.STUDENT) { student ->
            val book = booksById[bookId] ?: return@reviewOperation ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND)
            reviewsByBook[bookId]?.remove(student.id)
            ReviewResult.Success(updateReviewSummary(book, myReview = null))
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
        // При изменении заявок их блокировка берётся раньше блокировки книг. Сохраняем этот порядок.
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

    private suspend fun <T> reviewOperation(
        requiredRole: UserRole? = null,
        action: (User) -> ReviewResult<T>,
    ): ReviewResult<T> = mutex.withLock {
        val user = authRepository.currentSession()?.user
            ?: return@withLock ReviewResult.Failure(ReviewError.INVALID_SESSION)
        if (requiredRole != null && user.role != requiredRole) {
            return@withLock ReviewResult.Failure(ReviewError.FORBIDDEN)
        }
        if (user.status != AccountStatus.ACTIVE) {
            return@withLock ReviewResult.Failure(ReviewError.ACCOUNT_NOT_APPROVED)
        }
        action(user)
    }

    private fun canReview(bookId: UUID, studentId: String?): Boolean =
        studentId != null && bookId in issuedBooksByStudent[studentId].orEmpty()

    private fun BookDetail.withStudentContext(studentId: String?): BookDetail {
        val bookId = summary.id
        return copy(
            isFavorite = studentId != null && bookId in favoritesByStudent[studentId].orEmpty(),
            canReview = archivedAt == null && canReview(bookId, studentId),
            myReview = studentId?.let { reviewsByBook[bookId]?.get(it) },
        )
    }

    private fun ratingOrder(direction: Comparator<Double>): Comparator<BookDetail> {
        val averages = reviewsByBook.mapValues { (_, reviews) ->
            val ratings = reviews.values
            if (ratings.isEmpty()) null else ratings.sumOf { it.rating.toLong() }.toDouble() / ratings.size
        }
        return compareBy<BookDetail, Double?>(nullsLast(direction)) { averages[it.summary.id] }
            .thenBy { it.summary.id.toString() }
    }

    private fun updateReviewSummary(book: BookDetail, myReview: BookReview?): ReviewWriteResult {
        val reviews = reviewsByBook[book.summary.id].orEmpty().values
        val count = reviews.size
        val average = if (count == 0) null else BigDecimal.valueOf(reviews.sumOf { it.rating.toLong() })
            .divide(BigDecimal.valueOf(count.toLong()), 1, RoundingMode.HALF_UP)
            .toDouble()
        booksById[book.summary.id] = book.copy(summary = book.summary.copy(averageRating = average, reviewCount = count))
        return ReviewWriteResult(myReview, average, count)
    }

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
