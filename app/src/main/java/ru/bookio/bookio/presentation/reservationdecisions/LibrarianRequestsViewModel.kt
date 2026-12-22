package ru.bookio.bookio.presentation.reservationdecisions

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
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.*

enum class RequestPage { LIST, DETAIL, APPROVE, REJECT, CANCEL }
data class LibrarianRequestsState(
    val items: List<LibrarianReservation> = emptyList(), val filter: ReservationStatus? = ReservationStatus.PROCESSING,
    val selected: LibrarianReservation? = null, val page: RequestPage = RequestPage.LIST,
    val duration: LoanDuration = LoanDuration.DAYS_14, val reason: String = "",
    val loading: Boolean = false, val busy: Boolean = false, val hasMore: Boolean = false,
    val error: ReservationError? = null, val refreshRequired: Boolean = false, val notice: Int? = null,
)
sealed interface LibrarianRequestsIntent {
    data class Filter(val status: ReservationStatus?) : LibrarianRequestsIntent
    data object Reload : LibrarianRequestsIntent
    data object OpenList : LibrarianRequestsIntent
    data object LoadMore : LibrarianRequestsIntent
    data class Open(val id: UUID) : LibrarianRequestsIntent
    data object Back : LibrarianRequestsIntent
    data object AskApprove : LibrarianRequestsIntent
    data object AskReject : LibrarianRequestsIntent
    data object AskCancel : LibrarianRequestsIntent
    data class Duration(val value: LoanDuration) : LibrarianRequestsIntent
    data class Reason(val value: String) : LibrarianRequestsIntent
    data object Confirm : LibrarianRequestsIntent
    data object RefreshDetail : LibrarianRequestsIntent
    data object Issue : LibrarianRequestsIntent
    data object Return : LibrarianRequestsIntent
}
sealed interface LibrarianRequestsEffect { data object SignInRequired : LibrarianRequestsEffect }

