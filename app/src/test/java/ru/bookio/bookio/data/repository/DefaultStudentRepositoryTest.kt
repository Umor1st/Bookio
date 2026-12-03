package ru.bookio.bookio.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.data.remote.configureBookioClient
import ru.bookio.bookio.di.AuthDependencies
import ru.bookio.bookio.di.StudentDirectoryDependencies
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.MiddleNamePatch
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentResult

class DefaultStudentRepositoryTest {
    @Test fun pendingUseCaseSendsStatusAndPaginationAndMapsPage() = runBlocking {
        withRepository({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/students", request.url.encodedPath)
            assertEquals(
                mapOf("accountStatus" to listOf("PENDING"), "limit" to listOf("10"), "offset" to listOf("5")),
                request.url.parameters.entries().associate { it.key to it.value },
            )
            json("""{"items":[${studentJson("PENDING")}],"total":23,"limit":10,"offset":5}""")
        }) { auth, students, _ ->
            val dependencies = AuthDependencies(auth, students)
            assertEquals(
                StudentResult.Success(StudentPage(listOf(student(AccountStatus.PENDING)), 23, 10, 5)),
                dependencies.loadPendingStudents(limit = 10, offset = 5),
            )
        }
    }

    @Test fun unfilteredListOmitsAccountStatus() = runBlocking {
        withRepository({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/students", request.url.encodedPath)
            assertEquals(
                mapOf("limit" to listOf("20"), "offset" to listOf("0")),
                request.url.parameters.entries().associate { it.key to it.value },
            )
            json("""{"items":[],"total":0,"limit":20,"offset":0}""")
        }) { _, students, _ ->
            assertEquals(
                StudentResult.Success(StudentPage(emptyList(), 0, 20, 0)),
                StudentDirectoryDependencies(students).listStudents(),
            )
        }
    }

    @Test fun directorySendsFiltersAndPaginationAndKeepsServerOrder() = runBlocking {
        val secondId = UUID.fromString("20000000-0000-4000-8000-000000000003")
        val second = student(AccountStatus.ACTIVE).copy(id = secondId, lastName = "Абрамов")
        withRepository({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/students", request.url.encodedPath)
            assertEquals(
                mapOf(
                    "accountStatus" to listOf("ACTIVE"),
                    "grade" to listOf("8"),
                    "classLetter" to listOf(" а "),
                    "overdueOnly" to listOf("true"),
                    "limit" to listOf("2"),
                    "offset" to listOf("4"),
                ),
                request.url.parameters.entries().associate { it.key to it.value },
            )
            val first = studentJson("ACTIVE")
            val next = studentJson("ACTIVE", lastName = second.lastName).replace(ID.toString(), secondId.toString())
            json("""{"items":[$first,$next],"total":11,"limit":2,"offset":4}""")
        }) { _, students, _ ->
            val directory = StudentDirectoryDependencies(students)
            val query = StudentDirectoryQuery(AccountStatus.ACTIVE, 8, " а ", true, 2, 4)
            assertEquals(
                StudentResult.Success(StudentPage(listOf(student(AccountStatus.ACTIVE), second), 11, 2, 4)),
                directory.listStudents(query),
            )
        }
    }

    @Test fun directoryReadsStudentCardAndMapsOverdueFlag() = runBlocking {
        withRepository({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/students/$ID", request.url.encodedPath)
            assertTrue(request.url.parameters.entries().isEmpty())
            json(studentJson("ACTIVE").replace("\"hasOverdue\":true", "\"hasOverdue\":false"))
        }) { _, students, _ ->
            assertEquals(
                StudentResult.Success(student(AccountStatus.ACTIVE).copy(hasOverdue = false)),
                StudentDirectoryDependencies(students).getStudent(ID),
            )
        }
    }

    @Test fun profilePatchSendsOnlyThePassedFieldAndMapsSavedStudent() = runBlocking {
        withRepository({ request ->
            assertProfilePatch(request, """{"grade":9}""")
            json(studentJson("ACTIVE").replace("\"grade\":8", "\"grade\":9"))
        }) { _, students, _ ->
            assertEquals(
                StudentResult.Success(student(AccountStatus.ACTIVE).copy(grade = 9)),
                StudentDirectoryDependencies(students).updateStudent(ID, StudentProfilePatch(grade = 9)),
            )
        }
    }

    @Test fun profilePatchSendsExplicitNullToClearMiddleName() = runBlocking {
        withRepository({ request ->
            assertProfilePatch(request, """{"middleName":null}""")
            json(studentJson("ACTIVE"))
        }) { _, students, _ ->
            assertEquals(
                StudentResult.Success(student(AccountStatus.ACTIVE)),
                StudentDirectoryDependencies(students).updateStudent(
                    ID,
                    StudentProfilePatch(middleName = MiddleNamePatch.Set(null)),
                ),
            )
        }
    }

