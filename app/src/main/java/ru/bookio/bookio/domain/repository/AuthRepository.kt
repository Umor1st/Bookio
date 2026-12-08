package ru.bookio.bookio.domain.repository

import kotlinx.coroutines.flow.StateFlow
import ru.bookio.bookio.domain.model.AuthSession

class RegisterStudentParams(
    val login: String,
    val password: String,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val grade: Int,
    val classLetter: String,
)

class LoginParams(val login: String, val password: String)

sealed interface AuthResult {
    data class Success(val session: AuthSession) : AuthResult
    data class Failure(val error: AuthError) : AuthResult
}

sealed interface RestoreSessionResult {
    data class Restored(val session: AuthSession) : RestoreSessionResult
    data object NoSession : RestoreSessionResult
    data object RetryableFailure : RestoreSessionResult
}

enum class LogoutResult { SUCCESS, LOCAL_STORAGE_FAILURE }

enum class DeleteOwnAccountResult {
    SUCCESS,
    INVALID_DATA,
    INVALID_PASSWORD,
    INVALID_SESSION,
    FORBIDDEN,
    ACTIVE_RESERVATIONS,
    UNKNOWN_OUTCOME,
}

enum class AuthError {
    INVALID_DATA, LOGIN_ALREADY_EXISTS, INVALID_CREDENTIALS, TEMPORARY_FAILURE, UNKNOWN
}

interface AuthRepository {
    val session: StateFlow<AuthSession?>
    suspend fun registerStudent(params: RegisterStudentParams): AuthResult
    suspend fun login(params: LoginParams): AuthResult
    fun currentSession(): AuthSession?

    /** Дождитесь восстановления, прежде чем открывать вход по значению null в [session]. */
    suspend fun restoreSession(): RestoreSessionResult

    /** Успех подтверждает локальный выход, даже если серверу не удалось отозвать токен. */
    suspend fun logout(): LogoutResult

    /** При подтверждённом удалении завершает соответствующую сессию. */
    suspend fun deleteOwnAccount(password: String): DeleteOwnAccountResult
}
