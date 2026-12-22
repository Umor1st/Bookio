package ru.bookio.bookio.fixtures

import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.MiddleNamePatch
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentPage
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery
import ru.bookio.bookio.domain.repository.StudentDirectoryRepository
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentRepository
import ru.bookio.bookio.domain.repository.StudentResult

class FakeStudentRepository(students: List<Student> = defaultFakeStudents()) :
    StudentRepository, StudentDirectoryRepository {
    private val studentsById = students.associateBy { it.id }.toMutableMap()
    private val mutex = Mutex()
    private var nextError: StudentError? = null

    suspend fun failNext(error: StudentError = StudentError.TEMPORARY_FAILURE) {
        mutex.withLock { nextError = error }
    }

    override suspend fun listStudents(query: StudentListQuery): StudentResult<StudentPage> =
        listStudents(StudentDirectoryQuery(accountStatus = query.accountStatus, limit = query.limit, offset = query.offset))

    override suspend fun listStudents(query: StudentDirectoryQuery): StudentResult<StudentPage> =
        mutex.withLock {
            takeFailure()?.let { return@withLock it }
            val rawClassLetter = query.classLetter
            val classLetter = rawClassLetter?.trim()?.lowercase()
            if (query.limit !in 1..100 || query.offset < 0 ||
                query.grade?.let { it !in 1..11 } == true ||
                (rawClassLetter != null &&
                    (rawClassLetter.codePointCount(0, rawClassLetter.length) !in 1..5 || classLetter.isNullOrEmpty()))
            ) {
                return@withLock StudentResult.Failure(StudentError.INVALID_DATA)
            }

            val matches = studentsById.values
                .filter { query.accountStatus == null || it.status == query.accountStatus }
                .filter { query.grade == null || it.grade == query.grade }
                .filter { classLetter == null || it.classLetter.lowercase() == classLetter }
                .filter { !query.overdueOnly || it.hasOverdue }
                .sortedWith(studentOrder)
            StudentResult.Success(
                StudentPage(matches.drop(query.offset).take(query.limit), matches.size, query.limit, query.offset),
            )
        }

    override suspend fun getStudent(studentId: UUID): StudentResult<Student> = mutex.withLock {
        takeFailure()?.let { return@withLock it }
        val student = studentsById[studentId]
            ?: return@withLock StudentResult.Failure(StudentError.STUDENT_NOT_FOUND)
        StudentResult.Success(student)
    }

    override suspend fun updateStudent(studentId: UUID, patch: StudentProfilePatch): StudentResult<Student> =
        mutex.withLock {
            takeFailure()?.let { return@withLock it }
            val lastName = patch.lastName?.trim()
            val firstName = patch.firstName?.trim()
            val classLetter = patch.classLetter?.trim()
            val grade = patch.grade
            val middleName = patch.middleName
            val newMiddleName = (middleName as? MiddleNamePatch.Set)?.value?.trim()?.ifEmpty { null }
            val hasChanges = lastName != null || firstName != null || classLetter != null ||
                grade != null || middleName is MiddleNamePatch.Set

            if (!hasChanges ||
                lastName?.let { it.length !in 1..100 } == true ||
                firstName?.let { it.length !in 1..100 } == true ||
                newMiddleName?.let { it.length > 100 } == true ||
                classLetter?.let { it.length !in 1..5 } == true ||
                grade?.let { it !in 1..11 } == true
            ) {
                return@withLock StudentResult.Failure(StudentError.INVALID_DATA)
            }

            val student = studentsById[studentId]
                ?: return@withLock StudentResult.Failure(StudentError.STUDENT_NOT_FOUND)
            val updated = student.copy(
                lastName = lastName ?: student.lastName,
                firstName = firstName ?: student.firstName,
                middleName = if (middleName is MiddleNamePatch.Set) newMiddleName else student.middleName,
                grade = grade ?: student.grade,
                classLetter = classLetter ?: student.classLetter,
            )
            studentsById[studentId] = updated
            StudentResult.Success(updated)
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
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000004"),
        login = "volkova8a",
        lastName = "Волкова",
        firstName = "Мария",
        middleName = "Олеговна",
        grade = 8,
        classLetter = "а",
        status = AccountStatus.ACTIVE,
        hasOverdue = true,
    ),
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000005"),
        login = "smirnov8b",
        lastName = "Смирнов",
        firstName = "Лев",
        middleName = null,
        grade = 8,
        classLetter = "Б",
        status = AccountStatus.ACTIVE,
        hasOverdue = false,
    ),
    Student(
        id = UUID.fromString("20000000-0000-4000-8000-000000000006"),
        login = "orlova9a",
        lastName = "Орлова",
        firstName = "Елена",
        middleName = null,
        grade = 9,
        classLetter = "А",
        status = AccountStatus.REJECTED,
        hasOverdue = false,
    ),
)
