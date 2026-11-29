package ru.bookio.bookio.data.remote

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import java.io.IOException
import kotlinx.serialization.Serializable

internal suspend fun <T> request(
    expectedStatus: HttpStatusCode,
    send: suspend () -> HttpResponse,
    decode: suspend HttpResponse.() -> T,
): T {
    var status: Int? = null
    try {
        val response = send()
        status = response.status.value
        if (response.status != expectedStatus) {
            throw RemoteApiFailure(status, response.body<ErrorResponse>().error.code)
        }
        return response.decode()
    } catch (_: IOException) {
        throw RemoteApiFailure(status, networkFailure = true)
    } catch (_: ContentConvertException) {
        throw RemoteApiFailure(status)
    } catch (_: NoTransformationFoundException) {
        throw RemoteApiFailure(status)
    } catch (_: IllegalArgumentException) {
        throw RemoteApiFailure(status)
    }
}

@Serializable
private class ErrorResponse(val error: ApiError) {
    @Serializable
    class ApiError(val code: String)
}

internal class RemoteApiFailure(
    val httpStatus: Int?,
    val apiCode: String? = null,
    val networkFailure: Boolean = false,
) : Exception() {
    val isTemporary: Boolean
        get() = networkFailure || httpStatus in 500..599 || (httpStatus in 400..499 && apiCode == "RATE_LIMITED")
}
