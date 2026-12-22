package ru.bookio.bookio.presentation.studentapproval

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.bookio.bookio.R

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
    val error: Int? = null,
    val confirmation: Student? = null,
    val message: StudentApprovalMessage? = null,
)

data class StudentApprovalMessage(val textRes: Int, val studentName: String? = null)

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

@HiltViewModel
class StudentApprovalViewModel @Inject constructor(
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
                    val textRes = if (decision == StudentApprovalDecision.APPROVE) R.string.student_approval_accepted else R.string.student_approval_rejected
                    mutableState.update { it.copy(busy = false, confirmation = null, message = StudentApprovalMessage(textRes, fullName)) }
                    load()
                }
                is StudentResult.Failure -> {
                    mutableState.update { it.copy(busy = false, confirmation = null, message = StudentApprovalMessage(result.error.message())) }
                    if (result.error == StudentError.INVALID_SESSION) effectChannel.send(StudentApprovalEffect.SignInRequired)
                    if (result.error == StudentError.INVALID_ACCOUNT_STATE || result.error == StudentError.STUDENT_NOT_FOUND) load()
                }
            }
        }
    }
}

private fun StudentError.message(): Int = when (this) {
    StudentError.INVALID_SESSION -> R.string.ui_sessiya_zavershena_voydite_snova
    StudentError.ACCOUNT_NOT_APPROVED -> R.string.ui_akkaunt_eschyo_ne_podtverzhdyon
    StudentError.FORBIDDEN -> R.string.ui_nedostatochno_prav_dlya_etogo_deystviya
    StudentError.INVALID_ACCOUNT_STATE, StudentError.STUDENT_NOT_FOUND -> R.string.ui_sostoyanie_zayavki_izmenilos_spisok_obnovlyon
    StudentError.TEMPORARY_FAILURE -> R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit_2
    else -> R.string.ui_ne_udalos_vypolnit_deystvie_poprobuyte_eschyo_raz
}
