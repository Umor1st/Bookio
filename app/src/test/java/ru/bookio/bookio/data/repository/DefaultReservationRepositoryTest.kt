package ru.bookio.bookio.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.data.remote.configureBookioClient
import ru.bookio.bookio.di.ReservationDependencies
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.Reservation
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.RestoreSessionResult

class DefaultReservationRepositoryTest {
    @Test fun createSendsOnlyBookAndNumericDuration() = runBlocking {
        withReservations({ request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(PATH, request.url.encodedPath)
            assertEquals(emptySet<String>(), request.url.parameters.names())
            assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
            assertEquals(
                Json.parseToJsonElement("""{"bookId":"$BOOK_ID","requestedDurationDays":28}"""),
                Json.parseToJsonElement(request.body.toByteArray().decodeToString()),
            )
            json(studentReservation(), HttpStatusCode.Created)
        }) { reservations, _ ->
            assertEquals(ReservationResult.Success(StudentReservation(PROCESSING)), reservations.createReservation(CREATE))
        }
    }

    @Test fun studentListsAndReadsArchivedBookFromReservationPayload() = runBlocking {
        val requests = ArrayDeque(listOf("$PATH/my", "$PATH/my", "$PATH/$ID"))
        withReservations({ request ->
            assertEquals(HttpMethod.Get, request.method)
            val path = requests.removeFirst()
            assertEquals(path, request.url.encodedPath)
            when (requests.size) {
                2 -> {
                    assertEquals("group=active&limit=20&offset=0", request.url.toString().substringAfter('?'))
                    json(page(studentReservation()))
                }
                1 -> {
                    assertEquals("group=completed&limit=7&offset=3", request.url.toString().substringAfter('?'))
                    json(page(studentReservation(history = true)))
                }
                else -> json(studentReservation(history = true))
            }
        }) { reservations, _ ->
            assertTrue(reservations.listMyReservations() is ReservationResult.Success)
            val history = StudentReservation(COMPLETED, isFavorite = true, hasMyReview = true)
            val page = (reservations.listMyReservations(
                MyReservationsQuery(ReservationGroup.COMPLETED, limit = 7, offset = 3),
            ) as ReservationResult.Success).value
            assertEquals(listOf(history), page.items)
            assertEquals(41, page.total)
            assertEquals(9, page.limit)
            assertEquals(4, page.offset)
            assertEquals(ReservationResult.Success(history), reservations.getReservation(ID))
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun librarianListsWithOptionalStatusAndReadsStudentDetails() = runBlocking {
        val queries = ArrayDeque(listOf("status=COMPLETED&limit=12&offset=5", "limit=20&offset=0"))
        withReservations({ request ->
            assertEquals(HttpMethod.Get, request.method)
            if (queries.isNotEmpty()) {
                assertEquals(PATH, request.url.encodedPath)
                assertEquals(queries.removeFirst(), request.url.toString().substringAfter('?'))
                json(page(librarianReservation()))
            } else {
                assertEquals("$PATH/$ID", request.url.encodedPath)
                json(librarianReservation())
            }
        }, user = LIBRARIAN) { reservations, _ ->
            val expected = LibrarianReservation(COMPLETED, StudentBrief(STUDENT_ID, "Иванов", "Иван", null, 8, "Б"))
            val page = (reservations.listReservations(
                LibrarianReservationsQuery(ReservationStatus.COMPLETED, limit = 12, offset = 5),
            ) as ReservationResult.Success).value
            assertEquals(listOf(expected), page.items)
            assertEquals(41, page.total)
            assertTrue(reservations.listReservations() is ReservationResult.Success)
            assertEquals(ReservationResult.Success(expected), reservations.getReservation(ID))
        }
    }

    @Test fun createPreservesBusinessConflicts() = runBlocking {
        val conflicts = listOf(
            ReservationError.NO_AVAILABLE_COPIES,
            ReservationError.ACTIVE_RESERVATION_EXISTS,
            ReservationError.OVERDUE_BLOCK,
            ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS,
        )
        for (error in conflicts) {
            withReservations({ apiError(HttpStatusCode.Conflict, error.name) }) { reservations, _ ->
                assertEquals(ReservationResult.Failure(error), reservations.createReservation(CREATE))
            }
        }
    }

    @Test fun disconnectedCreateIsSentOnceAndCanBeFollowedByReadingServerState() = runBlocking {
        val requests = mutableListOf<HttpMethod>()
        withReservations({ request ->
            requests += request.method
            when (request.method) {
                HttpMethod.Post -> throw IOException("Connection lost after sending")
                HttpMethod.Get -> {
                    assertEquals("$PATH/my", request.url.encodedPath)
                    json(page(studentReservation()))
                }
                else -> error("Unexpected request")
            }
        }) { reservations, _ ->
            assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), reservations.createReservation(CREATE))
            assertEquals(listOf(HttpMethod.Post), requests)
            val page = (reservations.listMyReservations() as ReservationResult.Success).value
            assertEquals(PROCESSING, page.items.single().reservation)
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
        }
    }

