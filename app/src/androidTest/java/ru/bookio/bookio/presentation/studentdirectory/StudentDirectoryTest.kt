package ru.bookio.bookio.presentation.studentdirectory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentResult
import ru.bookio.bookio.domain.usecase.GetStudent
import ru.bookio.bookio.domain.usecase.ListStudents
import ru.bookio.bookio.domain.usecase.UpdateStudent
import ru.bookio.bookio.fixtures.FakeStudentRepository
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class StudentDirectoryTest {
    private val repository = FakeStudentRepository()
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(8_000.milliseconds) { while (!condition()) delay(
        20.milliseconds
    ) }
    private suspend fun createVm(): StudentDirectoryViewModel {
        lateinit var vm: StudentDirectoryViewModel
        onMain { vm = StudentDirectoryViewModel(ListStudents(repository), GetStudent(repository), UpdateStudent(repository)) }
        waitUntil { !vm.state.value.loading && vm.state.value.pendingCount != null }
        return vm
    }

    @Test fun overdueFilterLoadsOnlyMatchingActiveStudents() = runBlocking {
        val vm = createVm()
        assertTrue(vm.state.value.students.all { it.status == AccountStatus.ACTIVE })
        onMain { vm.accept(StudentDirectoryIntent.SetOverdue(true)) }
        waitUntil { !vm.state.value.loading && vm.state.value.overdueOnly }
        assertTrue(vm.state.value.students.isNotEmpty())
        assertTrue(vm.state.value.students.all { it.hasOverdue && it.status == AccountStatus.ACTIVE })
    }

    @Test fun editSavesClassAndClearsMiddleNameAfterRetry() = runBlocking {
        val vm = createVm()
        val student = vm.state.value.students.first()
        onMain { vm.accept(StudentDirectoryIntent.OpenStudent(student.id)) }
        waitUntil { vm.state.value.page == DirectoryPage.DETAIL && !vm.state.value.busy }
        onMain { vm.accept(StudentDirectoryIntent.Edit); vm.accept(StudentDirectoryIntent.ChangeForm(vm.state.value.form.copy(grade = "10", classLetter = "Б", middleName = ""))) }
        repository.failNext(StudentError.TEMPORARY_FAILURE)
        onMain { vm.accept(StudentDirectoryIntent.Save) }
        waitUntil { vm.state.value.error != null && !vm.state.value.busy }
        assertEquals(DirectoryPage.EDIT, vm.state.value.page)
        onMain { vm.accept(StudentDirectoryIntent.Save) }
        waitUntil { vm.state.value.page == DirectoryPage.DETAIL && !vm.state.value.busy }
        val saved = (GetStudent(repository)(student.id) as StudentResult.Success).value
        assertEquals(10, saved.grade)
        assertEquals("Б", saved.classLetter)
        assertNull(saved.middleName)
        assertEquals(student.login, saved.login)
    }
}
