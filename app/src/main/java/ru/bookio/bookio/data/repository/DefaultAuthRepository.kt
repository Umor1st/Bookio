package ru.bookio.bookio.data.repository

import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.repository.AuthError
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.DeleteOwnAccountResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.LogoutResult
import ru.bookio.bookio.domain.repository.RegisterStudentParams
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import kotlin.time.Duration.Companion.milliseconds

internal class DefaultAuthRepository(
    private val remote: AuthRemoteDataSource,
    private val tokens: TokenStore,
    private val clock: Clock = Clock.System,
) : AuthRepository {
    private val mutex = Mutex()
    // Восстановление учитывает любую замену сессии. Результат входа теряет силу при выходе.
    private var sessionRevision = 0L
    private var logoutRevision = 0L
    private val mutableSession = MutableStateFlow<AuthSession?>(null)
    override val session = mutableSession.asStateFlow()

    override fun currentSession() = session.value

    override suspend fun registerStudent(params: RegisterStudentParams): AuthResult =
        authenticate { remote.register(params) }

    override suspend fun login(params: LoginParams): AuthResult = authenticate { remote.login(params) }

    override suspend fun deleteOwnAccount(password: String): DeleteOwnAccountResult {
        val (token, revision) = mutex.withLock {
            val session = currentSession() ?: return DeleteOwnAccountResult.INVALID_SESSION
            session.accessToken to sessionRevision
        }

        try {
            remote.deleteOwnAccount(token, password)
        } catch (failure: RemoteApiFailure) {
            return when {
                failure.isInvalidSession -> {
                    forgetDeletedAccountSession(revision)
                    DeleteOwnAccountResult.INVALID_SESSION
                }
                failure.httpStatus == 400 && failure.apiCode == "INVALID_DATA" ->
                    DeleteOwnAccountResult.INVALID_DATA
                failure.httpStatus == 401 && failure.apiCode == "INVALID_CREDENTIALS" ->
                    DeleteOwnAccountResult.INVALID_PASSWORD
                failure.httpStatus == 403 && failure.apiCode == "FORBIDDEN" ->
                    DeleteOwnAccountResult.FORBIDDEN
                failure.httpStatus == 409 && failure.apiCode == "ACCOUNT_HAS_ACTIVE_RESERVATIONS" ->
                    DeleteOwnAccountResult.ACTIVE_RESERVATIONS
                else -> {
                    if (failure.networkFailure || failure.httpStatus in 500..599) {
                        restoreSession(expectedToken = token, expectedRevision = revision)
                    }
                    DeleteOwnAccountResult.UNKNOWN_OUTCOME
                }
            }
        }
        forgetDeletedAccountSession(revision)
        return DeleteOwnAccountResult.SUCCESS
    }

    private suspend fun forgetDeletedAccountSession(revision: Long) = withContext(NonCancellable) {
        mutex.withLock {
            if (sessionRevision == revision) {
                try {
                    forgetSession()
                } catch (_: IOException) {
                    // Состояние уже очищено. При восстановлении /auth/me отклонит отозванный токен.
                }
            }
        }
    }

    private suspend fun authenticate(request: suspend () -> AuthSession): AuthResult {
        val revision = mutex.withLock { logoutRevision }
        try {
            val signedIn = request()
            return mutex.withLock {
                if (revision != logoutRevision) return@withLock AuthResult.Failure(AuthError.TEMPORARY_FAILURE)
                if (signedIn.expiresAt <= clock.now()) return@withLock AuthResult.Failure(AuthError.UNKNOWN)
                withContext(NonCancellable) {
                    tokens.write(StoredToken(signedIn.accessToken, signedIn.expiresAt))
                    sessionRevision++
                    mutableSession.value = signedIn
                }
                AuthResult.Success(signedIn)
            }
        } catch (failure: RemoteApiFailure) {
            return AuthResult.Failure(failure.toDomain())
        } catch (_: IOException) {
            return AuthResult.Failure(AuthError.TEMPORARY_FAILURE)
        }
    }

    override suspend fun restoreSession(): RestoreSessionResult = restoreSession(expectedToken = null)

    suspend fun refreshSession(token: String) {
        restoreSession(expectedToken = token)
    }

    suspend fun invalidateSession(token: String) {
        mutex.withLock {
            if (currentSession()?.accessToken == token) forgetSession()
        }
    }

    private suspend fun restoreSession(
        expectedToken: String?,
        expectedRevision: Long? = null,
    ): RestoreSessionResult {
        try {
            val (saved, revision) = mutex.withLock {
                if (expectedRevision != null && expectedRevision != sessionRevision) {
                    return currentRestoreResult()
                }
                val token = tokens.read()
                if (expectedToken != null && token?.accessToken != expectedToken) {
                    return currentRestoreResult()
                }
                if (token == null) {
                    sessionRevision++
                    mutableSession.value = null
                    return RestoreSessionResult.NoSession
                }
                if (token.expiresAt <= clock.now()) return forgetSession()
                token to sessionRevision
            }

            val response = try {
                Result.success(remote.me(saved.accessToken))
            } catch (failure: RemoteApiFailure) {
                Result.failure(failure)
            }

            return mutex.withLock {
                // Запоздалый ответ /auth/me относится к прежней сессии.
                if (revision != sessionRevision) {
                    return@withLock currentRestoreResult()
                }
                response.fold(
                    onSuccess = { user ->
                        if (saved.expiresAt <= clock.now()) return@withLock forgetSession()
                        val restored = AuthSession(saved.accessToken, saved.expiresAt, user)
                        mutableSession.value = restored
                        RestoreSessionResult.Restored(restored)
                    },
                    onFailure = { failure ->
                        if (failure is RemoteApiFailure && failure.isInvalidSession) forgetSession()
                        else RestoreSessionResult.RetryableFailure
                    },
                )
            }
        } catch (_: IOException) {
            return RestoreSessionResult.RetryableFailure
        }
    }

    private fun currentRestoreResult(): RestoreSessionResult =
        currentSession()?.let { RestoreSessionResult.Restored(it) } ?: RestoreSessionResult.NoSession

    private suspend fun forgetSession(): RestoreSessionResult = withContext(NonCancellable) {
        sessionRevision++
        mutableSession.value = null
        tokens.clear()
        RestoreSessionResult.NoSession
    }

    override suspend fun logout(): LogoutResult {
        val token = try {
            withContext(NonCancellable) {
                mutex.withLock {
                    val current = currentSession()?.accessToken ?: try {
                        tokens.read()?.accessToken
                    } catch (_: IOException) {
                        null
                    }
                    tokens.clear()
                    logoutRevision++
                    sessionRevision++
                    mutableSession.value = null
                    current
                }
            }
        } catch (_: IOException) {
            return LogoutResult.LOCAL_STORAGE_FAILURE
        }
        if (token != null) {
            withTimeoutOrNull(3000.milliseconds) {
                try {
                    remote.logout(token)
                } catch (_: RemoteApiFailure) {
                    // Сбой отзыва токена на сервере не отменяет локальный выход.
                }
            }
        }
        return LogoutResult.SUCCESS
    }

    private fun RemoteApiFailure.toDomain(): AuthError = when {
        isTemporary -> AuthError.TEMPORARY_FAILURE
        httpStatus !in 400..499 -> AuthError.UNKNOWN
        apiCode == "INVALID_DATA" -> AuthError.INVALID_DATA
        apiCode == "LOGIN_ALREADY_EXISTS" -> AuthError.LOGIN_ALREADY_EXISTS
        apiCode == "INVALID_CREDENTIALS" -> AuthError.INVALID_CREDENTIALS
        else -> AuthError.UNKNOWN
    }
}
