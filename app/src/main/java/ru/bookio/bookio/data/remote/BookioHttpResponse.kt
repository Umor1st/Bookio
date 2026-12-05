package ru.bookio.bookio.data.remote

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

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
            val error = response.body<ErrorResponse>().error
            throw RemoteApiFailure(status, error.code, details = error.details)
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
    class ApiError(val code: String, val details: JsonElement? = null)
}

internal class RemoteApiFailure(
    val httpStatus: Int?,
    val apiCode: String? = null,
    val networkFailure: Boolean = false,
    val details: JsonElement? = null,
) : Exception() {
    val isInvalidSession: Boolean get() = httpStatus == 401 && apiCode == "INVALID_SESSION"
    val isAccountNotApproved: Boolean get() = httpStatus == 403 && apiCode == "ACCOUNT_NOT_APPROVED"

    val isTemporary: Boolean
        get() = networkFailure || httpStatus in 500..599 || (httpStatus in 400..499 && apiCode == "RATE_LIMITED")
}

internal fun parseApiUuid(value: String): UUID {
    val id = UUID.fromString(value)
    require(id.toString().equals(value, ignoreCase = true))
    return id
}