@HiltViewModel
class LibrarianRequestsViewModel @Inject constructor(private val list: ListReservations, private val get: GetReservation,
    private val approve: ApproveReservation, private val reject: RejectReservation, private val cancel: CancelReservation,
    private val issue: IssueReservation, private val complete: CompleteReservation) : ViewModel() {
    private val mutableState = MutableStateFlow(LibrarianRequestsState())
    val state = mutableState.asStateFlow()
    private val effectChannel = Channel<LibrarianRequestsEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()
    init { load() }

    fun accept(intent: LibrarianRequestsIntent) { when (intent) {
        is LibrarianRequestsIntent.Filter -> if (!state.value.loading && !state.value.busy) { mutableState.update { it.copy(filter = intent.status, page = RequestPage.LIST) }; load() }
        LibrarianRequestsIntent.Reload -> load()
        LibrarianRequestsIntent.OpenList -> if (!state.value.busy) { mutableState.update { it.copy(page = RequestPage.LIST, selected = null, error = null, refreshRequired = false, notice = null) }; load() }
        LibrarianRequestsIntent.LoadMore -> if (state.value.hasMore) load(true)
        is LibrarianRequestsIntent.Open -> { mutableState.update { it.copy(notice = null) }; open(intent.id) }
        LibrarianRequestsIntent.Back -> if (!state.value.busy) { val toList = state.value.page == RequestPage.DETAIL; mutableState.update { it.copy(page = if (toList) RequestPage.LIST else RequestPage.DETAIL, error = null) }; if (toList) load() }
        LibrarianRequestsIntent.AskApprove -> state.value.selected?.let { book -> mutableState.update { it.copy(page = RequestPage.APPROVE, duration = book.reservation.requestedDurationDays, error = null) } }
        LibrarianRequestsIntent.AskReject -> mutableState.update { it.copy(page = RequestPage.REJECT, reason = "", error = null) }
        LibrarianRequestsIntent.AskCancel -> mutableState.update { it.copy(page = RequestPage.CANCEL, error = null) }
        is LibrarianRequestsIntent.Duration -> mutableState.update { it.copy(duration = intent.value) }
        is LibrarianRequestsIntent.Reason -> mutableState.update { it.copy(reason = intent.value.take(500)) }
        LibrarianRequestsIntent.Confirm -> decide()
        LibrarianRequestsIntent.RefreshDetail -> state.value.selected?.let { open(it.reservation.id) }
        LibrarianRequestsIntent.Issue -> circulate(returning = false)
        LibrarianRequestsIntent.Return -> circulate(returning = true)
    } }

    private fun load(more: Boolean = false) {
        if (state.value.loading || state.value.busy) return
        val s = state.value; val offset = if (more) s.items.size else 0
        mutableState.update { it.copy(loading = true, error = null, items = if (more) it.items else emptyList()) }
        viewModelScope.launch { when (val result = list(LibrarianReservationsQuery(status = s.filter, offset = offset))) {
            is ReservationResult.Success -> mutableState.update { val items = if (more) it.items + result.value.items else result.value.items; it.copy(items = items, loading = false, hasMore = items.size < result.value.total && result.value.items.isNotEmpty()) }
            is ReservationResult.Failure -> { mutableState.update { it.copy(loading = false, error = result.error) }; signInIfNeeded(result.error) }
        } }
    }
    private fun circulate(returning: Boolean) {
        val s = state.value
        val reservation = s.selected?.reservation ?: return
        if (s.busy || s.refreshRequired || s.page != RequestPage.DETAIL) return
        if (returning && reservation.status !in setOf(ReservationStatus.ISSUED, ReservationStatus.OVERDUE)) return
        if (!returning && reservation.status != ReservationStatus.APPROVED) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = if (returning) complete(reservation.id) else issue(reservation.id)
            when (result) {
                is ReservationResult.Success -> mutableState.update { it.copy(selected = result.value, busy = false, page = RequestPage.DETAIL, error = null, refreshRequired = false) }
                is ReservationResult.Failure -> {
                    val refresh = result.error in setOf(ReservationError.INVALID_RESERVATION_STATE, ReservationError.PICKUP_EXPIRED, ReservationError.TEMPORARY_FAILURE)
                    mutableState.update { it.copy(busy = false, error = result.error, refreshRequired = refresh, notice = when (result.error) { ReservationError.PICKUP_EXPIRED -> R.string.ui_srok_polucheniya_istyok_sostoyanie_zayavki_obnovleno; ReservationError.INVALID_RESERVATION_STATE -> R.string.ui_sostoyanie_zayavki_izmenilos_dannye_obnovleny; else -> null }) }
                    signInIfNeeded(result.error)
                    if (result.error == ReservationError.INVALID_RESERVATION_STATE || result.error == ReservationError.PICKUP_EXPIRED) open(reservation.id)
                }
            }
        }
    }
    private fun open(id: UUID) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { when (val result = get(id)) {
            is ReservationResult.Success -> {
                val detail = result.value as? LibrarianReservation
                if (detail != null) mutableState.update { it.copy(selected = detail, page = RequestPage.DETAIL, busy = false, refreshRequired = false, error = null) }
                else mutableState.update { it.copy(busy = false, error = ReservationError.UNKNOWN) }
            }
            is ReservationResult.Failure -> { mutableState.update { it.copy(busy = false, error = result.error, refreshRequired = it.selected != null) }; signInIfNeeded(result.error) }
        } }
    }
    private fun decide() {
        val s = state.value; val id = s.selected?.reservation?.id ?: return
        if (s.busy || s.refreshRequired) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result: ReservationResult<out ReservationDetails> = when (s.page) {
                RequestPage.APPROVE -> approve(ApproveReservationParams(id, s.duration))
                RequestPage.REJECT -> reject(RejectReservationParams(id, s.reason.trim().ifEmpty { null }))
                RequestPage.CANCEL -> cancel(id)
                else -> { mutableState.update { it.copy(busy = false) }; return@launch }
            }
            when (result) {
                is ReservationResult.Success -> {
                    val detail = result.value as? LibrarianReservation
                    if (detail != null) mutableState.update { it.copy(selected = detail, busy = false, page = RequestPage.DETAIL, error = null, refreshRequired = false) }
                    else mutableState.update { it.copy(busy = false, error = ReservationError.UNKNOWN, refreshRequired = true) }
                }
                is ReservationResult.Failure -> {
                    val needsRefresh = result.error in setOf(ReservationError.INVALID_RESERVATION_STATE, ReservationError.PICKUP_EXPIRED, ReservationError.TEMPORARY_FAILURE)
                    mutableState.update { it.copy(busy = false, error = result.error, refreshRequired = needsRefresh) }
                    signInIfNeeded(result.error)
                    if (result.error == ReservationError.INVALID_RESERVATION_STATE || result.error == ReservationError.PICKUP_EXPIRED) open(id)
                }
            }
        }
    }
    private suspend fun signInIfNeeded(error: ReservationError) { if (error == ReservationError.INVALID_SESSION) effectChannel.send(LibrarianRequestsEffect.SignInRequired) }
}