    @Test fun directoryMapsStudentNotFoundAndInvalidData() = runBlocking {
        withRepository({ request ->
            if (request.method == HttpMethod.Get) {
                apiError(HttpStatusCode.NotFound, "STUDENT_NOT_FOUND")
            } else {
                assertProfilePatch(request, """{"lastName":""}""")
                apiError(HttpStatusCode.BadRequest, "INVALID_DATA")
            }
        }) { _, students, _ ->
            val directory = StudentDirectoryDependencies(students)
            assertEquals(StudentResult.Failure(StudentError.STUDENT_NOT_FOUND), directory.getStudent(ID))
            assertEquals(
                StudentResult.Failure(StudentError.INVALID_DATA),
                directory.updateStudent(ID, StudentProfilePatch(lastName = "")),
            )
        }
    }

    @Test fun decisionsSendJsonAndReturnStudentFromResponse() = runBlocking {
        for (decision in StudentApprovalDecision.entries) {
            withRepository({ request ->
                assertEquals(HttpMethod.Patch, request.method)
                assertEquals("/api/v1/students/$ID/status", request.url.encodedPath)
                assertTrue(request.url.parameters.entries().isEmpty())
                val body = request.body as OutgoingContent.ByteArrayContent
                assertEquals(ContentType.Application.Json, body.contentType?.withoutParameters())
                assertEquals(
                    Json.parseToJsonElement("""{"status":"${decision.status.name}"}"""),
                    Json.parseToJsonElement(body.bytes().decodeToString()),
                )
                json(studentJson(decision.status.name, lastName = "Петров"))
            }) { auth, students, _ ->
                assertEquals(
                    StudentResult.Success(student(decision.status).copy(lastName = "Петров")),
                    AuthDependencies(auth, students).decideStudentRegistration(ID, decision),
                )
            }
        }
    }

    @Test fun decisionErrorsUseStatusAndCodeWithoutMessage() = runBlocking {
        val errors = listOf(
            Triple(HttpStatusCode.Conflict, "INVALID_ACCOUNT_STATE", StudentError.INVALID_ACCOUNT_STATE),
            Triple(HttpStatusCode.NotFound, "STUDENT_NOT_FOUND", StudentError.STUDENT_NOT_FOUND),
            Triple(HttpStatusCode.Forbidden, "FORBIDDEN", StudentError.FORBIDDEN),
            Triple(HttpStatusCode.BadRequest, "INVALID_DATA", StudentError.INVALID_DATA),
            Triple(HttpStatusCode.Conflict, "UNRECOGNIZED", StudentError.UNKNOWN),
            Triple(HttpStatusCode.BadRequest, "STUDENT_NOT_FOUND", StudentError.UNKNOWN),
        )
        for ((status, code, expected) in errors) {
            withRepository({ apiError(status, code) }) { _, students, _ ->
                assertEquals(StudentResult.Failure(expected), students.updateStudentStatus(ID, StudentApprovalDecision.APPROVE))
            }
        }
    }

    @Test fun serverAndNetworkFailuresAreTemporaryAndKeepSession() = runBlocking {
        withRepository({ request ->
            if (request.method == HttpMethod.Patch) {
                respond("Bad gateway", HttpStatusCode.BadGateway)
            } else {
                throw IOException("Disconnected")
            }
        }) { auth, students, tokens ->
            val failure = StudentResult.Failure(StudentError.TEMPORARY_FAILURE)
            assertEquals(failure, students.updateStudentStatus(ID, StudentApprovalDecision.REJECT))
            assertEquals(failure, students.listStudents(StudentListQuery()))
            assertEquals(TOKEN, auth.currentSession()?.accessToken)
            assertEquals(TOKEN, tokens.value?.accessToken)
        }
    }

    @Test fun invalidSessionClearsBearerAndNextRequestStaysLocal() = runBlocking {
        var requests = 0
        withRepository({
            requests++
            apiError(HttpStatusCode.Unauthorized, "INVALID_SESSION")
        }) { auth, students, tokens ->
            val failure = StudentResult.Failure(StudentError.INVALID_SESSION)
            assertEquals(failure, students.listStudents(StudentListQuery()))
            assertNull(auth.currentSession())
            assertNull(tokens.value)
            assertEquals(failure, students.listStudents(StudentListQuery()))
            assertEquals(1, requests)
        }
    }

