package ru.bookio.bookio.presentation.reservations

import ru.bookio.bookio.R

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.bookio.bookio.domain.model.CloseReason

class ReservationCloseReasonTest {
    @Test fun allCompletionReasonsHaveDistinctDescriptions() {
        assertEquals(R.string.reservation_close_returned, closeReasonText(CloseReason.RETURNED))
        assertEquals(R.string.reservation_close_by_student, closeReasonText(CloseReason.CANCELLED_BY_STUDENT))
        assertEquals(R.string.reservation_close_by_librarian, closeReasonText(CloseReason.CANCELLED_BY_LIBRARIAN))
        assertEquals(R.string.reservation_close_pickup_expired, closeReasonText(CloseReason.PICKUP_EXPIRED))
    }
}
