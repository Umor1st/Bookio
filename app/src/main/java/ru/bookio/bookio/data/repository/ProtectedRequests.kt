package ru.bookio.bookio.data.repository

import java.io.IOException
import ru.bookio.bookio.data.remote.RemoteApiFailure

internal class ProtectedRequests(private val auth: DefaultAuthRepository) {
    suspend fun <T> run(request: suspend (String) -> T): T {
        val token = auth.currentSession()?.accessToken ?: throw RemoteApiFailure(401, "INVALID_SESSION")
        try {
            return request(token)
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
