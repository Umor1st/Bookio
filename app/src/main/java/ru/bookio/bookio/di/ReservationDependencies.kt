package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.ReservationCirculation
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationDecisions
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.RejectReservation

class ReservationDependencies(creator: ReservationCreator, reader: ReservationReader) {
    val createReservation = CreateReservation(creator)
    val listMyReservations = ListMyReservations(reader)
    val listReservations = ListReservations(reader)
    val getReservation = GetReservation(reader)
}

class ReservationDecisionDependencies(decisions: ReservationDecisions) {
    val approveReservation = ApproveReservation(decisions)
    val rejectReservation = RejectReservation(decisions)
    val cancelReservation = CancelReservation(decisions)
}

class ReservationCirculationDependencies(circulation: ReservationCirculation) {
    val issueReservation = IssueReservation(circulation)
    val completeReservation = CompleteReservation(circulation)
}
