package ru.bookio.bookio.data.remote

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.HttpStatement
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

internal suspend fun <T> request(
    expectedStatus: HttpStatusCode,
    send: suspend () -> HttpResponse,
    decode: suspend HttpResponse.() -> T,
): T = trackResponse(expectedStatus, decode) { receive -> receive(send()) }

internal suspend fun <T> requestWithHeaders(
    expectedStatus: HttpStatusCode,
    statement: HttpStatement,
    decode: suspend HttpResponse.() -> T,
): T = trackResponse(expectedStatus, decode) { receive -> statement.execute(receive) }

private suspend fun <T> trackResponse(
    expectedStatus: HttpStatusCode,
    decode: suspend HttpResponse.() -> T,
    exchange: suspend (suspend (HttpResponse) -> T) -> T,
): T {
    var status: Int? = null
    try {
        return exchange { response ->
            status = response.status.value
            if (response.status != expectedStatus) {
                val error = response.body<ErrorResponse>().error
                throw RemoteApiFailure(status, error.code, details = error.details)
            }
            response.decode()
        }
    } catch (failure: IOException) {
        currentCoroutineContext().ensureActive()
        throw RemoteApiFailure(
            status,
            networkFailure = true,
            connectionFailureBeforeResponse = status == null && failure.isConnectionFailure(),
        )
    } catch (_: ContentConvertException) {
        throw RemoteApiFailure(status)
    } catch (_: NoTransformationFoundException) {
        throw RemoteApiFailure(status)
    } catch (_: IllegalArgumentException) {
        throw RemoteApiFailure(status)
    }
}

private fun IOException.isConnectionFailure(): Boolean {
    val causes = generateSequence<Throwable>(this) { it.cause?.takeUnless { cause -> cause === it } }
        .take(16).toList()
    if (causes.any { it is SSLException || it is ProtocolException }) return false
    return causes.any {
        it is UnknownHostException || it is SocketException || it is EOFException ||
            it is SocketTimeoutException || it is HttpRequestTimeoutException || it is ConnectTimeoutException
    }
}

@Serializable
private class ErrorResponse(val error: ApiError) {
    @Serializable
    class ApiError(val code: String, val details: JsonElement? = null)
}

internal class RemoteApiFailure(
    val httpStatus: Int?,
    val apiCode: String? = null,
    val networkFailure: Boolean = false,
    val details: JsonElement? = null,
    val connectionFailureBeforeResponse: Boolean = false,
) : Exception() {
    val isInvalidSession: Boolean get() = httpStatus == 401 && apiCode == "INVALID_SESSION"
    val isAccountNotApproved: Boolean get() = httpStatus == 403 && apiCode == "ACCOUNT_NOT_APPROVED"
    val isBookNotFound: Boolean get() = httpStatus == 404 && apiCode == "BOOK_NOT_FOUND"

    val isTemporary: Boolean
        get() = networkFailure || httpStatus in 500..599 || (httpStatus in 400..499 && apiCode == "RATE_LIMITED")
}

internal fun parseApiUuid(value: String): UUID {
    val id = UUID.fromString(value)
    require(id.toString().equals(value, ignoreCase = true))
    return id
}
