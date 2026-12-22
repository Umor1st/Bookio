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
import ru.bookio.bookio.domain.repository.RegisterStudentParams
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import ru.bookio.bookio.domain.usecase.DeleteOwnAccount
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.ObserveAuthSession
import ru.bookio.bookio.domain.usecase.RegisterStudent
import ru.bookio.bookio.domain.usecase.RestoreSession
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.defaultFakeUsers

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
        assertEquals(LogoutResult.SUCCESS, Logout(repository)())
        assertNull(repository.currentSession())
        assertNull(observed.value)
    }

    @Test fun everyStudentStatusCanDeleteOwnAccountAndEndSession() = runBlocking {
        val observed = ObserveAuthSession(repository)()
        val accounts = mapOf(
            "pending" to AccountStatus.PENDING,
            "student" to AccountStatus.ACTIVE,
            "rejected" to AccountStatus.REJECTED,
        )
        for ((name, status) in accounts) {
            val session = success(login(name))
            assertEquals(status, session.user.status)
            assertEquals(session, observed.value)

            assertEquals(DeleteOwnAccountResult.SUCCESS, DeleteOwnAccount(repository)(FakeAuthRepository.FAKE_PASSWORD))
            assertNull(observed.value)
            assertEquals(RestoreSessionResult.NoSession, RestoreSession(repository)())
            assertEquals(AuthResult.Failure(AuthError.INVALID_CREDENTIALS), login(name))
            val registered = success(RegisterStudent(repository)(registration(name)))
            assertNotEquals(session.user.id, registered.user.id)
        }
    }

    @Test fun accountDeletionRequiresSessionAndRejectsLibrarian() = runBlocking {
        val password = FakeAuthRepository.FAKE_PASSWORD
        assertEquals(DeleteOwnAccountResult.INVALID_SESSION, DeleteOwnAccount(repository)(password))

        val session = success(login("librarian"))
        assertEquals(DeleteOwnAccountResult.FORBIDDEN, DeleteOwnAccount(repository)(password))
        assertEquals(session, ObserveAuthSession(repository)().value)
        assertEquals(session, success(login("librarian")))
    }

    @Test fun invalidFormatWrongPasswordAndActiveReservationsKeepSession() = runBlocking {
        val student = defaultFakeUsers().single { it.login == "student" }
        val blockedRepository = FakeAuthRepository(accountDeletionBlockedUserIds = setOf(student.id))
        val password = FakeAuthRepository.FAKE_PASSWORD
        val session = success(Login(blockedRepository)(LoginParams(student.login, password)))
        val observed = ObserveAuthSession(blockedRepository)()

        for (invalid in listOf("a".repeat(7), "a".repeat(65), "wrong password", "пароль-123", "pass-word\n")) {
            assertEquals(DeleteOwnAccountResult.INVALID_DATA, DeleteOwnAccount(blockedRepository)(invalid))
            assertEquals(session, observed.value)
        }
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, DeleteOwnAccount(blockedRepository)("!".repeat(8)))
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, DeleteOwnAccount(blockedRepository)("~".repeat(64)))
        assertEquals(DeleteOwnAccountResult.INVALID_PASSWORD, DeleteOwnAccount(blockedRepository)("wrong-password"))
        assertEquals(session, observed.value)
        assertEquals(DeleteOwnAccountResult.ACTIVE_RESERVATIONS, DeleteOwnAccount(blockedRepository)(password))
        assertEquals(session, observed.value)
        assertEquals(RestoreSessionResult.Restored(session), RestoreSession(blockedRepository)())
    }

    @Test fun unknownDeletionOutcomeKeepsSessionAndAppliesOnce() = runBlocking {
        val password = FakeAuthRepository.FAKE_PASSWORD
        val session = success(login("student"))
        repository.makeNextAccountDeletionOutcomeUnknown()

        assertEquals(DeleteOwnAccountResult.UNKNOWN_OUTCOME, DeleteOwnAccount(repository)(password))
        assertEquals(session, ObserveAuthSession(repository)().value)
        assertEquals(DeleteOwnAccountResult.SUCCESS, DeleteOwnAccount(repository)(password))
    }

    @Test fun restoreReflectsFakeSessionThroughUseCase() = runBlocking {
        assertEquals(RestoreSessionResult.NoSession, RestoreSession(repository)())
        val session = success(login("student"))
        assertEquals(RestoreSessionResult.Restored(session), RestoreSession(repository)())
        Logout(repository)()
        assertEquals(RestoreSessionResult.NoSession, RestoreSession(repository)())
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
