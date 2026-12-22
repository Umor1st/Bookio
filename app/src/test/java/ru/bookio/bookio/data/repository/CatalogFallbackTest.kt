package ru.bookio.bookio.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.UUID
import javax.net.ssl.SSLHandshakeException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import ru.bookio.bookio.data.local.CatalogCache
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.local.isCatalogFresh
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.configureBookioClient
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.*

class CatalogFallbackTest {
    @Test fun serverSurvivesCacheFailureAndColdStartupPublishesOnlyLocalMode() = runBlocking {
        Fixture().use { f ->
            assertNull(f.tokens.value?.catalog)
            assertTrue(f.auth.restoreSession() is RestoreSessionResult.Restored)
            assertNotNull(f.tokens.value?.catalog)
            f.cache.fail = true
            val online = f.books.books(QUERY, SERVER) as CatalogReadResult.Server
            assertEquals(listOf(SECOND, FIRST), online.value.items.map { it.id })

            f.response = { throw ConnectException("offline") }
            assertEquals(CatalogReadResult.NoSnapshot, f.books.books(QUERY, SERVER))

            f.cache.fail = false
            f.response = { json(PAGE) }
            assertEquals(online, f.books.books(QUERY, SERVER))
            f.response = { throw SocketTimeoutException("before headers") }
            val local = f.books.books(QUERY, SERVER) as CatalogReadResult.Snapshot
            assertEquals(NOW, local.loadedAt)
            assertEquals(online.value, local.value.page)
            assertNull(local.value.nextOffset)
            assertEquals(CatalogReadResult.NoSnapshot, f.books.books(QUERY.copy(search = "other"), SERVER))

            f.me = { throw SocketTimeoutException("before headers") }
            val restarted = f.newAuth()
            assertTrue(restarted.restoreSession() is RestoreSessionResult.RetryableFailure)
            assertNull(restarted.session.value)
            val startup = restarted.restoreCatalog() as CatalogStartupResult.LocalRead
            assertEquals(local, startup.firstPage)
            assertNull(restarted.session.value)
            assertEquals(local, f.newBooks(restarted).books(QUERY, LOCAL))

            val scope = checkNotNull(f.tokens.value?.catalog).scope
            f.clock.value += 23.hours
            f.cache.saveBooks(scope, QUERY, online.value, null, f.clock.now())
            f.clock.value += 1.hours
            assertEquals(CatalogReadResult.NoSnapshot, f.newBooks(restarted).books(QUERY, LOCAL))
            assertEquals(CatalogStartupResult.Online(RestoreSessionResult.RetryableFailure), f.newAuth().restoreCatalog())

            f.clock.value += 23.hours
            f.me = { json(USER) }
            assertTrue(f.newAuth().restoreSession() is RestoreSessionResult.Restored)
            f.cache.saveBooks(scope, QUERY, online.value, null, f.clock.now())
            f.clock.value += 2.hours
            assertEquals(CatalogStartupResult.Online(RestoreSessionResult.NoSession), f.newAuth().restoreCatalog())
        }
    }

    @Test fun preHeaderFailureDoesNotIncludeHttpTlsDecodingOrBodyFailure() = runBlocking {
        Fixture().use { f ->
            f.auth.restoreSession()
            f.books.books(QUERY, SERVER)
            for ((status, code, error) in listOf(
                Triple(HttpStatusCode.Forbidden, "FORBIDDEN", BookError.Forbidden),
                Triple(HttpStatusCode.NotFound, "BOOK_NOT_FOUND", BookError.BookNotFound),
                Triple(HttpStatusCode.TooManyRequests, "RATE_LIMITED", BookError.TemporaryFailure),
                Triple(HttpStatusCode.InternalServerError, "INTERNAL_ERROR", BookError.TemporaryFailure),
            )) {
                f.response = { apiError(status, code) }
                assertEquals(CatalogReadResult.Failure(error), f.books.books(QUERY, SERVER))
            }
            f.response = { throw SSLHandshakeException("bad certificate") }
            assertEquals(CatalogReadResult.Failure(BookError.TemporaryFailure), f.books.books(QUERY, SERVER))
            f.response = { json("not a JSON response") }
            assertEquals(CatalogReadResult.Failure(BookError.Unknown), f.books.books(QUERY, SERVER))
            f.response = {
                val body = ByteChannel()
                body.cancel(SocketTimeoutException("after headers"))
                respond(body, HttpStatusCode.OK, JSON_HEADERS)
            }
            assertEquals(CatalogReadResult.Failure(BookError.TemporaryFailure), f.books.books(QUERY, SERVER))
            val started = CompletableDeferred<Unit>()
            f.response = { started.complete(Unit); awaitCancellation() }
            val pending = async { f.books.books(QUERY, SERVER) }
            started.await()
            pending.cancelAndJoin()
            assertTrue(pending.isCancelled)
        }
    }

