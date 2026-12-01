package ru.bookio.bookio.data.remote

import kotlin.time.Instant
import kotlinx.serialization.Serializable
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.Reservation
import ru.bookio.bookio.domain.model.ReservationDetails
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.model.StudentReservation

@Serializable
internal class CreateReservationRequest(val bookId: String, val requestedDurationDays: Int)

@Serializable
internal class ApproveReservationRequest(val approvedDurationDays: Int)

@Serializable
internal class RejectReservationRequest(val reason: String)

@Serializable
internal class ReservationPageResponse(
    val items: List<ReservationResponse>,
    val total: Int,
    val limit: Int,
    val offset: Int,
) {
    fun <T> toDomain(mapItem: (ReservationResponse) -> T) =
        ReservationPage(items.map(mapItem), total, limit, offset)
}

@Serializable
internal class ReservationResponse(
    val id: String,
    val bookId: String,
    val book: ReservationBookResponse,
    val status: String,
    val requestedDurationDays: Int,
    val createdAt: String,
    val approvedDurationDays: Int?,
    val approvedAt: String?,
    val pickupDeadlineAt: String?,
    val issuedAt: String?,
    val dueAt: String?,
    val closedAt: String?,
    val closeReason: String?,
    val rejectionReason: String?,
    val isFavorite: Boolean? = null,
    val hasMyReview: Boolean? = null,
    val student: ReservationStudentResponse? = null,
) {
    fun toStudent(): StudentReservation {
        require(student == null)
        return StudentReservation(toReservation(), requireNotNull(isFavorite), requireNotNull(hasMyReview))
    }

    fun toLibrarian() = LibrarianReservation(toReservation(), requireNotNull(student).toDomain())

    fun toDetails(): ReservationDetails = if (student == null) toStudent() else toLibrarian()

    private fun toReservation(): Reservation {
        val nestedBook = book.toDomain()
        require(parseCatalogId(bookId) == nestedBook.id)
        return Reservation(
            id = parseCatalogId(id),
            book = nestedBook,
            status = ReservationStatus.valueOf(status),
            requestedDurationDays = parseDuration(requestedDurationDays),
            createdAt = Instant.parse(createdAt),
            approvedDurationDays = approvedDurationDays?.let(::parseDuration),
            approvedAt = approvedAt?.let(Instant::parse),
            pickupDeadlineAt = pickupDeadlineAt?.let(Instant::parse),
            issuedAt = issuedAt?.let(Instant::parse),
            dueAt = dueAt?.let(Instant::parse),
            closedAt = closedAt?.let(Instant::parse),
            closeReason = closeReason?.let(CloseReason::valueOf),
            rejectionReason = rejectionReason,
        )
    }
}

@Serializable
internal class ReservationBookResponse(
    val id: String,
    val title: String,
    val authors: List<String>,
    val coverUrl: String?,
    val archived: Boolean,
) {
    fun toDomain() = BookForReservation(parseCatalogId(id), title, authors, coverUrl, archived)
}

@Serializable
internal class ReservationStudentResponse(
    val id: String,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val grade: Int,
    val classLetter: String,
) {
    fun toDomain() = StudentBrief(parseCatalogId(id), lastName, firstName, middleName, grade, classLetter)
}

private fun parseDuration(days: Int) = requireNotNull(LoanDuration.entries.firstOrNull { it.days == days })
