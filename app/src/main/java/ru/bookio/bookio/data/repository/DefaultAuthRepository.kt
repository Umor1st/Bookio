package ru.bookio.bookio.data.repository

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Instant
import ru.bookio.bookio.data.local.CatalogCache
import ru.bookio.bookio.data.local.CatalogMark
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.local.isCatalogFresh
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.repository.AuthError
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.CatalogStartup
import ru.bookio.bookio.domain.repository.CatalogStartupResult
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
    private val cache: CatalogCache? = null,
) : AuthRepository, CatalogStartup {
    private val mutex = Mutex()

    private var sessionRevision = 0L
    private var logoutRevision = 0L
    private var catalogRevision = 0L
    private var catalogTrustRevision = 0L
    private var catalogWrites = 0
    private var catalogToken: StoredToken? = null
    private var blockedCatalogToken: String? = null
    private var localReadAllowed = false
    private val mutableSession = MutableStateFlow<AuthSession?>(null)
    override val session = mutableSession.asStateFlow()

    override fun currentSession() = session.value

    override suspend fun registerStudent(params: RegisterStudentParams): AuthResult =
        authenticate(confirmActive = false) { remote.register(params) }

    override suspend fun login(params: LoginParams): AuthResult =
        authenticate(confirmActive = true) { remote.login(params) }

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
                        restoreOnline(expectedToken = token, expectedRevision = revision)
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

                }
            }
        }
    }

    private suspend fun authenticate(confirmActive: Boolean, request: suspend () -> AuthSession): AuthResult {
        val revision = mutex.withLock { logoutRevision }
        try {
            val signedIn = request()
            val checkedAt = clock.now()
            return mutex.withLock {
                if (revision != logoutRevision) return@withLock AuthResult.Failure(AuthError.TEMPORARY_FAILURE)
                if (signedIn.expiresAt <= clock.now()) return@withLock AuthResult.Failure(AuthError.UNKNOWN)
                withContext(NonCancellable) {
                    val mark = if (cache != null && confirmActive && signedIn.user.status == AccountStatus.ACTIVE) {
                        CatalogMark(UUID.randomUUID(), checkedAt)
                    } else null
                    val saved = StoredToken(signedIn.accessToken, signedIn.expiresAt, mark)
                    tokens.write(saved)
                    val oldScope = catalogToken?.catalog?.scope
                    catalogToken = saved
                    blockedCatalogToken = null
                    catalogTrustRevision++
                    localReadAllowed = false
                    sessionRevision++
                    mutableSession.value = signedIn
                    dropScope(oldScope)
                }
                AuthResult.Success(signedIn)
            }
        } catch (failure: RemoteApiFailure) {
            return AuthResult.Failure(failure.toDomain())
        } catch (_: IOException) {
            return AuthResult.Failure(AuthError.TEMPORARY_FAILURE)
        }
    }

    override suspend fun restoreSession(): RestoreSessionResult = restoreOnline(expectedToken = null)

    override suspend fun restoreCatalog(): CatalogStartupResult =
        restore(expectedToken = null, allowLocal = true)

    private suspend fun restoreOnline(expectedToken: String?, expectedRevision: Long? = null): RestoreSessionResult =
        (restore(expectedToken, expectedRevision) as CatalogStartupResult.Online).result

    suspend fun invalidateSession(request: RequestSession) {
        mutex.withLock {
            if (request.revision == sessionRevision) forgetSession()
        }
    }

    suspend fun accountNotApproved(request: RequestSession) {
        val token = request.session.accessToken
        mutex.withLock {
            if (request.revision != sessionRevision) return
            revokeCatalog(token)
        }
        restoreOnline(token, request.revision)
    }

    private suspend fun restore(
        expectedToken: String?,
        expectedRevision: Long? = null,
        allowLocal: Boolean = false,
    ): CatalogStartupResult {
        try {
            val (saved, revision, trustRevision) = mutex.withLock {
                if (expectedRevision != null && expectedRevision != sessionRevision) {
                    return CatalogStartupResult.Online(currentRestoreResult())
                }
                if (allowLocal) localReadAllowed = false
                val token = tokens.read()
                if (expectedToken != null && token?.accessToken != expectedToken) {
                    return CatalogStartupResult.Online(currentRestoreResult())
                }
                if (token == null) {
                    sessionRevision++
                    mutableSession.value = null
                    forgetCatalog()
                    return CatalogStartupResult.Online(RestoreSessionResult.NoSession)
                }
                if (token.accessToken != blockedCatalogToken) catalogToken = token
                if (token.expiresAt <= clock.now()) return CatalogStartupResult.Online(forgetSession())
                Triple(token, sessionRevision, catalogTrustRevision)
            }

            val response = try {
                Result.success(remote.me(saved.accessToken))
            } catch (failure: RemoteApiFailure) {
                Result.failure(failure)
            }
            val checkedAt = clock.now()

            return mutex.withLock {
                if (revision != sessionRevision) {
                    return@withLock CatalogStartupResult.Online(currentRestoreResult())
                }
                response.fold(
                    onSuccess = { user ->
                        if (saved.expiresAt <= clock.now()) return@withLock CatalogStartupResult.Online(forgetSession())
                        if (user.status != AccountStatus.ACTIVE) revokeCatalog(saved.accessToken)
                        else if (trustRevision == catalogTrustRevision) confirmCatalog(saved, checkedAt)
                        localReadAllowed = false
                        val restored = AuthSession(saved.accessToken, saved.expiresAt, user)
                        mutableSession.value = restored
                        CatalogStartupResult.Online(RestoreSessionResult.Restored(restored))
                    },
                    onFailure = { failure ->
                        if (failure is RemoteApiFailure) {
                            if (failure.isInvalidSession) return@withLock CatalogStartupResult.Online(forgetSession())
                            if (failure.isAccountNotApproved) revokeCatalog(saved.accessToken)
                            if (allowLocal && failure.connectionFailureBeforeResponse &&
                                trustRevision == catalogTrustRevision && catalogWrites == 0
                            ) {
                                val now = clock.now()
                                val scope = verifiedLocalScope(now)
                                if (scope != null && cache != null) {
                                    val page = catalogIo { cache.books(scope, BookListQuery(), now) }
                                    if (page != null && localScope(clock.now()) == scope) {
                                        localReadAllowed = true
                                        return@withLock CatalogStartupResult.LocalRead(page)
                                    }
                                }
                            }
                        }
                        CatalogStartupResult.Online(RestoreSessionResult.RetryableFailure)
                    },
                )
            }
        } catch (_: IOException) {
            return CatalogStartupResult.Online(RestoreSessionResult.RetryableFailure)
        }
    }

    private fun currentRestoreResult(): RestoreSessionResult =
        currentSession()?.let { RestoreSessionResult.Restored(it) } ?: RestoreSessionResult.NoSession

    private suspend fun forgetSession(): RestoreSessionResult = withContext(NonCancellable) {
        sessionRevision++
        mutableSession.value = null
        try {
            tokens.clear()
        } finally {
            forgetCatalog()
        }
        RestoreSessionResult.NoSession
    }

    override suspend fun logout(): LogoutResult {
        val token = try {
            withContext(NonCancellable) {
                mutex.withLock {
                    val current = currentSession()?.accessToken ?: try {
                        tokens.read()?.also { if (catalogToken == null) catalogToken = it }?.accessToken
                    } catch (_: IOException) {
                        null
                    }
                    tokens.clear()
                    logoutRevision++
                    sessionRevision++
                    mutableSession.value = null
                    forgetCatalog()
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

                }
            }
        }
        return LogoutResult.SUCCESS
    }

    data class RequestSession(val session: AuthSession, val revision: Long)

    data class CatalogRequest(val auth: RequestSession, val revision: Long, val writing: Boolean)

    suspend fun requestSession(): RequestSession = mutex.withLock { requestSessionLocked() }

    suspend fun catalogRequest(): CatalogRequest = mutex.withLock {
        CatalogRequest(requestSessionLocked(), catalogRevision, catalogWrites > 0)
    }

    private fun requestSessionLocked() = RequestSession(
        currentSession() ?: throw RemoteApiFailure(401, "INVALID_SESSION"),
        sessionRevision,
    )

    suspend fun <T> catalogResponse(
        request: CatalogRequest,
        hiddenBook: UUID? = null,
        action: suspend (UUID?, Instant) -> T,
    ): T = mutex.withLock {
        if (!request.isCurrent() || request.writing || catalogWrites > 0) {
            throw RemoteApiFailure(null, networkFailure = true)
        }
        if (hiddenBook != null) invalidateCatalog(hiddenBook, allPages = false, genres = true)
        val now = clock.now()
        val scope = catalogToken?.takeIf {
            it.accessToken == request.auth.session.accessToken && it.expiresAt > now
        }?.catalog?.scope
        action(scope, now)
    }

    suspend fun <T> readLocal(
        request: CatalogRequest? = null,
        action: suspend (UUID, Instant) -> T?,
    ): T? = mutex.withLock {
        if (catalogWrites != 0 || (request == null && !localReadAllowed)) return@withLock null
        if (request != null && (!request.isCurrent() || request.writing)) return@withLock null
        val now = clock.now()
        val scope = verifiedLocalScope(now) ?: return@withLock null
        val result = catalogIo { action(scope, now) }
        if (localScope(clock.now()) != scope) return@withLock null
        localReadAllowed = true
        result
    }

    suspend fun invalidateMissing(request: RequestSession, bookId: UUID) = withContext(NonCancellable) {
        mutex.withLock {
            if (request.revision == sessionRevision) invalidateCatalog(bookId, allPages = false, genres = true)
        }
    }

    suspend fun beginCatalogWrite(bookId: UUID?, genres: Boolean) = mutex.withLock {
        if (cache == null) return@withLock
        catalogWrites++
        invalidateCatalog(bookId, allPages = true, genres = genres)
    }

    suspend fun endCatalogWrite() = withContext(NonCancellable) {
        mutex.withLock {
            if (cache == null) return@withLock
            catalogWrites--
            catalogRevision++
        }
    }

    private fun CatalogRequest.isCurrent() = auth.revision == sessionRevision && revision == catalogRevision

    private fun localScope(now: Instant): UUID? {
        val token = catalogToken ?: return null
        if (token.expiresAt <= now || token.accessToken == blockedCatalogToken) return null
        return token.catalog?.takeIf { it.checkedAt.isCatalogFresh(now) }?.scope
    }

    private suspend fun verifiedLocalScope(now: Instant): UUID? {
        val scope = localScope(now) ?: return null
        val current = catalogToken ?: return null
        val saved = try {
            tokens.read()
        } catch (_: IOException) {
            return null
        }
        if (saved == null) return null
        return scope.takeIf {
            saved.accessToken == current.accessToken && saved.expiresAt == current.expiresAt &&
                saved.catalog == current.catalog
        }
    }

    private suspend fun confirmCatalog(saved: StoredToken, checkedAt: Instant) {
        if (cache == null) return
        val old = catalogToken?.takeIf { it.accessToken == saved.accessToken }?.catalog
        val mark = CatalogMark(old?.scope ?: UUID.randomUUID(), checkedAt)
        val confirmed = StoredToken(saved.accessToken, saved.expiresAt, mark)
        withContext(NonCancellable) {
            try {
                tokens.write(confirmed)
                catalogToken = confirmed
                blockedCatalogToken = null
            } catch (_: IOException) {}
        }
    }

    private suspend fun revokeCatalog(token: String) = withContext(NonCancellable) {
        val previous = catalogToken?.takeIf { it.accessToken == token }
        blockedCatalogToken = token
        catalogTrustRevision++
        catalogRevision++
        localReadAllowed = false
        catalogToken = previous?.let { StoredToken(it.accessToken, it.expiresAt) }
        if (previous?.catalog != null) {
            try {
                tokens.write(checkNotNull(catalogToken))
            } catch (_: IOException) {}
            dropScope(previous.catalog.scope)
        }
    }

    private suspend fun forgetCatalog() {
        val previous = catalogToken
        blockedCatalogToken = previous?.accessToken ?: blockedCatalogToken
        catalogToken = null
        catalogTrustRevision++
        localReadAllowed = false
        dropScope(previous?.catalog?.scope)
    }

    private suspend fun dropScope(scope: UUID?) {
        if (scope != null) catalogIo { cache?.dropScope(scope) }
    }

    private suspend fun invalidateCatalog(bookId: UUID?, allPages: Boolean, genres: Boolean) {
        catalogRevision++
        if (cache == null) return
        val invalidated = catalogIo { cache.invalidate(bookId, allPages, genres); true }
        if (invalidated != true) catalogToken?.let { revokeCatalog(it.accessToken) }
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

internal suspend fun <T> catalogIo(operation: suspend () -> T): T? = try {
    operation()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
