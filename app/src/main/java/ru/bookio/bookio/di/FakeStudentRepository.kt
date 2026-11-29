package ru.bookio.bookio.di

import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentRepository
import ru.bookio.bookio.domain.repository.StudentResult

class FakeStudentRepository(students: List<Student> = defaultFakeStudents()) : StudentRepository {
    private val studentsById = students.associateBy { it.id }.toMutableMap()
    private val mutex = Mutex()
    private var nextError: StudentError? = null

    suspend fun failNext(error: StudentError = StudentError.TEMPORARY_FAILURE) {
        mutex.withLock { nextError = error }
    }

    override suspend fun listStudents(query: StudentListQuery): StudentResult<StudentPage> =
        mutex.withLock {
            takeFailure()?.let { return@withLock it }
            if (query.limit !in 1..100 || query.offset < 0) {
                return@withLock StudentResult.Failure(StudentError.INVALID_DATA)
            }

            val matches = studentsById.values
                .filter { query.accountStatus == null || it.status == query.accountStatus }
                .sortedWith(studentOrder)
            StudentResult.Success(
                StudentPage(matches.drop(query.offset).take(query.limit), matches.size, query.limit, query.offset),
            )
        }

    override suspend fun updateStudentStatus(
        studentId: UUID,
        decision: StudentApprovalDecision,
    ): StudentResult<Student> = mutex.withLock {
        takeFailure()?.let { return@withLock it }
        val student = studentsById[studentId]
            ?: return@withLock StudentResult.Failure(StudentError.STUDENT_NOT_FOUND)
        when (student.status) {
            decision.status -> StudentResult.Success(student)
            AccountStatus.PENDING -> {
                val updated = student.copy(status = decision.status)
                studentsById[studentId] = updated
                StudentResult.Success(updated)
            }
            else -> StudentResult.Failure(StudentError.INVALID_ACCOUNT_STATE)
        }
    }

    private fun takeFailure(): StudentResult.Failure? = nextError?.let { error ->
        nextError = null
        StudentResult.Failure(error)
    }
}

private val studentOrder = compareBy<Student>(
    { it.grade }, { it.classLetter.lowercase() }, { it.lastName.lowercase() },
    { it.firstName.lowercase() }, { it.id.toString() },
)

private fun defaultFakeStudents() = listOf(
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000001"),
        login = "ivanov8a",
        lastName = "Иванов",
        firstName = "Иван",
        middleName = "Иванович",
        grade = 8,
        classLetter = "А",
        status = AccountStatus.PENDING,
        hasOverdue = false,
    ),
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000002"),
        login = "petrova8a",
        lastName = "Петрова",
        firstName = "Анна",
        middleName = null,
        grade = 8,
        classLetter = "А",
        status = AccountStatus.PENDING,
        hasOverdue = false,
    ),
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000003"),
        login = "sidorov10b",
        lastName = "Сидоров",
        firstName = "Олег",
        middleName = null,
        grade = 10,
        classLetter = "Б",
        status = AccountStatus.PENDING,
        hasOverdue = false,
    ),
)
