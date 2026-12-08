package ru.bookio.bookio.domain.model

import java.util.UUID
import kotlin.time.Instant

enum class LoanDuration(val days: Int) {
    DAYS_14(14),
    DAYS_28(28),
}

enum class ReservationStatus(val isActive: Boolean) {
    PROCESSING(true),
    APPROVED(true),
    ISSUED(true),
    OVERDUE(true),
    REJECTED(false),
    COMPLETED(false),
}

enum class ReservationGroup {
    ACTIVE,
    COMPLETED,
}

enum class CloseReason {
    RETURNED,
    CANCELLED_BY_STUDENT,
    CANCELLED_BY_LIBRARIAN,
    PICKUP_EXPIRED,
}

data class BookForReservation(
    val id: UUID,
    val title: String,
    val authors: List<String>,
    val coverUrl: String?,
    val archived: Boolean,
)

sealed interface ReservationStudent {
    val id: UUID
}

data class StudentBrief(
    override val id: UUID,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val grade: Int,
    val classLetter: String,
) : ReservationStudent

data class DeletedStudentBrief(override val id: UUID) : ReservationStudent

data class Reservation(
    val id: UUID,
    val book: BookForReservation,
    val status: ReservationStatus,
    val requestedDurationDays: LoanDuration,
    val createdAt: Instant,
    val approvedDurationDays: LoanDuration? = null,
    val approvedAt: Instant? = null,
    val pickupDeadlineAt: Instant? = null,
    val issuedAt: Instant? = null,
    val dueAt: Instant? = null,
    val closedAt: Instant? = null,
    val closeReason: CloseReason? = null,
    val rejectionReason: String? = null,
) {
    val bookId: UUID get() = book.id
}

sealed interface ReservationDetails {
    val reservation: Reservation
}

data class StudentReservation(
    override val reservation: Reservation,
    val isFavorite: Boolean = false,
    val hasMyReview: Boolean = false,
) : ReservationDetails

data class LibrarianReservation(
    override val reservation: Reservation,
    val student: ReservationStudent,
) : ReservationDetails

data class ReservationPage<T>(
    val items: List<T>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)