    @Test fun oldInvalidSessionResponseKeepsNewSession() = runBlocking {
        val requested = CompletableDeferred<Unit>()
        val signedIn = CompletableDeferred<Unit>()
        withRepository({ request ->
            if (request.url.encodedPath == "/api/v1/auth/login") {
                json("""{"accessToken":"$NEW_TOKEN","tokenType":"Bearer","expiresAt":"$EXPIRES","user":$LIBRARIAN}""")
            } else {
                requested.complete(Unit)
                signedIn.await()
                apiError(HttpStatusCode.Unauthorized, "INVALID_SESSION")
            }
        }) { auth, students, tokens ->
            val result = async { students.listStudents(StudentListQuery()) }
            requested.await()
            auth.login(LoginParams("librarian", "password"))
            signedIn.complete(Unit)
            assertEquals(StudentResult.Failure(StudentError.INVALID_SESSION), result.await())
            assertEquals(NEW_TOKEN, auth.currentSession()?.accessToken)
            assertEquals(NEW_TOKEN, tokens.value?.accessToken)
        }
    }

    @Test fun accountNotApprovedRefreshesAuthProfile() = runBlocking {
        var refreshed = false
        withRepository({ request ->
            if (request.url.encodedPath == "/api/v1/auth/me") {
                refreshed = true
                json(LIBRARIAN.replace("ACTIVE", "PENDING"))
            } else {
                apiError(HttpStatusCode.Forbidden, "ACCOUNT_NOT_APPROVED")
            }
        }) { auth, students, _ ->
            assertEquals(StudentResult.Failure(StudentError.ACCOUNT_NOT_APPROVED), students.listStudents(StudentListQuery()))
            assertTrue(refreshed)
            assertEquals(AccountStatus.PENDING, auth.currentSession()?.user?.status)
        }
    }

    private fun assertProfilePatch(request: HttpRequestData, expectedJson: String) {
        assertEquals(HttpMethod.Patch, request.method)
        assertEquals("/api/v1/students/$ID", request.url.encodedPath)
        assertTrue(request.url.parameters.entries().isEmpty())
        val body = request.body as OutgoingContent.ByteArrayContent
        assertEquals(ContentType.Application.Json, body.contentType?.withoutParameters())
        assertEquals(expectedJson, body.bytes().decodeToString())
    }

    private suspend fun withRepository(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        test: suspend (DefaultAuthRepository, DefaultStudentRepository, MemoryTokenStore) -> Unit,
    ) {
        var restoring = true
        val engine = MockEngine { request ->
            if (request.url.encodedPath != "/api/v1/auth/login") {
                assertEquals("Bearer $TOKEN", request.headers[HttpHeaders.Authorization])
            }
            if (restoring) {
                assertEquals("/api/v1/auth/me", request.url.encodedPath)
                restoring = false
                json(LIBRARIAN)
            } else {
                handler(request)
            }
        }
        val tokens = MemoryTokenStore()
        HttpClient(engine) { configureBookioClient() }.use { client ->
            val clock = object : Clock {
                override fun now() = NOW
            }
            val auth = DefaultAuthRepository(AuthRemoteDataSource(client, ORIGIN), tokens, clock)
            assertTrue(auth.restoreSession() is RestoreSessionResult.Restored)
            test(auth, DefaultStudentRepository(StudentRemoteDataSource(client, ORIGIN), ProtectedRequests(auth)), tokens)
        }
    }

    private class MemoryTokenStore : TokenStore {
        var value: StoredToken? = StoredToken(TOKEN, EXPIRES)
        override suspend fun read() = value
        override suspend fun write(token: StoredToken) { value = token }
        override suspend fun clear() { value = null }
    }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.apiError(status: HttpStatusCode, code: String) =
        json("""{"error":{"code":"$code","message":"Display text","details":{}}}""", status)

    private fun student(status: AccountStatus) =
        Student(ID, "ivanov8a", "Иванов", "Иван", null, 8, "А", status, true)

    private fun studentJson(status: String, lastName: String = "Иванов") = """
        {"id":"$ID","login":"ivanov8a","lastName":"$lastName","firstName":"Иван","middleName":null,
         "grade":8,"classLetter":"А","role":"STUDENT","status":"$status","hasOverdue":true}
    """.trimIndent()

    private companion object {
        const val ORIGIN = "https://test.invalid"
        val ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000001")
        val TOKEN = "a".repeat(43)
        val NEW_TOKEN = "b".repeat(43)
        val NOW = Instant.parse("2026-11-29T12:00:00Z")
        val EXPIRES = Instant.parse("2026-12-29T12:00:00Z")
        const val LIBRARIAN = """{"id":"20000000-0000-4000-8000-000000000002","login":"librarian",
            "lastName":"Петрова","firstName":"Анна","middleName":null,"grade":null,"classLetter":null,
            "role":"LIBRARIAN","status":"ACTIVE"}"""
    }
}
