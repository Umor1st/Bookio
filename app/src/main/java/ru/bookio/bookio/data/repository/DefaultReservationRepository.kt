package ru.bookio.bookio.data.repository

import java.util.UUID
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.RejectReservationParams
import ru.bookio.bookio.domain.repository.ReservationCirculation
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationDecisions
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.repository.ReservationResult

internal class DefaultReservationRepository(
    private val remote: ReservationRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
) : ReservationCreator, ReservationReader, ReservationDecisions, ReservationCirculation {
    override suspend fun createReservation(params: CreateReservationParams) =
        withSession(mutating = true, bookId = params.bookId) { remote.create(it.accessToken, params) }

    override suspend fun listMyReservations(query: MyReservationsQuery) =
        withSession { remote.listMy(it.accessToken, query) }

    override suspend fun listReservations(query: LibrarianReservationsQuery) =
        withSession { remote.list(it.accessToken, query) }

    override suspend fun getReservation(reservationId: UUID) =
        withSession { remote.get(it.accessToken, reservationId) }

    override suspend fun approveReservation(params: ApproveReservationParams) =
        withSession(mutating = true) { remote.approve(it.accessToken, params) }

    override suspend fun rejectReservation(params: RejectReservationParams) =
        withSession(mutating = true) { remote.reject(it.accessToken, params) }

    override suspend fun cancelReservation(reservationId: UUID) =
        withSession(mutating = true) { remote.cancel(it.accessToken, reservationId, it.user.role) }

    override suspend fun issueReservation(reservationId: UUID) =
        withSession(mutating = true) { remote.issue(it.accessToken, reservationId) }

    override suspend fun completeReservation(reservationId: UUID) =
        withSession(mutating = true) { remote.complete(it.accessToken, reservationId) }

    private suspend fun <T> withSession(
        mutating: Boolean = false,
        bookId: UUID? = null,
        request: suspend (AuthSession) -> T,
    ): ReservationResult<T> = try {
        ReservationResult.Success(protectedRequests.runWithSession { session ->
            if (mutating) protectedRequests.catalogWrite(bookId) { request(session) }
            else request(session)
        })
    } catch (failure: RemoteApiFailure) {
        ReservationResult.Failure(failure.toReservationError(mutating))
    }

    private fun RemoteApiFailure.toReservationError(mutating: Boolean): ReservationError = when {

        isTemporary || (mutating && httpStatus in 200..399) -> ReservationError.TEMPORARY_FAILURE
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
            "INVALID_RESERVATION_STATE" -> ReservationError.INVALID_RESERVATION_STATE
            "PICKUP_EXPIRED" -> ReservationError.PICKUP_EXPIRED
            else -> ReservationError.UNKNOWN
        }
        else -> ReservationError.UNKNOWN
    }
}
