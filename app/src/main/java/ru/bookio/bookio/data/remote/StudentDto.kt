package ru.bookio.bookio.data.remote

import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.MiddleNamePatch
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.model.StudentProfilePatch

@Serializable
internal class StudentResponse(
    val id: String,
    val login: String,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val grade: Int,
    val classLetter: String,
    val role: String,
    val status: String,
    val hasOverdue: Boolean,
) {
    fun toDomain(): Student {
        require(role == "STUDENT")
        val studentId = UUID.fromString(id)
        require(studentId.toString().equals(id, ignoreCase = true))
        return Student(
            studentId, login, lastName, firstName, middleName, grade, classLetter,
            AccountStatus.valueOf(status), hasOverdue,
        )
    }
}

@Serializable
internal class StudentListResponse(
    val items: List<StudentResponse>,
    val total: Long,
    val limit: Int,
    val offset: Int,
) {
    fun toDomain(): StudentPage {
        require(total in 0..Int.MAX_VALUE.toLong())
        return StudentPage(items.map(StudentResponse::toDomain), total.toInt(), limit, offset)
    }
}

@Serializable
internal class UpdateStudentStatusRequest(val status: String)

internal fun StudentProfilePatch.toRequest() = buildJsonObject {
    lastName?.let { put("lastName", it) }
    firstName?.let { put("firstName", it) }
    if (middleName is MiddleNamePatch.Set) {
        val value = middleName.value
        if (value == null) put("middleName", JsonNull) else put("middleName", value)
    }
    grade?.let { put("grade", it) }
    classLetter?.let { put("classLetter", it) }
}
