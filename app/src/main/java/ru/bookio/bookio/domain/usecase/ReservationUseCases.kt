package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.RejectReservationParams
import ru.bookio.bookio.domain.repository.ReservationCirculation
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationDecisions
import ru.bookio.bookio.domain.repository.ReservationReader

class CreateReservation(private val creator: ReservationCreator) {
    suspend operator fun invoke(params: CreateReservationParams) = creator.createReservation(params)
}

class ListMyReservations(private val reader: ReservationReader) {
    suspend operator fun invoke(query: MyReservationsQuery = MyReservationsQuery()) =
        reader.listMyReservations(query)
}

class ListReservations(private val reader: ReservationReader) {
    suspend operator fun invoke(query: LibrarianReservationsQuery = LibrarianReservationsQuery()) =
        reader.listReservations(query)
}

class GetReservation(private val reader: ReservationReader) {
    suspend operator fun invoke(reservationId: UUID) = reader.getReservation(reservationId)
}

class ApproveReservation(private val decisions: ReservationDecisions) {
    suspend operator fun invoke(params: ApproveReservationParams) = decisions.approveReservation(params)
}

class RejectReservation(private val decisions: ReservationDecisions) {
    suspend operator fun invoke(params: RejectReservationParams) = decisions.rejectReservation(params)
}

class CancelReservation(private val decisions: ReservationDecisions) {
    suspend operator fun invoke(reservationId: UUID) = decisions.cancelReservation(reservationId)
}

class IssueReservation(private val circulation: ReservationCirculation) {
    suspend operator fun invoke(reservationId: UUID) = circulation.issueReservation(reservationId)
}

class CompleteReservation(private val circulation: ReservationCirculation) {
    suspend operator fun invoke(reservationId: UUID) = circulation.completeReservation(reservationId)
}
