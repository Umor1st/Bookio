package ru.bookio.bookio.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.util.UUID
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.repository.StudentListQuery

internal class StudentRemoteDataSource(private val client: HttpClient, origin: String) {
    private val studentsUrl = "$origin/api/v1/students"

    suspend fun list(token: String, query: StudentListQuery): StudentPage =
        request(HttpStatusCode.OK, {
            client.get(studentsUrl) {
                bearerAuth(token)
                parameter("accountStatus", query.accountStatus?.name)
                parameter("limit", query.limit)
                parameter("offset", query.offset)
            }
        }) { body<StudentListResponse>().toDomain() }

    suspend fun updateStatus(token: String, studentId: UUID, decision: StudentApprovalDecision): Student =
        request(HttpStatusCode.OK, {
            client.patch("$studentsUrl/$studentId/status") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(UpdateStudentStatusRequest(decision.status.name))
            }
        }) { body<StudentResponse>().toDomain() }
}
