package ru.bookio.bookio.presentation.reservations

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.GetReservation
import kotlin.time.Duration.Companion.milliseconds

data class ReservationState(
    val book: BookSummary? = null,
    val duration: LoanDuration = LoanDuration.DAYS_14,
    val submitting: Boolean = false,
    val error: ReservationError? = null,
    val uncertain: Boolean = false,
    val created: StudentReservation? = null,
    val group: ReservationGroup = ReservationGroup.ACTIVE,
    val items: List<StudentReservation> = emptyList(),
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val selected: StudentReservation? = null,
    val confirmingCancel: Boolean = false, val actionBusy: Boolean = false, val actionError: ReservationError? = null, val refreshRequired: Boolean = false,
)

sealed interface ReservationIntent {
    data class OpenCreate(val book: BookSummary) : ReservationIntent
    data class SelectDuration(val duration: LoanDuration) : ReservationIntent
    data object Submit : ReservationIntent
    data object CloseCreate : ReservationIntent
    data class Load(val group: ReservationGroup) : ReservationIntent
    data object LoadMore : ReservationIntent
    data class OpenDetails(val item: StudentReservation) : ReservationIntent
    data object CloseDetails : ReservationIntent
    data object AskCancel : ReservationIntent
    data object DismissCancel : ReservationIntent
    data object ConfirmCancel : ReservationIntent
    data object RefreshSelected : ReservationIntent
}
sealed interface ReservationEffect {
    data object SignInRequired : ReservationEffect
    data object Created : ReservationEffect
}

@HiltViewModel
class ReservationViewModel @Inject constructor(private val create: CreateReservation, private val list: ListMyReservations, private val cancel: CancelReservation, private val get: GetReservation) : ViewModel() {
    private val mutableState = MutableStateFlow(ReservationState())
    val state = mutableState.asStateFlow()
    private val effectChannel = Channel<ReservationEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()
    private val mutableIssuedBooks = MutableStateFlow<Set<UUID>>(emptySet())
    val issuedBooks = mutableIssuedBooks.asStateFlow()
    private val mutableRequestedBooks = MutableStateFlow<Set<UUID>>(emptySet())
    val requestedBooks = mutableRequestedBooks.asStateFlow()
    private val mutableIssuedBooksStatus = MutableStateFlow<IssuedBooksStatus>(IssuedBooksStatus.Loading)
    val issuedBooksStatus = mutableIssuedBooksStatus.asStateFlow()
    private var issuedBooksJob: Job? = null
    private var successMessageJob: Job? = null

    fun refreshIssuedBooks() {
        issuedBooksJob?.cancel()
        mutableIssuedBooksStatus.value = IssuedBooksStatus.Loading
        issuedBooksJob = viewModelScope.launch {
            var offset = 0
            val issued = mutableSetOf<UUID>()
            val requested = mutableSetOf<UUID>()
            while (true) {
                when (val result = list(MyReservationsQuery(group = ReservationGroup.ACTIVE, offset = offset))) {
                    is ReservationResult.Failure -> {
                        mutableIssuedBooksStatus.value = IssuedBooksStatus.Error
                        if (result.error == ReservationError.INVALID_SESSION) effectChannel.send(ReservationEffect.SignInRequired)
                        return@launch
                    }
                    is ReservationResult.Success -> {
                        val page = result.value
                        issued += page.items.filter { it.reservation.status == ReservationStatus.ISSUED || it.reservation.status == ReservationStatus.OVERDUE }.map { it.reservation.bookId }
                        requested += page.items.filter { it.reservation.status == ReservationStatus.PROCESSING || it.reservation.status == ReservationStatus.APPROVED }.map { it.reservation.bookId }
                        offset += page.items.size
                        if (page.items.isEmpty() || offset >= page.total) break
                    }
                }
            }
            mutableIssuedBooks.value = issued
            mutableRequestedBooks.value = requested
            mutableIssuedBooksStatus.value = IssuedBooksStatus.Ready
        }
    }

    fun accept(intent: ReservationIntent) {
        when (intent) {
            is ReservationIntent.OpenCreate -> mutableState.update { it.copy(book = intent.book, duration = LoanDuration.DAYS_14, error = null, uncertain = false, created = null) }
            is ReservationIntent.SelectDuration -> if (!state.value.submitting) mutableState.update { it.copy(duration = intent.duration) }
            ReservationIntent.CloseCreate -> if (!state.value.submitting) mutableState.update { it.copy(book = null, error = null, uncertain = false) }
            ReservationIntent.Submit -> submit()
            is ReservationIntent.Load -> load(intent.group)
            ReservationIntent.LoadMore -> if (!state.value.loading && state.value.hasMore) load(state.value.group, true)
            is ReservationIntent.OpenDetails -> mutableState.update { it.copy(selected = intent.item) }
            ReservationIntent.CloseDetails -> if (!state.value.actionBusy) mutableState.update { it.copy(selected = null, confirmingCancel = false, actionError = null, refreshRequired = false) }
            ReservationIntent.AskCancel -> mutableState.update { it.copy(confirmingCancel = true, actionError = null) }
            ReservationIntent.DismissCancel -> if (!state.value.actionBusy) mutableState.update { it.copy(confirmingCancel = false, actionError = null) }
            ReservationIntent.ConfirmCancel -> cancelSelected()
            ReservationIntent.RefreshSelected -> refreshSelected()
        }
    }

