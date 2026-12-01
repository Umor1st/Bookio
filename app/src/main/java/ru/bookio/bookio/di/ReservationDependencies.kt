package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations

class ReservationDependencies(creator: ReservationCreator, reader: ReservationReader) {
    val createReservation = CreateReservation(creator)
    val listMyReservations = ListMyReservations(reader)
    val listReservations = ListReservations(reader)
    val getReservation = GetReservation(reader)
}
