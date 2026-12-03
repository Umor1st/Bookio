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
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery

internal class StudentRemoteDataSource(private val client: HttpClient, origin: String) {
    private val studentsUrl = "$origin/api/v1/students"

    suspend fun list(token: String, query: StudentDirectoryQuery): StudentPage =
        request(HttpStatusCode.OK, {
            client.get(studentsUrl) {
                bearerAuth(token)
                parameter("accountStatus", query.accountStatus?.name)
                parameter("grade", query.grade)
                parameter("classLetter", query.classLetter)
                if (query.overdueOnly) parameter("overdueOnly", true)
                parameter("limit", query.limit)
                parameter("offset", query.offset)
            }
        }) { body<StudentListResponse>().toDomain() }

    suspend fun get(token: String, studentId: UUID): Student =
        request(HttpStatusCode.OK, {
            client.get("$studentsUrl/$studentId") { bearerAuth(token) }
        }) { body<StudentResponse>().toDomain() }

    suspend fun update(token: String, studentId: UUID, patch: StudentProfilePatch): Student =
        request(HttpStatusCode.OK, {
            client.patch("$studentsUrl/$studentId") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(patch.toRequest())
            }
        }) { body<StudentResponse>().toDomain() }

    suspend fun updateStatus(token: String, studentId: UUID, decision: StudentApprovalDecision): Student =
        request(HttpStatusCode.OK, {
            client.patch("$studentsUrl/$studentId/status") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(UpdateStudentStatusRequest(decision.status.name))
            }
        }) { body<StudentResponse>().toDomain() }
}
