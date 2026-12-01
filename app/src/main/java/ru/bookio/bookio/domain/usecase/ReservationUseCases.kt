package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationCreator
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
