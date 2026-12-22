package ru.bookio.bookio.data.repository

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.model.AuthSession

internal class ProtectedRequests(val auth: DefaultAuthRepository) {
    suspend fun <T> run(request: suspend (String) -> T): T = run(null, request)

    suspend fun <T> run(bookId: UUID?, request: suspend (String) -> T): T =
        runWith(auth.requestSession(), bookId) { request(it.accessToken) }

    suspend fun <T> runWithSession(request: suspend (AuthSession) -> T): T =
        runWith(auth.requestSession(), request = request)

    suspend fun <T> runCatalog(
        requestSession: DefaultAuthRepository.CatalogRequest,
        bookId: UUID?,
        request: suspend (String) -> T,
    ): T = runWith(requestSession.auth, bookId) { request(it.accessToken) }

    suspend fun <T> catalogWrite(bookId: UUID?, genres: Boolean = false, write: suspend () -> T): T {
        var started = false
        try {
            withContext(NonCancellable) {
                auth.beginCatalogWrite(bookId, genres)
                started = true
            }
            currentCoroutineContext().ensureActive()
            return write()
        } finally {
            if (started) auth.endCatalogWrite()
        }
    }

    private suspend fun <T> runWith(
        requestSession: DefaultAuthRepository.RequestSession,
        bookId: UUID? = null,
        request: suspend (AuthSession) -> T,
    ): T {
        try {
            return request(requestSession.session)
        } catch (failure: RemoteApiFailure) {
            when {
                failure.isInvalidSession -> try {
                    auth.invalidateSession(requestSession)
                } catch (_: IOException) {
                    throw RemoteApiFailure(failure.httpStatus, networkFailure = true)
                }
                failure.isAccountNotApproved -> auth.accountNotApproved(requestSession)
                failure.isBookNotFound && bookId != null -> auth.invalidateMissing(requestSession, bookId)
            }
            throw failure
        }
    }
}
