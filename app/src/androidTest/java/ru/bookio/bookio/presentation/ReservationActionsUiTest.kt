package ru.bookio.bookio.presentation

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.presentation.reservations.*

@RunWith(AndroidJUnit4::class)
class ReservationActionsUiTest : ScreenTestCase() {
    @Test fun reservationStatusAndCloseReasonLabels() = run {
        val initial = ReservationState()
        val show = screen(initial) { ReservationScreen(it, {}, {}, {}) }
        val statuses = mapOf(
            ReservationStatus.PROCESSING to "В обработке",
            ReservationStatus.APPROVED to "Одобрено",
            ReservationStatus.ISSUED to "Выдано",
            ReservationStatus.OVERDUE to "Просрочено",
            ReservationStatus.REJECTED to "Отклонено",
            ReservationStatus.COMPLETED to "Завершено",
        )
        for ((status, label) in statuses) {
            step("Карточка заявки показывает статус «$label»") {
                val item = StudentReservation(UiFixture.reservation.copy(status = status))
                show(initial.copy(items = listOf(item)))
                text(label).assertIsDisplayed()
            }
        }
        val closeReasons = mapOf(
            CloseReason.RETURNED to "Книга возвращена",
            CloseReason.CANCELLED_BY_STUDENT to "Отменено учеником",
            CloseReason.CANCELLED_BY_LIBRARIAN to "Отменено библиотекарем",
            CloseReason.PICKUP_EXPIRED to "Истёк срок получения",
        )
        for ((reason, label) in closeReasons) {
            step("История показывает причину «$label»") {
                val item = StudentReservation(UiFixture.reservation.copy(
                    status = ReservationStatus.COMPLETED, closeReason = reason,
                ))
                show(initial.copy(group = ReservationGroup.COMPLETED, items = listOf(item)))
                text("Завершено").assertIsDisplayed()
                text(label).assertIsDisplayed()
            }
        }
    }

    @Test fun reservationFormAndSubmissionStates() = run {
        val actions = mutableListOf<Any>()
        val initial = ReservationState(book = UiFixture.summary)
        val show = screen(initial) {
            ReservationScreen(it, actions::add, { actions.add("back") }, {})
        }
        step("Форма позволяет выбрать срок и отправить заявку") {
            text("Бронирование").assertIsDisplayed()
            expect(actions, "14 дней", ReservationIntent.SelectDuration(LoanDuration.DAYS_14))
            expect(actions, "28 дней", ReservationIntent.SelectDuration(LoanDuration.DAYS_28))
            expect(actions, "Отправить заявку", ReservationIntent.Submit)
            show(initial.copy(submitting = true))
            button("Отправляем…").assertIsNotEnabled()
        }
        step("У ошибки и неопределённого результата разные действия") {
            show(initial.copy(error = ReservationError.NO_AVAILABLE_COPIES))
            text("Не удалось отправить заявку").assertIsDisplayed()
            tap("Обновить карточку книги")
            compose.runOnIdle {
                org.junit.Assert.assertEquals(listOf(ReservationIntent.CloseCreate, "back"), actions.takeLast(2))
            }
            show(initial.copy(error = ReservationError.TEMPORARY_FAILURE, uncertain = true))
            text("Не удалось получить ответ").assertIsDisplayed()
            tap("Мои бронирования")
            compose.runOnIdle {
                org.junit.Assert.assertEquals(
                    listOf(ReservationIntent.CloseCreate, ReservationIntent.Load(ReservationGroup.ACTIVE)),
                    actions.takeLast(2),
                )
            }
        }
    }

    @Test fun reservationListCancellationAndArchivedReviewAction() = run {
        val actions = mutableListOf<Any>()
        val item = StudentReservation(UiFixture.reservation)
        val initial = ReservationState()
        val show = screen(initial) {
            ReservationScreen(it, actions::add, {}, {}, onDeleteArchivedReview = { id -> actions.add(id) })
        }
        step("Список отображает загрузку, ошибку и пустое состояние") {
            text("Заявок пока нет").assertIsDisplayed()
            show(initial.copy(loading = true))
            progress()
            show(initial.copy(error = ReservationError.TEMPORARY_FAILURE))
            expect(actions, "Повторить", ReservationIntent.Load(ReservationGroup.ACTIVE))
            expect(actions, "Завершённые", ReservationIntent.Load(ReservationGroup.COMPLETED))
            show(initial.copy(created = item, items = listOf(item), hasMore = true))
            text("Заявка успешно отправлена").assertIsDisplayed()
            expect(actions, UiFixture.summary.title, ReservationIntent.OpenDetails(item))
            expect(actions, "Показать ещё", ReservationIntent.LoadMore)
            show(initial.copy(items = listOf(item)))
            text("Заявка успешно отправлена").assertDoesNotExist()
        }
        step("Заявку можно отменить либо закрыть подтверждение") {
            val detail = initial.copy(selected = item)
            show(detail)
            expect(actions, "Отменить заявку", ReservationIntent.AskCancel)
            expect(actions, "‹   Моя заявка", ReservationIntent.CloseDetails)
            show(detail.copy(confirmingCancel = true))
            expect(actions, "‹   Отмена бронирования", ReservationIntent.DismissCancel)
            expect(actions, "Отменить бронирование", ReservationIntent.ConfirmCancel)
            show(detail.copy(confirmingCancel = true, actionBusy = true))
            button("Выполняется…").assertIsNotEnabled()
            show(detail.copy(refreshRequired = true, actionError = ReservationError.TEMPORARY_FAILURE))
            expect(actions, "Обновить заявку", ReservationIntent.RefreshSelected)
        }
        step("Из истории доступно удаление своей рецензии на архивную книгу") {
            val archived = item.copy(hasMyReview = true, reservation = item.reservation.copy(
                status = ReservationStatus.COMPLETED,
                book = item.reservation.book.copy(archived = true),
                closeReason = CloseReason.RETURNED,
            ))
            show(initial.copy(group = ReservationGroup.COMPLETED, items = listOf(archived)))
            expect(actions, "Удалить мою рецензию", archived.reservation.bookId)
            show(initial.copy(group = ReservationGroup.COMPLETED, items = listOf(archived.copy(hasMyReview = false))))
            text("Удалить мою рецензию").assertDoesNotExist()
        }
    }
}