    @Test fun rejectionUnauthorizedAndMissingBookInvalidateCacheAccess() = runBlocking {
        Fixture().use { f ->
            f.auth.restoreSession()
            f.books.books(QUERY, SERVER)
            f.response = { apiError(HttpStatusCode.NotFound, "BOOK_NOT_FOUND") }
            assertEquals(CatalogReadResult.Failure(BookError.BookNotFound), f.books.book(FIRST, SERVER))
            assertEquals(FIRST, f.cache.invalidatedBook)
            f.response = { json(PAGE) }
            f.books.books(QUERY, SERVER)

            f.me = { throw ConnectException("refresh offline") }
            f.response = { apiError(HttpStatusCode.Forbidden, "ACCOUNT_NOT_APPROVED") }
            assertEquals(CatalogReadResult.Failure(BookError.AccountNotApproved), f.books.books(QUERY, SERVER))
            assertNull(f.tokens.value?.catalog)
            assertEquals(CatalogStartupResult.Online(RestoreSessionResult.RetryableFailure), f.newAuth().restoreCatalog())

            f.me = { json(USER.replace("ACTIVE", "PENDING")) }
            assertTrue(f.auth.restoreSession() is RestoreSessionResult.Restored)
            assertNull(f.tokens.value?.catalog)
            f.me = { json(USER.replace("ACTIVE", "REJECTED")) }
            assertTrue(f.auth.restoreSession() is RestoreSessionResult.Restored)
            assertNull(f.tokens.value?.catalog)
            f.response = { apiError(HttpStatusCode.Unauthorized, "INVALID_SESSION") }
            assertEquals(CatalogReadResult.Failure(BookError.InvalidSession), f.books.books(QUERY, SERVER))
            assertNull(f.auth.session.value)
            assertNull(f.tokens.value)
        }
    }

    @Test fun logoutAndAccountSwitchRejectLateResponsesEvenWhenCacheCleanupFails() = runBlocking {
        Fixture().use { f ->
            f.auth.restoreSession()
            f.books.books(QUERY, SERVER)
            val oldScope = f.tokens.value?.catalog?.scope
            val started = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            f.response = { started.complete(Unit); finished.await(); json(PAGE) }
            val pending = async { f.books.books(QUERY, SERVER) }
            started.await()
            f.cache.fail = true
            assertEquals(LogoutResult.SUCCESS, f.auth.logout())
            assertNull(f.tokens.value)
            assertEquals(AuthResult.Success::class, f.auth.login(LoginParams("other", "pw"))::class)
            assertNotEquals(oldScope, f.tokens.value?.catalog?.scope)
            f.cache.fail = false
            finished.complete(Unit)
            assertEquals(CatalogReadResult.Failure(BookError.TemporaryFailure), pending.await())
            f.response = { throw ConnectException("offline") }
            assertEquals(CatalogReadResult.NoSnapshot, f.books.books(QUERY, SERVER))
            assertEquals(DeleteOwnAccountResult.SUCCESS, f.auth.deleteOwnAccount("pw"))
            assertNull(f.auth.session.value)
            assertEquals(CatalogStartupResult.Online(RestoreSessionResult.NoSession), f.newAuth().restoreCatalog())
        }
    }

    @Test fun lostWriteInvalidatesSnapshotAndRejectsLateGet() = runBlocking {
        Fixture().use { f ->
            f.auth.restoreSession()
            f.books.books(QUERY, SERVER)
            val started = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            f.response = { started.complete(Unit); finished.await(); json(PAGE) }
            val pending = async { f.books.books(QUERY, SERVER) }
            started.await()
            assertEquals(BookResult.Failure(BookError.TemporaryFailure), f.books.archiveBook(FIRST))
            finished.complete(Unit)
            assertEquals(CatalogReadResult.Failure(BookError.TemporaryFailure), pending.await())
            f.response = { throw ConnectException("offline") }
            assertEquals(CatalogReadResult.NoSnapshot, f.books.books(QUERY, SERVER))
        }
    }

