package ru.bookio.bookio.di

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.MiddleNamePatch
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentResult
import ru.bookio.bookio.domain.usecase.DecideStudentRegistration
import ru.bookio.bookio.domain.usecase.GetStudent
import ru.bookio.bookio.domain.usecase.ListStudents
import ru.bookio.bookio.domain.usecase.LoadPendingStudents
import ru.bookio.bookio.domain.usecase.UpdateStudent
import ru.bookio.bookio.fixtures.FakeStudentRepository

class FakeStudentRepositoryTest {
    @Test fun defaultFixtureLoadsPendingProfilesWithPagination() = runBlocking {
        val repository = FakeStudentRepository()
        val first = success(LoadPendingStudents(repository)(limit = 2))
        val second = success(LoadPendingStudents(repository)(limit = 2, offset = 2))
        val beyond = success(LoadPendingStudents(repository)(offset = Int.MAX_VALUE))

        assertEquals(3, first.total)
        assertEquals(2, first.limit)
        assertEquals(0, first.offset)
        assertEquals(2, second.offset)
        assertEquals(3, second.total)
        assertEquals(listOf(8, 8, 10), (first.items + second.items).map { it.grade })
        val student = first.items.first()
        assertEquals(UUID.fromString("20000000-0000-4000-8000-000000000001"), student.id)
        assertEquals("ivanov8a", student.login)
        assertEquals("Иванов", student.lastName)
        assertEquals("Иван", student.firstName)
        assertEquals("Иванович", student.middleName)
        assertEquals("А", student.classLetter)
        assertEquals(UserRole.STUDENT, student.role)
        assertEquals(AccountStatus.PENDING, student.status)
        assertFalse(student.hasOverdue)
        assertNull(first.items[1].middleName)
        assertTrue(beyond.items.isEmpty())
        assertEquals(3, beyond.total)
    }

    @Test fun emptyListUsesDefaultPaginationAndInvalidPaginationFails() = runBlocking {
        val repository = FakeStudentRepository(emptyList())
        val page = success(LoadPendingStudents(repository)())
        assertTrue(page.items.isEmpty())
        assertEquals(0, page.total)
        assertEquals(20, page.limit)
        assertEquals(0, page.offset)

        val invalidData = StudentResult.Failure(StudentError.INVALID_DATA)
        assertEquals(invalidData, LoadPendingStudents(repository)(limit = 0))
        assertEquals(invalidData, LoadPendingStudents(repository)(limit = 101))
        assertEquals(invalidData, LoadPendingStudents(repository)(offset = -1))
    }

    @Test fun listFiltersByStatusAndSortsCaseInsensitivelyBeforePagination() = runBlocking {
        val first = student("00000000-0000-4000-8000-000000000001")
        val second = student("00000000-0000-4000-8000-000000000002")
            .copy(classLetter = "а", lastName = "иванов", firstName = "иван")
        val approved = first.copy(id = UUID.randomUUID(), status = AccountStatus.ACTIVE, grade = 7)
        val repository = FakeStudentRepository(listOf(second, approved, first))

        val page = success(LoadPendingStudents(repository)(limit = 1, offset = 1))
        assertEquals(listOf(second), page.items)
        assertEquals(2, page.total)
        assertEquals(listOf(approved, first, second), success(repository.listStudents(StudentListQuery())).items)
    }

    @Test fun decisionsUpdateThePendingListAndSupportRepeatsAndConflicts() = runBlocking {
        val repository = FakeStudentRepository()
        val (first, second, third) = success(LoadPendingStudents(repository)()).items
        val decide = DecideStudentRegistration(repository)
        val approve = StudentApprovalDecision.APPROVE
        val reject = StudentApprovalDecision.REJECT
        val conflict = StudentResult.Failure(StudentError.INVALID_ACCOUNT_STATE)

        assertEquals(first.copy(status = AccountStatus.ACTIVE), success(decide(first.id, approve)))
        assertEquals(second.copy(status = AccountStatus.REJECTED), success(decide(second.id, reject)))
        assertEquals(first.copy(status = AccountStatus.ACTIVE), success(decide(first.id, approve)))
        assertEquals(second.copy(status = AccountStatus.REJECTED), success(decide(second.id, reject)))
        assertEquals(conflict, decide(first.id, reject))
        assertEquals(conflict, decide(second.id, approve))
        assertEquals(first.copy(status = AccountStatus.ACTIVE), success(decide(first.id, approve)))
        assertEquals(second.copy(status = AccountStatus.REJECTED), success(decide(second.id, reject)))

        val pending = success(LoadPendingStudents(repository)())
        assertEquals(listOf(third), pending.items)
        assertEquals(1, pending.total)
        assertEquals(
            StudentResult.Failure(StudentError.STUDENT_NOT_FOUND),
            decide(UUID.fromString("00000000-0000-4000-8000-000000000000"), approve),
        )
    }

    @Test fun injectedErrorsAreConsumedOnceAndFailedDecisionsPreserveState() = runBlocking {
        val repository = FakeStudentRepository()
        repository.failNext(StudentError.INVALID_SESSION)
        assertEquals(StudentResult.Failure(StudentError.INVALID_SESSION), LoadPendingStudents(repository)())

        val before = success(LoadPendingStudents(repository)())
        val student = before.items.first()
        repository.failNext()
        assertEquals(
            StudentResult.Failure(StudentError.TEMPORARY_FAILURE),
            DecideStudentRegistration(repository)(student.id, StudentApprovalDecision.REJECT),
        )
        assertEquals(before, success(LoadPendingStudents(repository)()))
        val updated = success(DecideStudentRegistration(repository)(student.id, StudentApprovalDecision.APPROVE))
        assertEquals(AccountStatus.ACTIVE, updated.status)
    }

