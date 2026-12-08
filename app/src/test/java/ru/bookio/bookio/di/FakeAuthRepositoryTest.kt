package ru.bookio.bookio.di

import kotlinx.coroutines.runBlocking
import kotlin.time.Instant
import org.junit.Assert.*
import org.junit.Test
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.domain.repository.AuthError
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.DeleteOwnAccountResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.LogoutResult
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import ru.bookio.bookio.domain.repository.RegisterStudentParams

class FakeAuthRepositoryTest {
    private val repository = FakeAuthRepository(issuedAt = Instant.parse("2026-01-01T00:00:00Z"))
    private fun registration(login: String) = RegisterStudentParams(
        login, "new-password", "Иванов", "Иван", "Иванович", 8, "А"
    )
    private suspend fun login(name: String) = repository.login(LoginParams(name, FakeAuthRepository.FAKE_PASSWORD))
    private fun success(result: AuthResult) = (result as AuthResult.Success).session

    @Test fun registrationCreatesSessionAndStudentProfile() = runBlocking {
        val session = success(repository.registerStudent(registration("Ivanov8a")))
        assertEquals(AccountStatus.PENDING, session.user.status)
        assertEquals(UserRole.STUDENT, session.user.role)
        assertEquals("ivanov8a", session.user.login)
        assertEquals("Иванов", session.user.lastName)
        assertEquals("Иван", session.user.firstName)
        assertEquals("Иванович", session.user.middleName)
        assertEquals(8, session.user.grade)
        assertEquals("А", session.user.classLetter)
        assertEquals(Instant.parse("2026-01-31T00:00:00Z"), session.expiresAt)
        assertEquals(session, repository.currentSession())
    }

    @Test fun loginSupportsAllStatusesAndIgnoresCase() = runBlocking {
        assertEquals(AccountStatus.PENDING, success(login("PENDING")).user.status)
        assertEquals(AccountStatus.ACTIVE, success(login("Student")).user.status)
        assertEquals(AccountStatus.REJECTED, success(login("REJECTED")).user.status)
    }

    @Test fun conflictAndRejectedReregistration() = runBlocking {
        assertEquals(AuthResult.Failure(AuthError.LOGIN_ALREADY_EXISTS), repository.registerStudent(registration("STUDENT")))
        val previousId = success(login("rejected")).user.id
        val session = success(repository.registerStudent(registration("REJECTED")))
        assertEquals(previousId, session.user.id)
        assertEquals(AccountStatus.PENDING, session.user.status)
        assertEquals("Иванов", session.user.lastName)
    }

    @Test fun logoutClearsObservableSession() = runBlocking {
        val observed = repository.session
        val session = success(login("student"))
        assertEquals(session, observed.value)
        assertEquals(LogoutResult.SUCCESS, AuthDependencies(repository).logout())
        assertNull(repository.currentSession())
        assertNull(observed.value)
    }

    @Test fun everyStudentStatusCanDeleteOwnAccountAndEndSession() = runBlocking {
        val auth = AuthDependencies(repository)
        val observed = auth.observeAuthSession()
        val accounts = mapOf(
            "pending" to AccountStatus.PENDING,
            "student" to AccountStatus.ACTIVE,
            "rejected" to AccountStatus.REJECTED,
        )
        for ((name, status) in accounts) {
            val session = success(login(name))
            assertEquals(status, session.user.status)
            assertEquals(session, observed.value)

            assertEquals(DeleteOwnAccountResult.SUCCESS, auth.deleteOwnAccount(FakeAuthRepository.FAKE_PASSWORD))
            assertNull(observed.value)
            assertEquals(RestoreSessionResult.NoSession, auth.restoreSession())
            assertEquals(AuthResult.Failure(AuthError.INVALID_CREDENTIALS), login(name))
            val registered = success(auth.registerStudent(registration(name)))
            assertNotEquals(session.user.id, registered.user.id)
        }
    }

    @Test fun accountDeletionRequiresSessionAndRejectsLibrarian() = runBlocking {
        val auth = AuthDependencies(repository)
        val password = FakeAuthRepository.FAKE_PASSWORD
        assertEquals(DeleteOwnAccountResult.INVALID_SESSION, auth.deleteOwnAccount(password))

        val session = success(login("librarian"))
        assertEquals(DeleteOwnAccountResult.FORBIDDEN, auth.deleteOwnAccount(password))
        assertEquals(session, auth.observeAuthSession().value)
        assertEquals(session, success(login("librarian")))
    }

    @Test fun invalidFormatWrongPasswordAndActiveReservationsKeepSession() = runBlocking {
        val student = defaultFakeUsers().single { it.login == "student" }
        val auth = AuthDependencies(FakeAuthRepository(accountDeletionBlockedUserIds = setOf(student.id)))
        val password = FakeAuthRepository.FAKE_PASSWORD
        val session = success(auth.login(LoginParams(student.login, password)))
        val observed = auth.observeAuthSession()

        for (invalid in listOf("a".repeat(7), "a".repeat(65), "wrong password", "пароль-123", "pass-word\n")) {
            assertEquals(DeleteOwnAccountResult.INVALID_DATA, auth.deleteOwnAccount(invalid))
            assertEquals(session, observed.value)
        }
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, auth.deleteOwnAccount("!".repeat(8)))
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, auth.deleteOwnAccount("~".repeat(64)))
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, auth.deleteOwnAccount("wrong-password"))
        assertEquals(session, observed.value)
        assertEquals(DeleteOwnAccountResult.ACTIVE_RESERVATIONS, auth.deleteOwnAccount(password))
        assertEquals(session, observed.value)
        assertEquals(RestoreSessionResult.Restored(session), auth.restoreSession())
    }

    @Test fun unknownDeletionOutcomeKeepsSessionAndAppliesOnce() = runBlocking {
        val auth = AuthDependencies(repository)
        val password = FakeAuthRepository.FAKE_PASSWORD
        val session = success(login("student"))
        repository.makeNextAccountDeletionOutcomeUnknown()

        assertEquals(DeleteOwnAccountResult.UNKNOWN_OUTCOME, auth.deleteOwnAccount(password))
        assertEquals(session, auth.observeAuthSession().value)
        assertEquals(DeleteOwnAccountResult.SUCCESS, auth.deleteOwnAccount(password))
    }

    @Test fun restoreReflectsFakeSessionThroughUseCase() = runBlocking {
        val auth = AuthDependencies(repository)
        assertEquals(RestoreSessionResult.NoSession, auth.restoreSession())
        val session = success(login("student"))
        assertEquals(RestoreSessionResult.Restored(session), auth.restoreSession())
        auth.logout()
        assertEquals(RestoreSessionResult.NoSession, auth.restoreSession())
    }

    @Test fun librarianHasNoClass() = runBlocking {
        val user = success(login("librarian")).user
        assertEquals(UserRole.LIBRARIAN, user.role)
        assertNull(user.grade)
        assertNull(user.classLetter)
    }

    @Test fun errorsAreDeterministicAndDoNotChangeSession() = runBlocking {
        val session = success(login("student"))
        assertEquals(AuthResult.Failure(AuthError.INVALID_CREDENTIALS), repository.login(LoginParams("student", "wrong")))
        assertEquals(AuthResult.Failure(AuthError.INVALID_DATA), repository.registerStudent(registration("bad login")))
        repository.nextError = AuthError.TEMPORARY_FAILURE
        assertEquals(AuthResult.Failure(AuthError.TEMPORARY_FAILURE), login("student"))
        assertEquals(session, repository.currentSession())
        assertEquals(session, success(login("student")))
    }
}
