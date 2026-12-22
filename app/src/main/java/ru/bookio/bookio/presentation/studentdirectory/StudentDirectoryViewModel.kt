package ru.bookio.bookio.presentation.studentdirectory

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.*

enum class DirectoryPage { LIST, FILTERS, DETAIL, EDIT }
data class StudentEditForm(val lastName: String = "", val firstName: String = "", val middleName: String = "", val grade: String = "", val classLetter: String = "") {
    fun valid(): Boolean = lastName.trim().length in 1..100 && firstName.trim().length in 1..100 && middleName.trim().length <= 100 && grade.toIntOrNull() in 1..11 && classLetter.trim().length in 1..5 && classLetter.none(Char::isWhitespace)
}
data class StudentDirectoryState(
    val page: DirectoryPage = DirectoryPage.LIST, val students: List<Student> = emptyList(), val selected: Student? = null,
    val status: AccountStatus? = AccountStatus.ACTIVE, val grade: Int? = null, val classLetter: String? = null,
    val overdueOnly: Boolean = false, val loading: Boolean = false, val loadingMore: Boolean = false,
    val busy: Boolean = false, val hasMore: Boolean = false, val error: StudentError? = null,
    val form: StudentEditForm = StudentEditForm(), val pendingCount: Int? = null,
)
sealed interface StudentDirectoryIntent {
    data object Reload : StudentDirectoryIntent
    data object OpenList : StudentDirectoryIntent
    data object LoadMore : StudentDirectoryIntent
    data object OpenFilters : StudentDirectoryIntent
    data class SetFilters(val grade: Int?, val letter: String?, val status: AccountStatus?, val overdue: Boolean) : StudentDirectoryIntent
    data class SetOverdue(val enabled: Boolean) : StudentDirectoryIntent
    data class OpenStudent(val id: UUID) : StudentDirectoryIntent
    data object Back : StudentDirectoryIntent
    data object Edit : StudentDirectoryIntent
    data class ChangeForm(val form: StudentEditForm) : StudentDirectoryIntent
    data object Save : StudentDirectoryIntent
}
sealed interface StudentDirectoryEffect { data object SignInRequired : StudentDirectoryEffect }

@HiltViewModel
class StudentDirectoryViewModel @Inject constructor(private val list: ListStudents, private val get: GetStudent, private val update: UpdateStudent) : ViewModel() {
    private val mutableState = MutableStateFlow(StudentDirectoryState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<StudentDirectoryEffect>(Channel.BUFFERED)
    val effects = channel.receiveAsFlow()
    private var listJob: Job? = null
    init { load(); loadPendingCount() }

    fun accept(intent: StudentDirectoryIntent) { when (intent) {
        StudentDirectoryIntent.Reload -> { if (state.value.page == DirectoryPage.DETAIL) state.value.selected?.let { open(it.id) } else { load(); loadPendingCount() } }
        StudentDirectoryIntent.OpenList -> if (!state.value.busy) { mutableState.update { it.copy(page = DirectoryPage.LIST, error = null) }; load(); loadPendingCount() }
        StudentDirectoryIntent.LoadMore -> if (!state.value.loading && !state.value.loadingMore && state.value.hasMore) load(true)
        StudentDirectoryIntent.OpenFilters -> mutableState.update { it.copy(page = DirectoryPage.FILTERS, error = null) }
        is StudentDirectoryIntent.SetFilters -> { mutableState.update { it.copy(grade = intent.grade, classLetter = intent.letter, status = intent.status, overdueOnly = intent.overdue, page = DirectoryPage.LIST, error = null) }; load() }
        is StudentDirectoryIntent.SetOverdue -> { mutableState.update { it.copy(overdueOnly = intent.enabled) }; load() }
        is StudentDirectoryIntent.OpenStudent -> open(intent.id)
        StudentDirectoryIntent.Back -> if (!state.value.busy) { val fromDetail = state.value.page == DirectoryPage.DETAIL; mutableState.update { it.copy(page = if (it.page == DirectoryPage.EDIT) DirectoryPage.DETAIL else DirectoryPage.LIST, error = null) }; if (fromDetail) load() }
        StudentDirectoryIntent.Edit -> state.value.selected?.let { student -> mutableState.update { it.copy(page = DirectoryPage.EDIT, error = null, form = StudentEditForm(student.lastName, student.firstName, student.middleName.orEmpty(), student.grade.toString(), student.classLetter)) } }
        is StudentDirectoryIntent.ChangeForm -> if (!state.value.busy) mutableState.update { it.copy(form = intent.form) }
        StudentDirectoryIntent.Save -> save()
    } }
    private fun load(more: Boolean = false) {
        if (more && (state.value.loading || state.value.loadingMore)) return
        listJob?.cancel()
        val s = state.value; val offset = if (more) s.students.size else 0
        val query = StudentDirectoryQuery(accountStatus = s.status, grade = s.grade, classLetter = s.classLetter, overdueOnly = s.overdueOnly, offset = offset)
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null, students = if (more) it.students else emptyList(), hasMore = if (more) it.hasMore else false) }
        listJob = viewModelScope.launch { when (val result = list(query)) {
            is StudentResult.Success -> mutableState.update { val students = if (more) it.students + result.value.items else result.value.items; it.copy(students = students, loading = false, loadingMore = false, hasMore = students.size < result.value.total && result.value.items.isNotEmpty()) }
            is StudentResult.Failure -> { mutableState.update { it.copy(loading = false, loadingMore = false, error = result.error) }; signInIfNeeded(result.error) }
        } }
    }
    private fun loadPendingCount() { viewModelScope.launch { when (val result = list(StudentDirectoryQuery(accountStatus = AccountStatus.PENDING, limit = 1))) {
        is StudentResult.Success -> mutableState.update { it.copy(pendingCount = result.value.total) }
        is StudentResult.Failure -> if (result.error == StudentError.INVALID_SESSION) channel.send(StudentDirectoryEffect.SignInRequired)
    } } }
    private fun open(id: UUID) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { when (val result = get(id)) {
            is StudentResult.Success -> mutableState.update { it.copy(selected = result.value, page = DirectoryPage.DETAIL, busy = false) }
            is StudentResult.Failure -> { mutableState.update { it.copy(busy = false, error = result.error) }; signInIfNeeded(result.error) }
        } }
    }
    private fun save() {
        val s = state.value; val student = s.selected ?: return; val form = s.form
        if (s.busy || !form.valid()) return
        val patch = StudentProfilePatch(lastName = form.lastName.trim().takeIf { it != student.lastName }, firstName = form.firstName.trim().takeIf { it != student.firstName }, middleName = if (form.middleName.trim().ifEmpty { null } != student.middleName) MiddleNamePatch.Set(form.middleName.trim().ifEmpty { null }) else MiddleNamePatch.Unchanged, grade = form.grade.toIntOrNull()?.takeIf { it != student.grade }, classLetter = form.classLetter.trim().takeIf { it != student.classLetter })
        if (patch == StudentProfilePatch()) { mutableState.update { it.copy(page = DirectoryPage.DETAIL) }; return }
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { when (val result = update(student.id, patch)) {
            is StudentResult.Success -> mutableState.update { it.copy(selected = result.value, page = DirectoryPage.DETAIL, busy = false) }
            is StudentResult.Failure -> { mutableState.update { it.copy(busy = false, error = result.error) }; signInIfNeeded(result.error) }
        } }
    }
    private suspend fun signInIfNeeded(error: StudentError) { if (error == StudentError.INVALID_SESSION) channel.send(StudentDirectoryEffect.SignInRequired) }
}
