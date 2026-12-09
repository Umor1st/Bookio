package ru.bookio.bookio.presentation.reservationdecisions

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*
import ru.bookio.bookio.presentation.reservations.reservationDate

@Composable fun LibrarianRequestsRoute(viewModel: LibrarianRequestsViewModel, onCatalog: () -> Unit, onStudents: (() -> Unit)?, onProfile: () -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.effects.collect { if (it is LibrarianRequestsEffect.SignInRequired) onSignInRequired() } }
    LibrarianRequestsScreen(state, viewModel::accept, onCatalog, onStudents, onProfile)
}

@Composable fun LibrarianRequestsScreen(state: LibrarianRequestsState, onIntent: (LibrarianRequestsIntent) -> Unit, onCatalog: () -> Unit, onStudents: (() -> Unit)?, onProfile: () -> Unit) {
    val c = bookioCatalogColors()
    BackHandler(enabled = state.page != RequestPage.LIST) { onIntent(LibrarianRequestsIntent.Back) }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            if (state.page == RequestPage.LIST) {
                Text("Заявки", color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf(ReservationStatus.PROCESSING to "В обработке", ReservationStatus.APPROVED to "Одобрены", ReservationStatus.ISSUED to "Выданы", ReservationStatus.OVERDUE to "Просрочены", null to "Все активные", ReservationStatus.COMPLETED to "Завершены", ReservationStatus.REJECTED to "Отклонены").forEach { (status, title) ->
                        TextButton(onClick = { onIntent(LibrarianRequestsIntent.Filter(status)) }, enabled = !state.loading && !state.busy) { Text(title, color = if (state.filter == status) c.accent else c.muted, fontSize = BookioTextSize.bodySmall) }
                    }
                }
                when {
                    state.loading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                    state.error != null && state.items.isEmpty() -> { RequestPanel { Text(requestError(state.error), color = c.text) }; TextButton(onClick = { onIntent(LibrarianRequestsIntent.Reload) }) { Text("Повторить", color = c.accent) } }
                    state.items.isEmpty() -> RequestPanel { Text("Заявок пока нет", color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text("Новые заявки появятся здесь.", color = c.muted) }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(state.items, key = { it.reservation.id }) { item ->
                            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = !state.busy) { onIntent(LibrarianRequestsIntent.Open(item.reservation.id)) }) {
                                Column(Modifier.padding(16.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(studentName(item.student), color = c.text, fontWeight = BookioFontWeight.bold, modifier = Modifier.weight(1f)); Text(requestStatus(item.reservation.status), color = c.accent, fontSize = BookioTextSize.helper) }
                                    Spacer(Modifier.height(8.dp)); Text(listOfNotNull(studentClass(item.student), item.reservation.book.title).joinToString(" · "), color = c.muted)
                                    Spacer(Modifier.height(8.dp)); Text("Заявка от ${item.reservation.createdAt.toString().take(10)}", color = c.muted, fontSize = BookioTextSize.helper)
                                    Spacer(Modifier.height(12.dp)); Text("Подробнее →", color = c.accent, fontSize = BookioTextSize.bodySmall)
                                }
                            }
                        }
                        if (state.hasMore) item { TextButton(onClick = { onIntent(LibrarianRequestsIntent.LoadMore) }, enabled = !state.loading) { Text(if (state.loading) "Загрузка…" else if (state.error != null) "Повторить загрузку" else "Показать ещё", color = c.accent) } }
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.primary)
                if (state.error != null && state.items.isNotEmpty()) Text(requestError(state.error), color = BookioColors.error)
            } else {
                TextButton(onClick = { onIntent(LibrarianRequestsIntent.Back) }, enabled = !state.busy) { Text("‹   " + when (state.page) { RequestPage.APPROVE -> "Одобрение заявки"; RequestPage.REJECT -> "Отклонение заявки"; RequestPage.CANCEL -> "Отмена заявки"; else -> "Информация о заявке" }, color = c.text, fontSize = BookioTextSize.sectionTitle) }
                val item = state.selected
                if (item != null) {
                    Spacer(Modifier.height(20.dp))
                    Text(if (state.page == RequestPage.REJECT) "Отклонить заявку на книгу?" else if (state.page == RequestPage.CANCEL) "Отменить заявку?" else requestStatus(item.reservation.status), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    RequestPanel {
                        Text(listOfNotNull(studentName(item.student), studentClass(item.student)).joinToString(" · "), color = c.text, fontWeight = BookioFontWeight.medium)
                        Spacer(Modifier.height(8.dp)); Text(item.reservation.book.title, color = c.text)
                        Spacer(Modifier.height(8.dp)); Text("Ученик запросил: ${item.reservation.requestedDurationDays.days} дней", color = c.muted, fontSize = BookioTextSize.helper)
                        item.reservation.approvedDurationDays?.let { Text("Подтверждённый срок: ${it.days} дней", color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.pickupDeadlineAt?.let { Text("Получить до: ${reservationDate(it)}", color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.issuedAt?.let { Text("Выдана: ${reservationDate(it)}", color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.dueAt?.let { Text("Вернуть до: ${reservationDate(it)}", color = if (item.reservation.status == ReservationStatus.OVERDUE) BookioColors.error else c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.closedAt?.let { Text("Завершена: ${reservationDate(it)}", color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.rejectionReason?.let { Text("Причина: $it", color = c.muted, fontSize = BookioTextSize.helper) }
                    }
                    Spacer(Modifier.height(20.dp))
                    if (state.page == RequestPage.APPROVE) {
                        Text("Итоговый срок выдачи", color = c.text, fontWeight = BookioFontWeight.bold)
                        LoanDuration.entries.forEach { value -> Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(c.surface, RoundedCornerShape(12.dp)).clickable(enabled = !state.busy) { onIntent(LibrarianRequestsIntent.Duration(value)) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = state.duration == value, onClick = { onIntent(LibrarianRequestsIntent.Duration(value)) }, enabled = !state.busy); Text("${value.days} дней", color = c.text)
                        } }
                        Spacer(Modifier.height(12.dp)); Text("Срок возврата отсчитывается от фактической выдачи книги.", color = c.muted, fontSize = BookioTextSize.helper)
                    }
                    if (state.page == RequestPage.REJECT) OutlinedTextField(value = state.reason, onValueChange = { onIntent(LibrarianRequestsIntent.Reason(it)) }, modifier = Modifier.fillMaxWidth(), label = { Text("Пояснение — необязательно") }, enabled = !state.busy, maxLines = 4)
                    if (state.page == RequestPage.CANCEL) Text("Резерв будет освобождён.", color = c.muted)
                    if (state.error != null) { Spacer(Modifier.height(12.dp)); Text(requestError(state.error), color = BookioColors.error) }
                    if (state.error == null) state.notice?.let { Spacer(Modifier.height(12.dp)); Text(it, color = c.accent, fontSize = BookioTextSize.bodySmall) }
                    if (state.busy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
                    Spacer(Modifier.weight(1f))
                    if (state.refreshRequired) Button(onClick = { onIntent(LibrarianRequestsIntent.RefreshDetail) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Обновить заявку") }
                    else if (state.page == RequestPage.DETAIL) {
                        if (item.reservation.status == ReservationStatus.PROCESSING) {
                            Button(onClick = { onIntent(LibrarianRequestsIntent.AskApprove) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Одобрить") }
                            TextButton(onClick = { onIntent(LibrarianRequestsIntent.AskReject) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text("Отклонить", color = BookioColors.error) }
                        }
                        if (item.reservation.status == ReservationStatus.APPROVED) {
                            Button(onClick = { onIntent(LibrarianRequestsIntent.Issue) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) "Выдаём…" else "Выдать") }
                            TextButton(onClick = { onIntent(LibrarianRequestsIntent.AskCancel) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text("Отменить заявку", color = BookioColors.error) }
                        }
                        if (item.reservation.status == ReservationStatus.ISSUED || item.reservation.status == ReservationStatus.OVERDUE) Button(onClick = { onIntent(LibrarianRequestsIntent.Return) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) "Принимаем…" else "Принять возврат") }
                    } else Button(onClick = { onIntent(LibrarianRequestsIntent.Confirm) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (state.page == RequestPage.CANCEL) BookioColors.error else c.primary)) { Text(if (state.busy) "Выполняется…" else when (state.page) { RequestPage.APPROVE -> "Одобрить заявку"; RequestPage.REJECT -> "Отклонить"; else -> "Отменить заявку" }) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = true, profileSelected = false, onStudents = onStudents, onRequests = {}, requestsSelected = true, enabled = !state.busy)
    }
}

@Composable private fun RequestPanel(content: @Composable ColumnScope.() -> Unit) { val c = bookioCatalogColors(); Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), content = content) } }
private fun studentName(student: ReservationStudent): String = when (student) {
    is StudentBrief -> "${student.lastName} ${student.firstName}"
    is DeletedStudentBrief -> "Удалённый пользователь"
}
private fun studentClass(student: ReservationStudent): String? = when (student) {
    is StudentBrief -> "${student.grade}${student.classLetter}"
    is DeletedStudentBrief -> null
}
private fun requestStatus(status: ReservationStatus) = when (status) { ReservationStatus.PROCESSING -> "В обработке"; ReservationStatus.APPROVED -> "Одобрено"; ReservationStatus.ISSUED -> "Выдано"; ReservationStatus.OVERDUE -> "Просрочено"; ReservationStatus.REJECTED -> "Отклонено"; ReservationStatus.COMPLETED -> "Завершено" }
private fun requestError(error: ReservationError) = when (error) { ReservationError.TEMPORARY_FAILURE -> "Нет связи с сервером. Обновите заявку перед повтором."; ReservationError.INVALID_RESERVATION_STATE -> "Состояние заявки изменилось. Обновите данные."; ReservationError.PICKUP_EXPIRED -> "Срок получения истёк. Обновите заявку."; ReservationError.INVALID_SESSION -> "Сессия завершена. Войдите снова."; else -> "Не удалось выполнить действие. Обновите данные и повторите." }

@Preview(name = "Заявки — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Заявки — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun RequestsPreview() { LibrarianRequestsScreen(LibrarianRequestsState(), {}, {}, {}, {}) }

private class CirculationPreviewStates : PreviewParameterProvider<LibrarianRequestsState> {
    override val values = sequenceOf(ReservationStatus.APPROVED, ReservationStatus.ISSUED, ReservationStatus.OVERDUE, ReservationStatus.COMPLETED).map { status ->
        val at = kotlin.time.Instant.parse("2026-12-09T10:00:00Z")
        val book = BookForReservation(java.util.UUID(0, 1), "Маленький принц", listOf("Антуан де Сент-Экзюпери"), null, false)
        val student = StudentBrief(java.util.UUID(0, 2), "Иванов", "Александр", null, 9, "А")
        val reservation = Reservation(java.util.UUID(0, 3), book, status, LoanDuration.DAYS_14, at, approvedDurationDays = LoanDuration.DAYS_14, issuedAt = if (status == ReservationStatus.APPROVED) null else at, dueAt = if (status == ReservationStatus.APPROVED) null else at)
        LibrarianRequestsState(selected = LibrarianReservation(reservation, student), page = RequestPage.DETAIL)
    }
}
@Preview(name = "Выдача и возврат — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Выдача и возврат — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun CirculationPreview(@PreviewParameter(CirculationPreviewStates::class) state: LibrarianRequestsState) { LibrarianRequestsScreen(state, {}, {}, {}, {}) }
