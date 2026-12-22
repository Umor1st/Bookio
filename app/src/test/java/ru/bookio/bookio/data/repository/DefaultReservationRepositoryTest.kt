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
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.data.remote.configureBookioClient
import ru.bookio.bookio.data.remote.createBookioHttpClient
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.DeletedStudentBrief
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.Reservation
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.RejectReservationParams
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.RejectReservation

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
        }) { repository, _ ->
            assertEquals(ReservationResult.Success(StudentReservation(PROCESSING)), CreateReservation(repository)(CREATE))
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
        }) { repository, _ ->
            assertTrue(ListMyReservations(repository)() is ReservationResult.Success)
            val history = StudentReservation(COMPLETED, isFavorite = true, hasMyReview = true)
            val page = (ListMyReservations(repository)(
                MyReservationsQuery(ReservationGroup.COMPLETED, limit = 7, offset = 3),
            ) as ReservationResult.Success).value
            assertEquals(listOf(history), page.items)
            assertEquals(41, page.total)
            assertEquals(9, page.limit)
            assertEquals(4, page.offset)
            assertEquals(ReservationResult.Success(history), GetReservation(repository)(ID))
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
        }, user = LIBRARIAN) { repository, _ ->
            val expected = LibrarianReservation(COMPLETED, StudentBrief(STUDENT_ID, "Иванов", "Иван", null, 8, "Б"))
            val page = (ListReservations(repository)(
                LibrarianReservationsQuery(ReservationStatus.COMPLETED, limit = 12, offset = 5),
            ) as ReservationResult.Success).value
            assertEquals(listOf(expected), page.items)
            assertEquals(41, page.total)
            assertTrue(ListReservations(repository)() is ReservationResult.Success)
            assertEquals(ReservationResult.Success(expected), GetReservation(repository)(ID))
        }
    }

    @Test fun librarianHistoryAndDetailsAnonymizeDeletedStudents() = runBlocking {
        val deletedStudentFields = """"id":"$STUDENT_ID","deleted":true"""
        val history = """{ ${reservationFields(REJECTED)}, "student":{$deletedStudentFields} }"""
        val details = """{ ${reservationFields(REJECTED.copy(rejectionReason = "Личные данные"))},
            "student":{$deletedStudentFields,"firstName":"Иван","lastName":"Иванов"} }"""
        withReservations({ request ->
            when (request.url.encodedPath) {
                PATH -> json(page(history))
                "$PATH/$ID" -> json(details)
                else -> error("Unexpected request")
            }
        }, user = LIBRARIAN) { repository, _ ->
            val expected = LibrarianReservation(REJECTED.copy(rejectionReason = null), DeletedStudentBrief(STUDENT_ID))
            val result = ListReservations(repository)(LibrarianReservationsQuery(ReservationStatus.REJECTED))
            assertEquals(listOf(expected), (result as ReservationResult.Success).value.items)
            assertEquals(ReservationResult.Success(expected), GetReservation(repository)(ID))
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
            withReservations({ apiError(HttpStatusCode.Conflict, error.name) }) { repository, _ ->
                assertEquals(ReservationResult.Failure(error), CreateReservation(repository)(CREATE))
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
        }) { repository, _ ->
            assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), CreateReservation(repository)(CREATE))
            assertEquals(listOf(HttpMethod.Post), requests)
            val page = (ListMyReservations(repository)() as ReservationResult.Success).value
            assertEquals(PROCESSING, page.items.single().reservation)
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
        }
    }

    @Test fun invalidCreatedResponseAlsoRequiresReadingBeforeRetry() = runBlocking {
        var requests = 0
        withReservations({
            requests++
            json("{}", HttpStatusCode.Created)
        }) { repository, _ ->
            assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), CreateReservation(repository)(CREATE))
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
        }) { repository, auth ->
            assertEquals(ReservationResult.Failure(ReservationError.RESERVATION_NOT_FOUND), GetReservation(repository)(ID))
            assertEquals(ReservationResult.Failure(ReservationError.ACCOUNT_NOT_APPROVED), GetReservation(repository)(ID))
            assertEquals(1, profileReads)
            assertEquals(AccountStatus.PENDING, auth.currentSession()?.user?.status)
            assertEquals(ReservationResult.Failure(ReservationError.INVALID_SESSION), GetReservation(repository)(ID))
            assertNull(auth.currentSession())
            assertEquals(ReservationResult.Failure(ReservationError.INVALID_SESSION), GetReservation(repository)(ID))
        }
    }

    @Test fun approveSendsApprovedDurationAndReadsServerDates() = runBlocking {
        withReservations({ request ->
            assertDecisionRequest(request, "approve", """{"approvedDurationDays":14}""")
            json(librarianReservation(APPROVED))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Success(LibrarianReservation(APPROVED, STUDENT_BRIEF)),
                ApproveReservation(repository)(ApproveReservationParams(ID, LoanDuration.DAYS_14)),
            )
        }
    }

    @Test fun rejectOmitsBodyWithoutReasonAndReadsServerExplanation() = runBlocking {
        val requests = ArrayDeque(listOf(null, "  Нет свободного экземпляра  "))
        withReservations({ request ->
            val reason = requests.removeFirst()
            assertDecisionRequest(request, "reject", reason?.let { """{"reason":"$it"}""" })
            json(librarianReservation(REJECTED.copy(rejectionReason = reason?.trim())))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Success(LibrarianReservation(REJECTED, STUDENT_BRIEF)),
                RejectReservation(repository)(RejectReservationParams(ID)),
            )
            assertEquals(
                ReservationResult.Success(LibrarianReservation(
                    REJECTED.copy(rejectionReason = "Нет свободного экземпляра"), STUDENT_BRIEF,
                )),
                RejectReservation(repository)(RejectReservationParams(ID, "  Нет свободного экземпляра  ")),
            )
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun cancelSendsNoBodyAndReadsTheResponseForEachRole() = runBlocking {
        val cancelled = APPROVED.copy(status = ReservationStatus.COMPLETED, closedAt = COMPLETED.closedAt)
        val studentCancellation = cancelled.copy(closeReason = CloseReason.CANCELLED_BY_STUDENT)
        withReservations({ request ->
            assertDecisionRequest(request, "cancel")
            json(studentReservation(studentCancellation, isFavorite = true, hasMyReview = false))
        }) { repository, _ ->
            assertEquals(
                ReservationResult.Success(StudentReservation(studentCancellation, isFavorite = true, hasMyReview = false)),
                CancelReservation(repository)(ID),
            )
        }
        val librarianCancellation = cancelled.copy(closeReason = CloseReason.CANCELLED_BY_LIBRARIAN)
        withReservations({ request ->
            assertDecisionRequest(request, "cancel")
            json(librarianReservation(librarianCancellation))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Success(LibrarianReservation(librarianCancellation, STUDENT_BRIEF)),
                CancelReservation(repository)(ID),
            )
        }
    }

    @Test fun decisionErrorsAreTypedAndAllowAnExplicitReadWithoutRetryingThePost() = runBlocking {
        val errors = mapOf(
            ReservationError.PICKUP_EXPIRED to HttpStatusCode.Conflict,
            ReservationError.INVALID_RESERVATION_STATE to HttpStatusCode.Conflict,
            ReservationError.RESERVATION_NOT_FOUND to HttpStatusCode.NotFound,
        )
        val expired = APPROVED.copy(
            status = ReservationStatus.COMPLETED,
            closedAt = APPROVED.pickupDeadlineAt,
            closeReason = CloseReason.PICKUP_EXPIRED,
        )
        for ((error, status) in errors) {
            val requests = mutableListOf<HttpMethod>()
            withReservations({ request ->
                requests += request.method
                if (request.method == HttpMethod.Post) {
                    assertDecisionRequest(request, "cancel")
                    apiError(status, error.name)
                } else {
                    assertEquals("$PATH/$ID", request.url.encodedPath)
                    when (error) {
                        ReservationError.PICKUP_EXPIRED ->
                            json(studentReservation(expired, isFavorite = false, hasMyReview = false))
                        ReservationError.RESERVATION_NOT_FOUND -> apiError(status, error.name)
                        else -> json(studentReservation(history = true))
                    }
                }
            }) { repository, _ ->
                assertEquals(ReservationResult.Failure(error), CancelReservation(repository)(ID))
                assertEquals(listOf(HttpMethod.Post), requests)
                val expected = when (error) {
                    ReservationError.PICKUP_EXPIRED -> ReservationResult.Success(StudentReservation(expired))
                    ReservationError.RESERVATION_NOT_FOUND -> ReservationResult.Failure(error)
                    else -> ReservationResult.Success(
                        StudentReservation(COMPLETED, isFavorite = true, hasMyReview = true),
                    )
                }
                assertEquals(expected, GetReservation(repository)(ID))
                assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
            }
        }
    }

    @Test fun lostDecisionResponseRequiresAnExplicitReadWithoutRetryingThePost() = runBlocking {
        val requests = mutableListOf<HttpMethod>()
        withReservations({ request ->
            requests += request.method
            if (request.method == HttpMethod.Post) {
                assertDecisionRequest(request, "approve", """{"approvedDurationDays":14}""")
                throw IOException("Connection lost after sending")
            }
            assertEquals("$PATH/$ID", request.url.encodedPath)
            json(librarianReservation(APPROVED))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE),
                ApproveReservation(repository)(ApproveReservationParams(ID, LoanDuration.DAYS_14)),
            )
            assertEquals(listOf(HttpMethod.Post), requests)
            assertEquals(
                ReservationResult.Success(LibrarianReservation(APPROVED, STUDENT_BRIEF)),
                GetReservation(repository)(ID),
            )
            assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
        }
    }

    @Test fun cancelWithResponseForWrongRoleIsAnUnconfirmedMutation() = runBlocking {
        withReservations({ request ->
            assertDecisionRequest(request, "cancel")
            json(librarianReservation())
        }) { repository, _ ->
            assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), CancelReservation(repository)(ID))
        }
    }

    @Test fun issueSendsNoBodyAndReturnsServerStatusAndDates() = runBlocking {
        withReservations({ request ->
            assertDecisionRequest(request, "issue")
            json(librarianReservation(ISSUED))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Success(LibrarianReservation(ISSUED, STUDENT_BRIEF)),
                IssueReservation(repository)(ID),
            )
        }
    }

    @Test fun completeSendsNoBodyAndReturnsServerCloseDateAndReason() = runBlocking {
        withReservations({ request ->
            assertDecisionRequest(request, "complete")
            json(librarianReservation(RETURNED))
        }, user = LIBRARIAN) { repository, _ ->
            assertEquals(
                ReservationResult.Success(LibrarianReservation(RETURNED, STUDENT_BRIEF)),
                CompleteReservation(repository)(ID),
            )
        }
    }

    @Test fun circulationConflictsAllowReadingUpdatedReservation() = runBlocking {
        val expired = APPROVED.copy(
            status = ReservationStatus.COMPLETED,
            closedAt = APPROVED.pickupDeadlineAt,
            closeReason = CloseReason.PICKUP_EXPIRED,
        )
        for (error in listOf(ReservationError.PICKUP_EXPIRED, ReservationError.INVALID_RESERVATION_STATE)) {
            val isExpired = error == ReservationError.PICKUP_EXPIRED
            val action = if (isExpired) "issue" else "complete"
            val updated = if (isExpired) expired else RETURNED
            val requests = mutableListOf<HttpMethod>()
            withReservations({ request ->
                requests += request.method
                if (request.method == HttpMethod.Post) {
                    assertDecisionRequest(request, action)
                    apiError(HttpStatusCode.Conflict, error.name)
                } else {
                    assertEquals("$PATH/$ID", request.url.encodedPath)
                    json(librarianReservation(updated))
                }
            }, user = LIBRARIAN) { repository, _ ->
                val result = if (isExpired) IssueReservation(repository)(ID) else CompleteReservation(repository)(ID)
                assertEquals(ReservationResult.Failure(error), result)
                assertEquals(listOf(HttpMethod.Post), requests)
                assertEquals(
                    ReservationResult.Success(LibrarianReservation(updated, STUDENT_BRIEF)),
                    GetReservation(repository)(ID),
                )
                assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
            }
        }
    }

    @Test fun disconnectedCirculationPostsRequireAnExplicitRead() = runBlocking {
        for ((action, updated) in mapOf("issue" to ISSUED, "complete" to RETURNED)) {
            val requests = mutableListOf<HttpMethod>()
            withReservations({ request ->
                requests += request.method
                if (request.method == HttpMethod.Post) {
                    assertDecisionRequest(request, action)
                    throw IOException("Connection lost after sending")
                }
                assertEquals("$PATH/$ID", request.url.encodedPath)
                json(librarianReservation(updated))
            }, user = LIBRARIAN) { repository, _ ->
                val result = if (action == "issue") IssueReservation(repository)(ID) else CompleteReservation(repository)(ID)
                assertEquals(ReservationResult.Failure(ReservationError.TEMPORARY_FAILURE), result)
                assertEquals(listOf(HttpMethod.Post), requests)
                assertEquals(
                    ReservationResult.Success(LibrarianReservation(updated, STUDENT_BRIEF)),
                    GetReservation(repository)(ID),
                )
                assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests)
            }
        }
    }

    @Test fun realHttpClientDoesNotReplayBodylessCirculationPostsOnRetryAfterZero() = runBlocking {
        val requests = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { server ->
            val recordedRequests = async(Dispatchers.IO) { serveRetryAfterResponses(server) }
            createBookioHttpClient().use { client ->
                val remote = ReservationRemoteDataSource(client, "http://127.0.0.1:${server.localPort}")
                val issueFailure = runCatching { remote.issue(TOKEN, ID) }.exceptionOrNull() as RemoteApiFailure
                val completeFailure = runCatching { remote.complete(TOKEN, ID) }.exceptionOrNull() as RemoteApiFailure
                assertEquals(503, issueFailure.httpStatus)
                assertEquals(503, completeFailure.httpStatus)
            }
            server.close()
            recordedRequests.await()
        }
        assertEquals(listOf("POST $PATH/$ID/issue HTTP/1.1", "POST $PATH/$ID/complete HTTP/1.1"), requests)
    }

    private fun serveRetryAfterResponses(server: ServerSocket): List<String> {
        val requests = mutableListOf<String>()
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (failure: SocketException) {
                if (server.isClosed) break
                throw failure
            }
            socket.use {
                it.soTimeout = 5_000
                val input = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                requests += checkNotNull(input.readLine())
                while (true) {
                    if (input.readLine().isNullOrEmpty()) break
                }
                val response = "HTTP/1.1 503 Service Unavailable\r\n" +
                    "Retry-After: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                it.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
            }
        }
        return requests
    }

    private suspend fun assertDecisionRequest(request: HttpRequestData, action: String, body: String? = null) {
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("$PATH/$ID/$action", request.url.encodedPath)
        assertEquals(emptySet<String>(), request.url.parameters.names())
        val actual = request.body.toByteArray().decodeToString()
        if (body == null) {
            assertNull(request.body.contentType)
            assertNull(request.headers[HttpHeaders.ContentType])
            assertEquals("", actual)
        } else {
            assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
            assertEquals(Json.parseToJsonElement(body), Json.parseToJsonElement(actual))
        }
    }

    private suspend fun withReservations(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        user: String = STUDENT,
        test: suspend (DefaultReservationRepository, DefaultAuthRepository) -> Unit,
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
            test(repository, auth)
        }
    }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.apiError(status: HttpStatusCode, code: String) =
        json("""{"error":{"code":"$code","message":"Error"}}""", status)

    private fun page(item: String) = """{"items":[$item],"total":41,"limit":9,"offset":4}"""

    private fun studentReservation(history: Boolean = false) =
        studentReservation(if (history) COMPLETED else PROCESSING, history, history)

    private fun studentReservation(reservation: Reservation, isFavorite: Boolean, hasMyReview: Boolean) =
        """{ ${reservationFields(reservation)}, "isFavorite":$isFavorite, "hasMyReview":$hasMyReview }"""

    private fun librarianReservation(reservation: Reservation = COMPLETED) =
        """{ ${reservationFields(reservation)}, "student":{
            "id":"$STUDENT_ID","lastName":"Иванов","firstName":"Иван","middleName":null,"grade":8,"classLetter":"Б"
        } }"""

    private fun reservationFields(reservation: Reservation): String {
        return """
            "id":"$ID","bookId":"$BOOK_ID","status":"${reservation.status}","requestedDurationDays":28,
            "createdAt":"$CREATED_AT","approvedDurationDays":${reservation.approvedDurationDays?.days},
            "approvedAt":${jsonString(reservation.approvedAt)},"pickupDeadlineAt":${jsonString(reservation.pickupDeadlineAt)},
            "issuedAt":${jsonString(reservation.issuedAt)},"dueAt":${jsonString(reservation.dueAt)},
            "closedAt":${jsonString(reservation.closedAt)},"closeReason":${jsonString(reservation.closeReason)},
            "rejectionReason":${jsonString(reservation.rejectionReason)},
            "book":{"id":"$BOOK_ID","title":"Title","authors":["Alice","Bob"],
            "coverUrl":${jsonString(reservation.book.coverUrl)},"archived":${reservation.book.archived}}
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
        val STUDENT_BRIEF = StudentBrief(STUDENT_ID, "Иванов", "Иван", null, 8, "Б")
        val CREATED_AT = Instant.parse("2026-12-01T10:00:00Z")
        val CREATE = CreateReservationParams(BOOK_ID, LoanDuration.DAYS_28)
        val PROCESSING = Reservation(
            ID, BookForReservation(BOOK_ID, "Title", listOf("Alice", "Bob"), null, archived = false),
            ReservationStatus.PROCESSING, LoanDuration.DAYS_28, CREATED_AT,
        )
        val APPROVED = PROCESSING.copy(
            status = ReservationStatus.APPROVED,
            approvedDurationDays = LoanDuration.DAYS_14,
            approvedAt = Instant.parse("2026-12-01T11:00:00Z"),
            pickupDeadlineAt = Instant.parse("2026-12-04T11:00:00Z"),
        )
        val REJECTED = PROCESSING.copy(
            status = ReservationStatus.REJECTED,
            closedAt = Instant.parse("2026-12-01T11:00:00Z"),
        )
        val COMPLETED = APPROVED.copy(
            book = PROCESSING.book.copy(archived = true, coverUrl = "$ORIGIN/media/covers/book.webp"),
            status = ReservationStatus.COMPLETED,
            issuedAt = Instant.parse("2026-12-02T11:00:00Z"),
            dueAt = Instant.parse("2026-12-16T11:00:00Z"),
            closedAt = Instant.parse("2026-12-05T11:00:00Z"),
            closeReason = CloseReason.RETURNED,
        )
        val ISSUED = APPROVED.copy(
            status = ReservationStatus.ISSUED,
            issuedAt = Instant.parse("2026-12-02T11:00:00.123456Z"),
            dueAt = Instant.parse("2026-12-16T11:00:00.123456Z"),
        )
        val RETURNED = ISSUED.copy(
            status = ReservationStatus.COMPLETED,
            closedAt = Instant.parse("2026-12-16T12:15:00.654321Z"),
            closeReason = CloseReason.RETURNED,
        )
        val STUDENT = """{"id":"$STUDENT_ID","login":"student","lastName":"Иванов","firstName":"Иван",
            "middleName":null,"grade":8,"classLetter":"Б","role":"STUDENT","status":"ACTIVE"}"""
        const val LIBRARIAN = """{"id":"20000000-0000-4000-8000-000000000004","login":"librarian","lastName":"Petrova",
            "firstName":"Anna","middleName":null,"grade":null,"classLetter":null,"role":"LIBRARIAN","status":"ACTIVE"}"""
    }
}
