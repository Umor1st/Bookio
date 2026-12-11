package ru.bookio.bookio.presentation.reservations

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.bookio.bookio.domain.model.CloseReason

class ReservationCloseReasonTest {
    @Test fun allCompletionReasonsHaveDistinctDescriptions() {
        assertEquals("Книга возвращена", closeReasonText(CloseReason.RETURNED))
        assertEquals("Отменено учеником", closeReasonText(CloseReason.CANCELLED_BY_STUDENT))
        assertEquals("Отменено библиотекарем", closeReasonText(CloseReason.CANCELLED_BY_LIBRARIAN))
        assertEquals("Истёк срок получения", closeReasonText(CloseReason.PICKUP_EXPIRED))
    }
}
