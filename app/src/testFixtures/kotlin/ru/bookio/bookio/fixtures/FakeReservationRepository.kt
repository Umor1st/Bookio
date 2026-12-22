package ru.bookio.bookio.fixtures

import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.Reservation
import ru.bookio.bookio.domain.model.ReservationDetails
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.model.User
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.AuthRepository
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

class FakeReservationRepository internal constructor(
    private val authRepository: AuthRepository,
    private val books: FakeBookRepository,
    overdueStudentIds: Set<UUID>,
    private val now: () -> Instant = { Clock.System.now() },
) : ReservationCreator, ReservationReader, ReservationDecisions, ReservationCirculation {
    private data class Entry(val reservation: Reservation, val student: StudentBrief)

    private val overdueStudents = overdueStudentIds.toSet()
    private val entries = mutableMapOf<UUID, Entry>()
    private val mutex = Mutex()

    override suspend fun createReservation(params: CreateReservationParams): ReservationResult<StudentReservation> =
        operation(UserRole.STUDENT) { user, time ->
            val student = user.toStudentBrief()
            books.reserveCopy(params.bookId, user.id) { book ->
                when {
                    book == null -> failure(ReservationError.BOOK_NOT_FOUND)
                    hasOverdue(student.id) -> failure(ReservationError.OVERDUE_BLOCK)
                    entries.values.any {
                        it.student.id == student.id && it.reservation.bookId == params.bookId &&
                            it.reservation.status.isActive
                    } -> failure(ReservationError.ACTIVE_RESERVATION_EXISTS)
                    !book.summary.acceptingReservations -> failure(ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS)
                    book.summary.stock.availableCopies <= 0 -> failure(ReservationError.NO_AVAILABLE_COPIES)
                    else -> {
                        val reservation = Reservation(
                            id = UUID.randomUUID(),
                            book = book.toBookForReservation(),
                            status = ReservationStatus.PROCESSING,
                            requestedDurationDays = params.requestedDurationDays,
                            createdAt = time,
                        )
                        entries[reservation.id] = Entry(reservation, student)
                        ReservationResult.Success(StudentReservation(
                            reservation,
                            isFavorite = book.isFavorite,
                            hasMyReview = book.myReview != null,
                        ))
                    }
                }
            }
        }

    override suspend fun listMyReservations(query: MyReservationsQuery): ReservationResult<ReservationPage<StudentReservation>> =
        operation(UserRole.STUDENT) { user, _ ->
            val studentId = UUID.fromString(user.id)
            val active = query.group == ReservationGroup.ACTIVE
            page(query.limit, query.offset, matching = {
                it.student.id == studentId && it.reservation.status.isActive == active
            }) { it.studentDetails(user.id) }
        }

    override suspend fun listReservations(
        query: LibrarianReservationsQuery,
    ): ReservationResult<ReservationPage<LibrarianReservation>> = operation(UserRole.LIBRARIAN) { _, _ ->
        page(query.limit, query.offset, matching = {
            val status = it.reservation.status
            query.status?.let { requested -> requested == status } ?: status.isActive
        }) { LibrarianReservation(it.withCurrentBook(), it.student) }
    }

    override suspend fun getReservation(reservationId: UUID): ReservationResult<ReservationDetails> =
        operation { user, _ ->
            val entry = visibleEntry(reservationId, user)
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            ReservationResult.Success(entry.detailsFor(user))
        }

    override suspend fun approveReservation(params: ApproveReservationParams): ReservationResult<LibrarianReservation> =
        operation(UserRole.LIBRARIAN) { _, time ->
            val entry = entries[params.reservationId]
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            if (entry.reservation.status != ReservationStatus.PROCESSING) {
                return@operation failure(ReservationError.INVALID_RESERVATION_STATE)
            }
            val approved = entry.withCurrentBook().copy(
                status = ReservationStatus.APPROVED,
                approvedDurationDays = params.approvedDurationDays,
                approvedAt = time,
                pickupDeadlineAt = time + 72.hours,
            )
            entries[approved.id] = entry.copy(reservation = approved)
            ReservationResult.Success(LibrarianReservation(approved, entry.student))
        }

    override suspend fun rejectReservation(params: RejectReservationParams): ReservationResult<LibrarianReservation> =
        operation(UserRole.LIBRARIAN) { _, time ->
            val reason = params.reason?.trim()?.takeIf { it.isNotEmpty() }
            if (reason != null && reason.codePointCount(0, reason.length) > 500) {
                return@operation failure(ReservationError.INVALID_DATA)
            }
            val entry = entries[params.reservationId]
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            if (entry.reservation.status != ReservationStatus.PROCESSING) {
                return@operation failure(ReservationError.INVALID_RESERVATION_STATE)
            }
            val rejected = entry.reservation.copy(
                status = ReservationStatus.REJECTED,
                closedAt = time,
                rejectionReason = reason,
            )
            val updated = close(entry, rejected)
            ReservationResult.Success(LibrarianReservation(updated.reservation, updated.student))
        }

    override suspend fun cancelReservation(reservationId: UUID): ReservationResult<ReservationDetails> =
        operation { user, time ->
            val entry = visibleEntry(reservationId, user)
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            val reservation = entry.reservation
            if (reservation.closeReason == CloseReason.PICKUP_EXPIRED) {
                return@operation failure(ReservationError.PICKUP_EXPIRED)
            }
            if (reservation.status != ReservationStatus.PROCESSING && reservation.status != ReservationStatus.APPROVED) {
                return@operation failure(ReservationError.INVALID_RESERVATION_STATE)
            }
            val reason = when (user.role) {
                UserRole.STUDENT -> CloseReason.CANCELLED_BY_STUDENT
                UserRole.LIBRARIAN -> CloseReason.CANCELLED_BY_LIBRARIAN
            }
            val cancelled = reservation.copy(status = ReservationStatus.COMPLETED, closedAt = time, closeReason = reason)
            ReservationResult.Success(close(entry, cancelled).detailsFor(user))
        }

    override suspend fun issueReservation(reservationId: UUID): ReservationResult<LibrarianReservation> =
        operation(UserRole.LIBRARIAN) { _, time ->
            val entry = entries[reservationId]
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            val reservation = entry.reservation
            if (reservation.closeReason == CloseReason.PICKUP_EXPIRED) {
                return@operation failure(ReservationError.PICKUP_EXPIRED)
            }
            if (reservation.status != ReservationStatus.APPROVED) {
                return@operation failure(ReservationError.INVALID_RESERVATION_STATE)
            }
            val approvedDays = checkNotNull(reservation.approvedDurationDays).days
            val issued = reservation.copy(
                status = ReservationStatus.ISSUED,
                issuedAt = time,
                dueAt = time + approvedDays.days,
            )
            val updated = updateStockAndReservation(
                entry,
                issued,
                reservedDelta = -1,
                borrowedDelta = 1,
                issuedToStudentId = entry.student.id.toString(),
            )
            ReservationResult.Success(LibrarianReservation(updated.reservation, updated.student))
        }

    override suspend fun completeReservation(reservationId: UUID): ReservationResult<LibrarianReservation> =
        operation(UserRole.LIBRARIAN) { _, time ->
            val entry = entries[reservationId]
                ?: return@operation failure(ReservationError.RESERVATION_NOT_FOUND)
            val reservation = entry.reservation
            if (reservation.status != ReservationStatus.ISSUED && reservation.status != ReservationStatus.OVERDUE) {
                return@operation failure(ReservationError.INVALID_RESERVATION_STATE)
            }
            val returned = reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.RETURNED,
            )
            val updated = updateStockAndReservation(entry, returned, reservedDelta = 0, borrowedDelta = -1)
            ReservationResult.Success(LibrarianReservation(updated.reservation, updated.student))
        }

    suspend fun refreshStatuses() = mutex.withLock { refreshStatusesAt(now()) }

    private suspend fun refreshStatusesAt(time: Instant) {
        for (entry in entries.values) {
            val reservation = entry.reservation
            when (reservation.status) {
                ReservationStatus.APPROVED -> {
                    val deadline = checkNotNull(reservation.pickupDeadlineAt)
                    if (time >= deadline) {
                        close(entry, reservation.copy(
                            status = ReservationStatus.COMPLETED,
                            closedAt = deadline,
                            closeReason = CloseReason.PICKUP_EXPIRED,
                        ))
                    }
                }
                ReservationStatus.ISSUED -> {
                    if (time >= checkNotNull(reservation.dueAt)) {
                        val overdue = reservation.copy(status = ReservationStatus.OVERDUE)
                        entries[reservation.id] = entry.copy(reservation = overdue)
                    }
                }
                else -> Unit
            }
        }
    }

    private fun hasOverdue(studentId: UUID): Boolean =
        studentId in overdueStudents || entries.values.any {
            it.student.id == studentId && it.reservation.status == ReservationStatus.OVERDUE
        }

    private suspend fun close(entry: Entry, reservation: Reservation): Entry =
        updateStockAndReservation(entry, reservation, reservedDelta = -1, borrowedDelta = 0)

    private suspend fun updateStockAndReservation(
        entry: Entry,
        reservation: Reservation,
        reservedDelta: Int,
        borrowedDelta: Int,
        issuedToStudentId: String? = null,
    ): Entry =
        books.updateReservationStock(reservation.bookId, reservedDelta, borrowedDelta, issuedToStudentId) { book ->
            entry.copy(reservation = reservation.copy(book = book.toBookForReservation())).also {
                entries[reservation.id] = it
            }
        }

    private fun visibleEntry(reservationId: UUID, user: User): Entry? =
        entries[reservationId]?.takeIf { user.role == UserRole.LIBRARIAN || it.student.id == UUID.fromString(user.id) }

    private suspend fun Entry.detailsFor(user: User): ReservationDetails = when (user.role) {
        UserRole.STUDENT -> studentDetails(user.id)
        UserRole.LIBRARIAN -> LibrarianReservation(withCurrentBook(), student)
    }

    private suspend fun Entry.studentDetails(studentId: String): StudentReservation {
        val book = books.reservationBook(reservation.bookId, studentId)
        return StudentReservation(
            reservation.copy(book = book.toBookForReservation()),
            isFavorite = book.isFavorite,
            hasMyReview = book.myReview != null,
        )
    }

    private suspend fun <T> operation(
        role: UserRole? = null,
        action: suspend (User, Instant) -> ReservationResult<T>,
    ): ReservationResult<T> = mutex.withLock {
        val user = authRepository.currentSession()?.user ?: return@withLock failure(ReservationError.INVALID_SESSION)
        if (role != null && user.role != role) return@withLock failure(ReservationError.FORBIDDEN)
        if (user.status != AccountStatus.ACTIVE) return@withLock failure(ReservationError.ACCOUNT_NOT_APPROVED)
        val time = now()
        refreshStatusesAt(time)
        action(user, time)
    }

    private suspend fun <T> page(
        limit: Int,
        offset: Int,
        matching: (Entry) -> Boolean,
        project: suspend (Entry) -> T,
    ): ReservationResult<ReservationPage<T>> {
        if (limit !in 1..100 || offset < 0) return failure(ReservationError.INVALID_DATA)
        val matches = entries.values.filter(matching).sortedWith(
            compareByDescending<Entry> { it.reservation.closedAt ?: it.reservation.createdAt }
                .thenBy { it.reservation.id.toString() },
        )
        val items = matches.drop(offset).take(limit).map { project(it) }
        return ReservationResult.Success(ReservationPage(items, matches.size, limit, offset))
    }

    private suspend fun Entry.withCurrentBook(): Reservation =
        reservation.copy(book = books.reservationBook(reservation.bookId).toBookForReservation())
}

private fun BookDetail.toBookForReservation() =
    BookForReservation(summary.id, summary.title, summary.authors, summary.coverUrl, archivedAt != null)

private fun User.toStudentBrief() =
    StudentBrief(UUID.fromString(id), lastName, firstName, middleName, checkNotNull(grade), checkNotNull(classLetter))

private fun failure(error: ReservationError) = ReservationResult.Failure(error)
