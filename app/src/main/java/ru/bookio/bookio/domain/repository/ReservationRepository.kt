package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.ReservationDetails
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentReservation

data class CreateReservationParams(val bookId: UUID, val requestedDurationDays: LoanDuration)

data class ApproveReservationParams(val reservationId: UUID, val approvedDurationDays: LoanDuration)

data class RejectReservationParams(val reservationId: UUID, val reason: String? = null)

data class MyReservationsQuery(
    val group: ReservationGroup = ReservationGroup.ACTIVE,
    val limit: Int = 20,
    val offset: Int = 0,
)

data class LibrarianReservationsQuery(
    val status: ReservationStatus? = null,
    val limit: Int = 20,
    val offset: Int = 0,
)

sealed interface ReservationResult<out T> {
    data class Success<T>(val value: T) : ReservationResult<T>
    data class Failure(val error: ReservationError) : ReservationResult<Nothing>
}

enum class ReservationError {
    INVALID_DATA,
    INVALID_DURATION,
    INVALID_SESSION,
    FORBIDDEN,
    ACCOUNT_NOT_APPROVED,
    BOOK_NOT_FOUND,
    RESERVATION_NOT_FOUND,
    OVERDUE_BLOCK,
    ACTIVE_RESERVATION_EXISTS,
    BOOK_NOT_ACCEPTING_RESERVATIONS,
    NO_AVAILABLE_COPIES,
    INVALID_RESERVATION_STATE,
    PICKUP_EXPIRED,
    TEMPORARY_FAILURE,
    UNKNOWN,
}

interface ReservationCreator {
    suspend fun createReservation(params: CreateReservationParams): ReservationResult<StudentReservation>
}

interface ReservationReader {
    suspend fun listMyReservations(query: MyReservationsQuery): ReservationResult<ReservationPage<StudentReservation>>
    suspend fun listReservations(
        query: LibrarianReservationsQuery,
    ): ReservationResult<ReservationPage<LibrarianReservation>>

    suspend fun getReservation(reservationId: UUID): ReservationResult<ReservationDetails>
}

interface ReservationDecisions {
    suspend fun approveReservation(params: ApproveReservationParams): ReservationResult<LibrarianReservation>
    suspend fun rejectReservation(params: RejectReservationParams): ReservationResult<LibrarianReservation>
    suspend fun cancelReservation(reservationId: UUID): ReservationResult<ReservationDetails>
}

interface ReservationCirculation {
    suspend fun issueReservation(reservationId: UUID): ReservationResult<LibrarianReservation>
    suspend fun completeReservation(reservationId: UUID): ReservationResult<LibrarianReservation>
}