    private class Fixture : AutoCloseable {
        val clock = TestClock()
        val tokens = MemoryTokens()
        val cache = PageCache()
        var response: suspend MockRequestHandleScope.() -> HttpResponseData = { json(PAGE) }
        var me: suspend MockRequestHandleScope.() -> HttpResponseData = { json(USER) }
        private val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/auth/me" -> me()
                "/api/v1/auth/login" -> json("""{"accessToken":"${"b".repeat(43)}","tokenType":"Bearer",
                    "expiresAt":"$EXPIRES","user":$USER}""")
                "/api/v1/auth/logout", "/api/v1/auth/me/delete" -> respond("", HttpStatusCode.NoContent)
                "/api/v1/books", "/api/v1/books/$FIRST" -> when (request.method) {
                    HttpMethod.Get -> response()
                    HttpMethod.Delete -> throw SocketTimeoutException("lost response")
                    else -> error("Unexpected catalog method")
                }
                else -> error("Unexpected path")
            }
        }) { configureBookioClient() }

        val auth = newAuth()
        val books = newBooks(auth)
        fun newAuth() = DefaultAuthRepository(AuthRemoteDataSource(client, ORIGIN), tokens, clock, cache)
        fun newBooks(auth: DefaultAuthRepository) =
            DefaultBookRepository(BookRemoteDataSource(client, ORIGIN), ProtectedRequests(auth), cache)

        override fun close() = client.close()
    }

    private class TestClock(var value: Instant = NOW) : Clock {
        override fun now() = value
    }

    private class MemoryTokens : TokenStore {
        var value: StoredToken? = StoredToken("a".repeat(43), EXPIRES)
        override suspend fun read() = value
        override suspend fun write(token: StoredToken) { value = token }
        override suspend fun clear() { value = null }
    }

    private class PageCache : CatalogCache {
        private val pages = mutableMapOf<Pair<UUID, BookListQuery>, CatalogReadResult.Snapshot<CachedCatalogPage<BookSummary>>>()
        var fail = false
        var invalidatedBook: UUID? = null

        override suspend fun books(scope: UUID, query: BookListQuery, now: Instant) =
            pages[scope to query].also { check(!fail) }?.takeIf { it.loadedAt.isCatalogFresh(now) }

        override suspend fun saveBooks(
            scope: UUID, query: BookListQuery, page: CatalogPage<BookSummary>, sequence: String?, at: Instant,
        ) {
            check(!fail)
            pages[scope to query] = CatalogReadResult.Snapshot(CachedCatalogPage(page, null), at)
        }

        override suspend fun invalidate(bookId: UUID?, allPages: Boolean, genres: Boolean) {
            check(!fail)
            invalidatedBook = bookId
            pages.clear()
        }

        override suspend fun dropScope(scope: UUID) {
            check(!fail)
            pages.keys.removeAll { it.first == scope }
        }

        override suspend fun genres(scope: UUID, limit: Int, offset: Int, now: Instant) = null
        override suspend fun book(scope: UUID, id: UUID, now: Instant) = null
        override suspend fun booksSequence(scope: UUID, query: BookListQuery, now: Instant) = null
        override suspend fun genresSequence(scope: UUID, limit: Int, now: Instant) = null
        override suspend fun saveGenres(scope: UUID, page: CatalogPage<Genre>, sequence: String?, at: Instant) = Unit
        override suspend fun saveBook(scope: UUID, detail: BookDetail, at: Instant) = Unit
    }

    private companion object {
        const val ORIGIN = "https://catalog.example"
        val FIRST = UUID.fromString("20000000-0000-4000-8000-000000000001")
        val SECOND = UUID.fromString("20000000-0000-4000-8000-000000000002")
        val NOW = Instant.parse("2026-12-22T12:00:00Z")
        val EXPIRES = NOW + 48.hours
        val QUERY = BookListQuery()
        val SERVER = CatalogSource.SERVER_WITH_FALLBACK
        val LOCAL = CatalogSource.LOCAL_ONLY
        val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")
        const val USER = """{"id":"20000000-0000-4000-8000-000000000003","login":"student",
            "lastName":"Ivanov","firstName":"Ivan","middleName":null,"grade":8,"classLetter":"А",
            "role":"STUDENT","status":"ACTIVE"}"""

        val PAGE = """{"items":[${book(SECOND)},${book(FIRST)}],"total":2,"limit":20,"offset":0}"""

        fun book(id: UUID) = """{"id":"$id","title":"Title","authors":["Alice","Bob"],"genres":["Fiction"],
            "coverUrl":null,"averageRating":null,"reviewCount":0,"totalCopies":10,"reservedCopies":0,
            "borrowedCopies":0,"availableCopies":10,"acceptingReservations":true}"""

        fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
            respond(body, status, JSON_HEADERS)

        fun MockRequestHandleScope.apiError(status: HttpStatusCode, code: String) =
            json("""{"error":{"code":"$code"}}""", status)
    }
}