    @Test fun directoryCombinesFiltersBeforePagination() = runBlocking {
        val repository = FakeStudentRepository()
        val all = success(ListStudents(repository)()).items
        assertEquals(listOf(8, 8, 8, 8, 9, 10), all.map { it.grade })
        assertEquals(AccountStatus.entries.toSet(), all.map { it.status }.toSet())
        val query = StudentDirectoryQuery(
            accountStatus = AccountStatus.ACTIVE,
            grade = 8,
            classLetter = " А ",
            overdueOnly = true,
            limit = 1,
        )
        val debt = all.single { it.hasOverdue }
        val page = success(ListStudents(repository)(query))
        assertEquals(listOf(debt), page.items)
        assertEquals(1, page.total)
        assertEquals(debt, success(GetStudent(repository)(debt.id)))
        val beyond = success(ListStudents(repository)(query.copy(offset = 1)))
        assertTrue(beyond.items.isEmpty())
        assertEquals(1, beyond.total)
        for (miss in listOf(
            query.copy(accountStatus = AccountStatus.PENDING),
            query.copy(grade = 9),
            query.copy(classLetter = "Б"),
        )) {
            assertEquals(0, success(ListStudents(repository)(miss)).total)
        }
        val classOnly = query.copy(accountStatus = null, overdueOnly = false, limit = 20)
        assertEquals(listOf("а", "А", "А"), success(ListStudents(repository)(classOnly)).items.map { it.classLetter })
        assertEquals(all.filter { it.hasOverdue }, success(ListStudents(repository)(StudentDirectoryQuery(overdueOnly = true))).items)
        for (invalid in listOf(query.copy(grade = 0), query.copy(classLetter = "  А   "), query.copy(classLetter = " "))) {
            assertEquals(StudentResult.Failure(StudentError.INVALID_DATA), ListStudents(repository)(invalid))
        }
    }

    @Test fun profilePatchPreservesOmittedFieldsAndCanClearMiddleName() = runBlocking {
        val repository = FakeStudentRepository()
        val debt = success(ListStudents(repository)(StudentDirectoryQuery(overdueOnly = true))).items.single()
        val moved = debt.copy(grade = 10)
        assertEquals(moved, success(UpdateStudent(repository)(debt.id, StudentProfilePatch(grade = 10))))
        assertEquals(moved, success(GetStudent(repository)(debt.id)))
        assertEquals(listOf(moved), success(ListStudents(repository)(StudentDirectoryQuery(grade = 10, overdueOnly = true))).items)

        val cleared = moved.copy(middleName = null)
        for (value in listOf(null, " \t ")) {
            val restored = StudentProfilePatch(middleName = MiddleNamePatch.Set(" Олеговна "))
            assertEquals(moved, success(UpdateStudent(repository)(debt.id, restored)))
            val patch = StudentProfilePatch(middleName = MiddleNamePatch.Set(value))
            assertEquals(cleared, success(UpdateStudent(repository)(debt.id, patch)))
            assertEquals(cleared, success(GetStudent(repository)(debt.id)))
        }

        val pending = success(LoadPendingStudents(repository)()).items.first()
        val renamed = pending.copy(firstName = "Пётр")
        val rename = StudentProfilePatch(firstName = " Пётр ")
        assertEquals(renamed, success(UpdateStudent(repository)(pending.id, rename)))
        assertEquals(renamed.copy(status = AccountStatus.ACTIVE), success(
            DecideStudentRegistration(repository)(pending.id, StudentApprovalDecision.APPROVE),
        ))
        assertEquals(AccountStatus.ACTIVE, success(GetStudent(repository)(pending.id)).status)
    }

    @Test fun directoryFailuresLeaveProfilesIntact() = runBlocking {
        val repository = FakeStudentRepository()
        val student = success(ListStudents(repository)(StudentDirectoryQuery(accountStatus = AccountStatus.REJECTED))).items.single()
        val patch = StudentProfilePatch(classLetter = "Б")
        val missing = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val notFound = StudentResult.Failure(StudentError.STUDENT_NOT_FOUND)
        assertEquals(notFound, GetStudent(repository)(missing))
        assertEquals(notFound, UpdateStudent(repository)(missing, patch))
        assertEquals(StudentResult.Failure(StudentError.INVALID_DATA), UpdateStudent(repository)(student.id, StudentProfilePatch()))
        assertEquals(
            StudentResult.Failure(StudentError.INVALID_DATA),
            UpdateStudent(repository)(student.id, patch.copy(lastName = " ")),
        )
        repository.failNext(StudentError.FORBIDDEN)
        assertEquals(StudentResult.Failure(StudentError.FORBIDDEN), UpdateStudent(repository)(student.id, patch))
        assertEquals(student, success(GetStudent(repository)(student.id)))
        assertEquals(student.copy(classLetter = "Б"), success(UpdateStudent(repository)(student.id, patch)))
    }

    private fun student(id: String) = Student(
        id = UUID.fromString(id), login = id, lastName = "Иванов", firstName = "Иван", middleName = null,
        grade = 8, classLetter = "А", status = AccountStatus.PENDING, hasOverdue = false,
    )

    private fun <T> success(result: StudentResult<T>): T = (result as StudentResult.Success).value
}
