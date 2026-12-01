package ru.bookio.bookio.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.util.UUID
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.ReservationDetails
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery

internal class ReservationRemoteDataSource(private val client: HttpClient, origin: String) {
    private val reservationsUrl = "$origin/api/v1/reservations"

    suspend fun create(token: String, params: CreateReservationParams): StudentReservation =
        request(HttpStatusCode.Created, {
            client.post(reservationsUrl) {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(CreateReservationRequest(params.bookId.toString(), params.requestedDurationDays.days))
            }
        }) { body<ReservationResponse>().toStudent() }

    suspend fun listMy(token: String, query: MyReservationsQuery): ReservationPage<StudentReservation> =
        request(HttpStatusCode.OK, {
            client.get("$reservationsUrl/my") {
                bearerAuth(token)
                parameter("group", query.group.name.lowercase())
                parameter("limit", query.limit)
                parameter("offset", query.offset)
            }
        }) { body<ReservationPageResponse>().toDomain(ReservationResponse::toStudent) }

    suspend fun list(token: String, query: LibrarianReservationsQuery): ReservationPage<LibrarianReservation> =
        request(HttpStatusCode.OK, {
            client.get(reservationsUrl) {
                bearerAuth(token)
                parameter("status", query.status?.name)
                parameter("limit", query.limit)
                parameter("offset", query.offset)
            }
        }) { body<ReservationPageResponse>().toDomain(ReservationResponse::toLibrarian) }

    suspend fun get(token: String, id: UUID): ReservationDetails =
        request(HttpStatusCode.OK, {
            client.get("$reservationsUrl/$id") { bearerAuth(token) }
        }) { body<ReservationResponse>().toDetails() }
}