    @Test fun invalidCreatedResponseAlsoRequiresReadingBeforeRetry() = runBlocking {
        var requests = 0
        withReservations({
            requests++
            json("{}", HttpStatusCode.Created)
        }) { reservations, _ ->
            assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), reservations.createReservation(CREATE))
            assertEquals(1, requests)
        }
    }

    @Test fun readingMapsNotFoundAndUsesProtectedSessionHandling() = runBlocking {
        val responses = ArrayDeque(listOf("RESERVATION_NOT_FOUND", "ACCOUNT_NOT_APPROVED", "INVALID_SESSION"))
        var profileReads = 0
        withReservations({ request ->
            if (request.url.encodedPath == "/api/v1/auth/me") {
                profileReads++
                json(STUDENT.replace("ACTIVE", "PENDING"))
            } else {
                assertEquals("$PATH/$ID", request.url.encodedPath)
                val code = responses.removeFirst()
                val status = when (code) {
                    "RESERVATION_NOT_FOUND" -> HttpStatusCode.NotFound
                    "ACCOUNT_NOT_APPROVED" -> HttpStatusCode.Forbidden
                    else -> HttpStatusCode.Unauthorized
                }
                apiError(status, code)
            }
        }) { reservations, auth ->
            assertEquals(ReservationResult.Failure(ReservationError.RESERVATION_NOT_FOUND), reservations.getReservation(ID))
            assertEquals(ReservationResult.Failure(ReservationError.ACCOUNT_NOT_APPROVED), reservations.getReservation(ID))
            assertEquals(1, profileReads)
            assertEquals(AccountStatus.PENDING, auth.currentSession()?.user?.status)
            assertEquals(ReservationResult.Failure(ReservationError.INVALID_SESSION), reservations.getReservation(ID))
            assertNull(auth.currentSession())
            assertEquals(ReservationResult.Failure(ReservationError.INVALID_SESSION), reservations.getReservation(ID))
        }
    }

    private suspend fun withReservations(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        user: String = STUDENT,
        test: suspend (ReservationDependencies, DefaultAuthRepository) -> Unit,
    ) {
        val tokens = object : TokenStore {
            var value: StoredToken? = StoredToken(TOKEN, Instant.parse("2026-12-29T12:00:00Z"))
            override suspend fun read() = value
            override suspend fun write(token: StoredToken) { value = token }
            override suspend fun clear() { value = null }
        }
        var restoring = true
        val engine = MockEngine { request ->
            assertEquals("Bearer $TOKEN", request.headers[HttpHeaders.Authorization])
            if (restoring) {
                restoring = false
                assertEquals("/api/v1/auth/me", request.url.encodedPath)
                json(user)
            } else handler(request)
        }
        HttpClient(engine) { configureBookioClient() }.use { client ->
            val auth = DefaultAuthRepository(AuthRemoteDataSource(client, ORIGIN), tokens, object : Clock {
                override fun now() = CREATED_AT
            })
            assertTrue(auth.restoreSession() is RestoreSessionResult.Restored)
            val repository = DefaultReservationRepository(ReservationRemoteDataSource(client, ORIGIN), ProtectedRequests(auth))
            test(ReservationDependencies(repository, repository), auth)
        }
    }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.apiError(status: HttpStatusCode, code: String) =
        json("""{"error":{"code":"$code","message":"Error"}}""", status)

    private fun page(item: String) = """{"items":[$item],"total":41,"limit":9,"offset":4}"""

    private fun studentReservation(history: Boolean = false) =
        """{ ${reservationFields(history)}, "isFavorite":$history, "hasMyReview":$history }"""

    private fun librarianReservation() =
        """{ ${reservationFields(history = true)}, "student":{
            "id":"$STUDENT_ID","lastName":"Иванов","firstName":"Иван","middleName":null,"grade":8,"classLetter":"Б"
        } }"""

    private fun reservationFields(history: Boolean): String {
        val reservation = if (history) COMPLETED else PROCESSING
        return """
            "id":"$ID","bookId":"$BOOK_ID","status":"${reservation.status}","requestedDurationDays":28,
            "createdAt":"$CREATED_AT","approvedDurationDays":${reservation.approvedDurationDays?.days},
            "approvedAt":${jsonString(reservation.approvedAt)},"pickupDeadlineAt":${jsonString(reservation.pickupDeadlineAt)},
            "issuedAt":${jsonString(reservation.issuedAt)},"dueAt":${jsonString(reservation.dueAt)},
            "closedAt":${jsonString(reservation.closedAt)},"closeReason":${jsonString(reservation.closeReason)},
            "rejectionReason":null,"book":{"id":"$BOOK_ID","title":"Title","authors":["Alice","Bob"],
            "coverUrl":${jsonString(reservation.book.coverUrl)},"archived":$history}
        """.trimIndent()
    }

    private fun jsonString(value: Any?) = value?.let { "\"$it\"" } ?: "null"

    private companion object {
        const val ORIGIN = "https://test.invalid"
        const val PATH = "/api/v1/reservations"
        val TOKEN = "a".repeat(43)
        val ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000001")
        val BOOK_ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000002")
        val STUDENT_ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000003")
        val CREATED_AT = Instant.parse("2026-12-01T10:00:00Z")
        val CREATE = CreateReservationParams(BOOK_ID, LoanDuration.DAYS_28)
        val PROCESSING = Reservation(
            ID, BookForReservation(BOOK_ID, "Title", listOf("Alice", "Bob"), null, false),
            ReservationStatus.PROCESSING, LoanDuration.DAYS_28, CREATED_AT,
        )
        val COMPLETED = PROCESSING.copy(
            book = PROCESSING.book.copy(archived = true, coverUrl = "$ORIGIN/media/covers/book.webp"),
            status = ReservationStatus.COMPLETED,
            approvedDurationDays = LoanDuration.DAYS_14,
            approvedAt = Instant.parse("2026-12-01T11:00:00Z"),
            pickupDeadlineAt = Instant.parse("2026-12-04T11:00:00Z"),
            issuedAt = Instant.parse("2026-12-02T11:00:00Z"),
            dueAt = Instant.parse("2026-12-16T11:00:00Z"),
            closedAt = Instant.parse("2026-12-05T11:00:00Z"),
            closeReason = CloseReason.RETURNED,
        )
        val STUDENT = """{"id":"$STUDENT_ID","login":"student","lastName":"Иванов","firstName":"Иван",
            "middleName":null,"grade":8,"classLetter":"Б","role":"STUDENT","status":"ACTIVE"}"""
        const val LIBRARIAN = """{"id":"20000000-0000-4000-8000-000000000004","login":"librarian","lastName":"Petrova",
            "firstName":"Anna","middleName":null,"grade":null,"classLetter":null,"role":"LIBRARIAN","status":"ACTIVE"}"""
    }
}
