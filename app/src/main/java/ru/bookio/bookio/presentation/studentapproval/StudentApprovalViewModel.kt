package ru.bookio.bookio.presentation.studentapproval

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentResult
import ru.bookio.bookio.domain.usecase.DecideStudentRegistration
import ru.bookio.bookio.domain.usecase.LoadPendingStudents

data class StudentApprovalState(
    val students: List<Student> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val confirmation: Student? = null,
    val message: String? = null,
)

sealed interface StudentApprovalIntent {
    data object Retry : StudentApprovalIntent
    data object LoadMore : StudentApprovalIntent
    data class Approve(val student: Student) : StudentApprovalIntent
    data class AskReject(val student: Student) : StudentApprovalIntent
    data object CancelReject : StudentApprovalIntent
    data object Reject : StudentApprovalIntent
    data object DismissMessage : StudentApprovalIntent
}

sealed interface StudentApprovalEffect { data object SignInRequired : StudentApprovalEffect }

class StudentApprovalViewModel(
    private val loadPending: LoadPendingStudents,
    private val decide: DecideStudentRegistration,
) : ViewModel() {
    private val mutableState = MutableStateFlow(StudentApprovalState())
    val state = mutableState.asStateFlow()
    private val effectChannel = Channel<StudentApprovalEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()

    init { load() }

    fun accept(intent: StudentApprovalIntent) {
        when (intent) {
            StudentApprovalIntent.Retry -> load()
            StudentApprovalIntent.LoadMore -> if (state.value.students.size < state.value.total) load(more = true)
            is StudentApprovalIntent.Approve -> submitDecision(intent.student.id, StudentApprovalDecision.APPROVE)
            is StudentApprovalIntent.AskReject -> if (!state.value.busy) mutableState.update { it.copy(confirmation = intent.student) }
            StudentApprovalIntent.CancelReject -> if (!state.value.busy) mutableState.update { it.copy(confirmation = null) }
            StudentApprovalIntent.Reject -> state.value.confirmation?.let { submitDecision(it.id, StudentApprovalDecision.REJECT) }
            StudentApprovalIntent.DismissMessage -> mutableState.update { it.copy(message = null) }
        }
    }

    private fun load(more: Boolean = false) {
        val current = state.value
        if (current.loading || current.loadingMore || current.busy) return
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null) }
        viewModelScope.launch {
            when (val result = loadPending(limit = 20, offset = if (more) current.students.size else 0)) {
                is StudentResult.Success -> mutableState.update {
                    it.copy(students = if (more) it.students + result.value.items else result.value.items, total = result.value.total, loading = false, loadingMore = false)
                }
                is StudentResult.Failure -> {
                    mutableState.update { it.copy(loading = false, loadingMore = false, error = result.error.message()) }
                    if (result.error == StudentError.INVALID_SESSION) effectChannel.send(StudentApprovalEffect.SignInRequired)
                }
            }
        }
    }

    private fun submitDecision(id: UUID, decision: StudentApprovalDecision) {
        if (state.value.busy || state.value.loading || state.value.loadingMore) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val result = decide(id, decision)) {
                is StudentResult.Success -> {
                    val fullName = listOfNotNull(result.value.lastName, result.value.firstName, result.value.middleName).joinToString(" ")
                    mutableState.update { it.copy(busy = false, confirmation = null, message = if (decision == StudentApprovalDecision.APPROVE) "Регистрация одобрена: $fullName" else "Регистрация отклонена: $fullName") }
                    load()
                }
                is StudentResult.Failure -> {
                    mutableState.update { it.copy(busy = false, confirmation = null, message = result.error.message()) }
                    if (result.error == StudentError.INVALID_SESSION) effectChannel.send(StudentApprovalEffect.SignInRequired)
                    if (result.error == StudentError.INVALID_ACCOUNT_STATE || result.error == StudentError.STUDENT_NOT_FOUND) load()
                }
            }
        }
    }
}

private fun StudentError.message(): String = when (this) {
    StudentError.INVALID_SESSION -> "Сессия завершена. Войдите снова."
    StudentError.ACCOUNT_NOT_APPROVED -> "Аккаунт ещё не подтверждён."
    StudentError.FORBIDDEN -> "Недостаточно прав для этого действия."
    StudentError.INVALID_ACCOUNT_STATE, StudentError.STUDENT_NOT_FOUND -> "Состояние заявки изменилось. Список обновлён."
    StudentError.TEMPORARY_FAILURE -> "Нет связи с сервером. Проверьте подключение и повторите попытку."
    else -> "Не удалось выполнить действие. Попробуйте ещё раз."
}
