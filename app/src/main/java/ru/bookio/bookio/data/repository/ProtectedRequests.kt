package ru.bookio.bookio.data.repository

import java.io.IOException
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.model.AuthSession

internal class ProtectedRequests(private val auth: DefaultAuthRepository) {
    suspend fun <T> run(request: suspend (String) -> T): T = runWithSession { request(it.accessToken) }

    suspend fun <T> runWithSession(request: suspend (AuthSession) -> T): T {
        val session = auth.currentSession() ?: throw RemoteApiFailure(401, "INVALID_SESSION")
        val token = session.accessToken
        try {
            return request(session)
        } catch (failure: RemoteApiFailure) {
            when {
                failure.isInvalidSession -> try {
                    auth.invalidateSession(token)
                } catch (_: IOException) {
                    throw RemoteApiFailure(failure.httpStatus, networkFailure = true)
                }
                failure.isAccountNotApproved -> auth.refreshSession(token)
            }
            throw failure
        }
    }
}
