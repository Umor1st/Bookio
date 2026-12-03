package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.model.StudentProfilePatch

data class StudentDirectoryQuery(
    val accountStatus: AccountStatus? = null,
    val grade: Int? = null,
    val classLetter: String? = null,
    val overdueOnly: Boolean = false,
    val limit: Int = 20,
    val offset: Int = 0,
)

interface StudentDirectoryRepository {
    suspend fun listStudents(query: StudentDirectoryQuery): StudentResult<StudentPage>

    suspend fun getStudent(studentId: UUID): StudentResult<Student>

    suspend fun updateStudent(studentId: UUID, patch: StudentProfilePatch): StudentResult<Student>
}
