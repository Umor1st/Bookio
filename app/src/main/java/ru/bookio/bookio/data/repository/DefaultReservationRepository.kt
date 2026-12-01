package ru.bookio.bookio.data.repository

import java.util.UUID
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.repository.ReservationResult

internal class DefaultReservationRepository(
    private val remote: ReservationRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
) : ReservationCreator, ReservationReader {
    override suspend fun createReservation(params: CreateReservationParams) =
        withSession(creating = true) { remote.create(it, params) }

    override suspend fun listMyReservations(query: MyReservationsQuery) = withSession { remote.listMy(it, query) }

    override suspend fun listReservations(query: LibrarianReservationsQuery) = withSession { remote.list(it, query) }

    override suspend fun getReservation(reservationId: UUID) = withSession { remote.get(it, reservationId) }

    private suspend fun <T> withSession(
        creating: Boolean = false,
        request: suspend (String) -> T,
    ): ReservationResult<T> = try {
        ReservationResult.Success(protectedRequests.run(request))
    } catch (failure: RemoteApiFailure) {
        ReservationResult.Failure(failure.toReservationError(creating))
    }

    private fun RemoteApiFailure.toReservationError(creating: Boolean): ReservationError = when {
        // On creation, TEMPORARY_FAILURE tells the caller to reread the list before trying again.
        isTemporary || (creating && httpStatus in 200..399) -> ReservationError.TEMPORARY_FAILURE
        isInvalidSession -> ReservationError.INVALID_SESSION
        isAccountNotApproved -> ReservationError.ACCOUNT_NOT_APPROVED
        httpStatus == 400 && apiCode == "INVALID_DATA" -> ReservationError.INVALID_DATA
        httpStatus == 400 && apiCode == "INVALID_DURATION" -> ReservationError.INVALID_DURATION
        httpStatus == 403 && apiCode == "FORBIDDEN" -> ReservationError.FORBIDDEN
        httpStatus == 404 && apiCode == "BOOK_NOT_FOUND" -> ReservationError.BOOK_NOT_FOUND
        httpStatus == 404 && apiCode == "RESERVATION_NOT_FOUND" -> ReservationError.RESERVATION_NOT_FOUND
        httpStatus == 409 -> when (apiCode) {
            "OVERDUE_BLOCK" -> ReservationError.OVERDUE_BLOCK
            "ACTIVE_RESERVATION_EXISTS" -> ReservationError.ACTIVE_RESERVATION_EXISTS
            "BOOK_NOT_ACCEPTING_RESERVATIONS" -> ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS
            "NO_AVAILABLE_COPIES" -> ReservationError.NO_AVAILABLE_COPIES
            else -> ReservationError.UNKNOWN
        }
        else -> ReservationError.UNKNOWN
    }
}