    private fun cancelSelected() {
        val s = state.value; val item = s.selected ?: return
        if (s.actionBusy || s.refreshRequired) return
        mutableState.update { it.copy(actionBusy = true, actionError = null) }
        viewModelScope.launch { when (val result = cancel(item.reservation.id)) {
            is ReservationResult.Success -> {
                val updated = result.value as? StudentReservation
                if (updated != null) mutableState.update { it.copy(selected = updated, confirmingCancel = false, actionBusy = false, items = it.items.filterNot { old -> old.reservation.id == updated.reservation.id }, actionError = null) }
                else mutableState.update { it.copy(actionBusy = false, actionError = ReservationError.UNKNOWN, refreshRequired = true) }
            }
            is ReservationResult.Failure -> {
                val refresh = result.error in setOf(ReservationError.INVALID_RESERVATION_STATE, ReservationError.PICKUP_EXPIRED, ReservationError.TEMPORARY_FAILURE)
                mutableState.update { it.copy(actionBusy = false, actionError = result.error, refreshRequired = refresh) }
                if (result.error == ReservationError.INVALID_SESSION) effectChannel.send(ReservationEffect.SignInRequired)
                if (result.error == ReservationError.INVALID_RESERVATION_STATE || result.error == ReservationError.PICKUP_EXPIRED) refreshSelected()
            }
        } }
    }
    private fun refreshSelected() {
        val id = state.value.selected?.reservation?.id ?: return
        if (state.value.actionBusy) return
        mutableState.update { it.copy(actionBusy = true) }
        viewModelScope.launch { when (val result = get(id)) {
            is ReservationResult.Success -> {
                val updated = result.value as? StudentReservation
                if (updated != null) mutableState.update { it.copy(selected = updated, actionBusy = false, confirmingCancel = false, actionError = null, refreshRequired = false, items = it.items.map { old -> if (old.reservation.id == id) updated else old }) }
                else mutableState.update { it.copy(actionBusy = false, actionError = ReservationError.UNKNOWN, refreshRequired = true) }
            }
            is ReservationResult.Failure -> { mutableState.update { it.copy(actionBusy = false, actionError = result.error, refreshRequired = true) }; if (result.error == ReservationError.INVALID_SESSION) effectChannel.send(ReservationEffect.SignInRequired) }
        } }
    }

    private fun submit() {
        val s = state.value
        val book = s.book ?: return
        if (s.submitting || s.uncertain) return
        mutableState.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            when (val result = create(CreateReservationParams(book.id, s.duration))) {
                is ReservationResult.Success -> {
                    successMessageJob?.cancel()
                    mutableState.update { it.copy(submitting = false, created = result.value, book = null) }
                    successMessageJob = viewModelScope.launch {
                        delay(30_000.milliseconds)
                        mutableState.update { it.copy(created = null) }
                    }
                    effectChannel.send(ReservationEffect.Created)
                }
                is ReservationResult.Failure -> {
                    mutableState.update { it.copy(submitting = false, error = result.error, uncertain = result.error == ReservationError.TEMPORARY_FAILURE) }
                    if (result.error == ReservationError.INVALID_SESSION) effectChannel.send(ReservationEffect.SignInRequired)
                }
            }
        }
    }

    private fun load(group: ReservationGroup, more: Boolean = false) {
        if (state.value.loading) return
        val offset = if (more) state.value.items.size else 0
        mutableState.update { it.copy(group = group, loading = true, error = null, selected = null, items = if (more) it.items else emptyList()) }
        viewModelScope.launch {
            when (val result = list(MyReservationsQuery(group = group, offset = offset))) {
                is ReservationResult.Success -> mutableState.update {
                    val items = if (more) it.items + result.value.items else result.value.items
                    it.copy(loading = false, items = items, hasMore = items.size < result.value.total && result.value.items.isNotEmpty(), uncertain = false)
                }
                is ReservationResult.Failure -> {
                    mutableState.update { it.copy(loading = false, error = result.error) }
                    if (result.error == ReservationError.INVALID_SESSION) effectChannel.send(ReservationEffect.SignInRequired)
                }
            }
        }
    }
}

enum class IssuedBooksStatus { Loading, Ready, Error }
