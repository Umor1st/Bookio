package ru.bookio.bookio.data.remote

import java.util.UUID
import kotlinx.serialization.Serializable
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentPage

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
