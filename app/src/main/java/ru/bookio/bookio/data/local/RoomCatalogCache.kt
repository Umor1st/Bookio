package ru.bookio.bookio.data.local

import androidx.room.withTransaction
import java.util.UUID
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.bookio.bookio.data.remote.BookSummaryResponse
import ru.bookio.bookio.data.remote.GenreResponse
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.CachedBookDetail
import ru.bookio.bookio.domain.repository.CachedCatalogPage
import ru.bookio.bookio.domain.repository.CatalogReadResult

internal class RoomCatalogCache(
    private val db: CatalogDatabase,
    private val origin: String,
) : CatalogCache {
    private val dao = db.snapshots()

    override suspend fun books(scope: UUID, query: BookListQuery, now: Instant) =
        if (query.archived) null else readPage(
            scope, booksKey(query), query.offset, now, ::decodeBooks, BookSummary::id,
        )

    override suspend fun genres(scope: UUID, limit: Int, offset: Int, now: Instant) =
        readPage(scope, genresKey(limit), offset, now, ::decodeGenres, Genre::id)

    override suspend fun book(scope: UUID, id: UUID, now: Instant): CatalogReadResult.Snapshot<CachedBookDetail>? {
        val row = dao.rows(origin, scope.toString(), CARD, id.toString()).singleOrNull() ?: return null
        if (!row.loadedAt.isCatalogFresh(now) || row.itemIds != ids(listOf(id))) return null
        return decode {
            val value = Json.decodeFromString<CachedDetailPayload>(row.payload).toDomain()
            require(value.summary.id == id)
            CatalogReadResult.Snapshot(value, row.loadedAt)
        }
    }

    override suspend fun booksSequence(scope: UUID, query: BookListQuery, now: Instant) =
        if (query.archived) null else currentSequence(scope, booksKey(query), now)

    override suspend fun genresSequence(scope: UUID, limit: Int, now: Instant) =
        currentSequence(scope, genresKey(limit), now)

    override suspend fun saveBooks(
        scope: UUID,
        query: BookListQuery,
        page: CatalogPage<BookSummary>,
        sequence: String?,
        at: Instant,
    ) {
        if (query.archived || page.offset != query.offset || page.limit != query.limit) return
        savePage(scope, booksKey(query), page, sequence, at, page.items.map(BookSummary::id)) {
            Json.encodeToString(page.items.map(BookSummary::toPayload))
        }
    }

    override suspend fun saveGenres(scope: UUID, page: CatalogPage<Genre>, sequence: String?, at: Instant) {
        savePage(scope, genresKey(page.limit), page, sequence, at, page.items.map(Genre::id)) {
            Json.encodeToString(page.items.map { GenreResponse(it.id.toString(), it.name) })
        }
    }

    override suspend fun saveBook(scope: UUID, detail: BookDetail, at: Instant) {
        if (detail.archivedAt != null) return
        val id = detail.summary.id
        val payload = Json.encodeToString(CachedDetailPayload(
            detail.summary.toPayload(), detail.publisher, detail.publicationYear, detail.series,
            detail.description, detail.isbn, detail.createdAt, detail.updatedAt,
        ))
        if (payload.encodeToByteArray().size > MAX_PAYLOAD_BYTES) return
        db.withTransaction {
            dao.put(CatalogSnapshotRow(
                origin, scope.toString(), CARD, id.toString(), 0, 1, 1, "", at.toEpochMilliseconds(),
                ids(listOf(id)), payload,
            ))
            prune(at)
        }
    }

    override suspend fun invalidate(bookId: UUID?, allPages: Boolean, genres: Boolean) =
        dao.invalidate(origin, bookId?.toString(), allPages, genres)

    override suspend fun dropScope(scope: UUID) = dao.deleteScope(origin, scope.toString())

    private suspend fun currentSequence(scope: UUID, key: PageKey, now: Instant): String? =
        rows(scope, key).firstOrNull()
            ?.takeIf { it.pageOffset == 0 && it.valid(key, now) }
            ?.sequence

    private suspend fun <T> readPage(
        scope: UUID,
        key: PageKey,
        offset: Int,
        now: Instant,
        decodeItems: (String) -> List<T>,
        identify: (T) -> UUID,
    ): CatalogReadResult.Snapshot<CachedCatalogPage<T>>? {
        val rows = rows(scope, key)
        val first = rows.firstOrNull() ?: return null
        if (offset < 0 || key.limit <= 0 || offset % key.limit != 0) return null
        var expectedOffset = 0
        val seen = mutableSetOf<UUID>()
        for ((index, row) in rows.withIndex()) {
            val page = validatedItems(row, key, now, first.sequence, expectedOffset, seen, decodeItems, identify)
                ?: return null
            val nextOffset = nextOffset(row)
            if (row.pageOffset == offset) {
                val next = rows.getOrNull(index + 1)
                val usableNext = nextOffset?.takeIf {
                    next != null && validatedItems(next, key, now, first.sequence, it, seen, decodeItems, identify) != null
                }
                return CatalogReadResult.Snapshot(
                    CachedCatalogPage(CatalogPage(page, row.total, row.pageLimit, row.pageOffset), usableNext),
                    row.loadedAt,
                )
            }
            expectedOffset = nextOffset ?: return null
        }
        return null
    }

    private fun <T> validatedItems(
        row: CatalogSnapshotRow,
        key: PageKey,
        now: Instant,
        sequence: String,
        expectedOffset: Int,
        seen: MutableSet<UUID>,
        decodeItems: (String) -> List<T>,
        identify: (T) -> UUID,
    ): List<T>? {
        if (!row.valid(key, now) || row.sequence != sequence || row.pageOffset != expectedOffset) return null
        return decode {
            val items = decodeItems(row.payload)
            val itemIds = items.map(identify)
            require(items.size == expectedSize(row.total, row.pageLimit, row.pageOffset))
            require(row.itemIds == ids(itemIds) && itemIds.all(seen::add))
            items
        }
    }

    private suspend fun savePage(
        scope: UUID,
        key: PageKey,
        page: CatalogPage<*>,
        sequence: String?,
        at: Instant,
        itemIds: List<UUID>,
        encode: () -> String,
    ) {
        if (page.limit <= 0 || page.offset < 0 || page.total < 0 || page.offset % page.limit != 0) return
        if (page.items.size != expectedSize(page.total, page.limit, page.offset)) return
        if (itemIds.toSet().size != page.items.size) return
        val payload = encode()
        if (payload.encodeToByteArray().size > MAX_PAYLOAD_BYTES) return
        val serializedScope = scope.toString()
        db.withTransaction {
            val group = if (page.offset == 0) {
                UUID.randomUUID().toString()
            } else {
                if (sequence == null) return@withTransaction
                val prefix = rows(scope, key).takeWhile { it.pageOffset < page.offset }
                if (!isContinuous(prefix, key, sequence, page.offset, at)) return@withTransaction
                sequence
            }
            dao.deleteFrom(origin, serializedScope, key.kind, key.filters, page.offset)
            dao.put(CatalogSnapshotRow(
                origin, serializedScope, key.kind, key.filters, page.offset, page.limit, page.total,
                group, at.toEpochMilliseconds(), ids(itemIds), payload,
            ))
            prune(at)
        }
    }

    private fun isContinuous(
        prefix: List<CatalogSnapshotRow>,
        key: PageKey,
        sequence: String,
        offset: Int,
        now: Instant,
    ): Boolean {
        var next = 0
        for (row in prefix) {
            if (!row.valid(key, now) || row.sequence != sequence || row.pageOffset != next) return false
            next = nextOffset(row) ?: return false
        }
        return next == offset
    }

    private suspend fun rows(scope: UUID, key: PageKey) =
        dao.rows(origin, scope.toString(), key.kind, key.filters)

    private suspend fun prune(now: Instant) {
        dao.deleteExpired((now - catalogMaxAge).toEpochMilliseconds(), now.toEpochMilliseconds())
        dao.trim(MAX_ROWS)
    }

    private data class PageKey(val kind: String, val filters: String, val limit: Int)

    @Serializable
    private data class BooksKey(
        val search: String?,
        val author: String?,
        val publisher: String?,
        val year: Int?,
        val genres: List<String>,
        val sort: String,
        val archived: Boolean,
        val limit: Int,
    )

    private fun booksKey(query: BookListQuery) = PageKey(
        "books",
        Json.encodeToString(BooksKey(
            query.search, query.author, query.publisher, query.year,
            query.genreIds.map(UUID::toString).sorted(), query.sort.name, query.archived, query.limit,
        )),
        query.limit,
    )

    private fun genresKey(limit: Int) = PageKey("genres", limit.toString(), limit)

    private fun CatalogSnapshotRow.valid(key: PageKey, now: Instant) =
        loadedAt.isCatalogFresh(now) && pageLimit == key.limit && pageLimit > 0 && total >= 0 &&
            pageOffset >= 0 && sequence.isNotEmpty()

    private val CatalogSnapshotRow.loadedAt get() = Instant.fromEpochMilliseconds(loadedAtMillis)

    private fun nextOffset(row: CatalogSnapshotRow): Int? =
        (row.pageOffset.toLong() + row.pageLimit).takeIf { it < row.total }?.toInt()

    private fun expectedSize(total: Int, limit: Int, offset: Int) =
        (total - offset).coerceIn(0, limit)

    private fun decodeBooks(value: String) = Json.decodeFromString<List<BookSummaryResponse>>(value).map { it.toDomain() }
    private fun decodeGenres(value: String) = Json.decodeFromString<List<GenreResponse>>(value).map { it.toDomain() }

    private inline fun <T> decode(action: () -> T): T? = try {
        action()
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun ids(values: List<UUID>) = values.joinToString("|", prefix = "|", postfix = "|")

    private companion object {
        const val CARD = "card"
        const val MAX_ROWS = 96
        const val MAX_PAYLOAD_BYTES = 128 * 1024
    }
}

private fun BookSummary.toPayload() = BookSummaryResponse(
    id.toString(), title, authors, genres, coverUrl, averageRating, reviewCount,
    stock.totalCopies, stock.reservedCopies, stock.borrowedCopies, stock.availableCopies, acceptingReservations,
)

@Serializable
private data class CachedDetailPayload(
    val summary: BookSummaryResponse,
    val publisher: String,
    val publicationYear: Int,
    val series: String?,
    val description: String?,
    val isbn: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    fun toDomain() = CachedBookDetail(
        summary.toDomain(), publisher, publicationYear, series, description, isbn, createdAt, updatedAt,
    )
}
