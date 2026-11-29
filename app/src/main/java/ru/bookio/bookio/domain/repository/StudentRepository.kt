package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentPage

data class StudentListQuery(
    val accountStatus: AccountStatus? = null,
    val limit: Int = 20,
    val offset: Int = 0,
)

sealed interface StudentResult<out T> {
    data class Success<T>(val value: T) : StudentResult<T>
    data class Failure(val error: StudentError) : StudentResult<Nothing>
}

enum class StudentError {
    INVALID_DATA,
    INVALID_SESSION,
    FORBIDDEN,
    ACCOUNT_NOT_APPROVED,
    STUDENT_NOT_FOUND,
    INVALID_ACCOUNT_STATE,
    TEMPORARY_FAILURE,
    UNKNOWN,
}

interface StudentRepository {
    suspend fun listStudents(query: StudentListQuery): StudentResult<StudentPage>

    suspend fun updateStudentStatus(
        studentId: UUID,
        decision: StudentApprovalDecision,
    ): StudentResult<Student>
}
