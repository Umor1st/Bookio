package ru.bookio.bookio.presentation

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import ru.bookio.bookio.R
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.presentation.reservationdecisions.*
import ru.bookio.bookio.presentation.studentapproval.*
import ru.bookio.bookio.presentation.studentdirectory.*

@RunWith(AndroidJUnit4::class)
class LibrarianOperationsUiTest : ScreenTestCase() {
    @Test fun reservationDecisionsAndCirculation() = run {
        val actions = mutableListOf<Any>()
        val initial = LibrarianRequestsState()
        val item = LibrarianReservation(UiFixture.reservation,
            StudentBrief(UiFixture.student.id, "Иванов", "Иван", null, 8, "А"))
        val show = screen(initial) { LibrarianRequestsScreen(it, actions::add, {}, {}, {}) }
        step("Список заявок покрывает загрузку, ошибку, пустой результат и загрузку ещё") {
            show(initial.copy(loading = true))
            progress()
            show(initial.copy(error = ReservationError.TEMPORARY_FAILURE))
            expect(actions, "Повторить", LibrarianRequestsIntent.Reload)
            show(initial)
            text("Заявок пока нет").assertIsDisplayed()
            show(initial.copy(items = listOf(item), hasMore = true))
            expect(actions, "Подробнее →", LibrarianRequestsIntent.Open(item.reservation.id))
            expect(actions, "Показать ещё", LibrarianRequestsIntent.LoadMore)
            expect(actions, "Одобрены", LibrarianRequestsIntent.Filter(ReservationStatus.APPROVED))
        }
        val detail = initial.copy(page = RequestPage.DETAIL, selected = item)
        step("Заявку в обработке можно одобрить или отклонить") {
            show(detail)
            expect(actions, "Одобрить", LibrarianRequestsIntent.AskApprove)
            expect(actions, "Отклонить", LibrarianRequestsIntent.AskReject)
            show(detail.copy(page = RequestPage.APPROVE))
            expect(actions, "28 дней", LibrarianRequestsIntent.Duration(LoanDuration.DAYS_28))
            expect(actions, "Одобрить заявку", LibrarianRequestsIntent.Confirm)
            expect(actions, "‹   Одобрение заявки", LibrarianRequestsIntent.Back)
            show(detail.copy(page = RequestPage.REJECT))
            text("Отклонить заявку на книгу?").assertIsDisplayed()
            expect(actions, "Отклонить", LibrarianRequestsIntent.Confirm)
            show(detail.copy(page = RequestPage.REJECT, busy = true))
            button("Выполняется…").assertIsNotEnabled()
        }
        step("Одобренную заявку можно выдать или отменить, выданную можно вернуть") {
            val approved = detail.copy(selected = item.copy(reservation = item.reservation.copy(status = ReservationStatus.APPROVED)))
            show(approved)
            expect(actions, "Выдать", LibrarianRequestsIntent.Issue)
            expect(actions, "Отменить заявку", LibrarianRequestsIntent.AskCancel)
            show(approved.copy(page = RequestPage.CANCEL))
            expect(actions, "Отменить заявку", LibrarianRequestsIntent.Confirm)
            for (status in listOf(ReservationStatus.ISSUED, ReservationStatus.OVERDUE)) {
                show(detail.copy(selected = item.copy(reservation = item.reservation.copy(status = status))))
                expect(actions, "Принять возврат", LibrarianRequestsIntent.Return)
            }
            show(detail.copy(error = ReservationError.PICKUP_EXPIRED, refreshRequired = true))
            expect(actions, "Обновить заявку", LibrarianRequestsIntent.RefreshDetail)
        }
    }

    @Test fun studentDirectoryPagesAndActions() = run {
        val actions = mutableListOf<Any>()
        val student = UiFixture.student
        val initial = StudentDirectoryState()
        val show = screen(initial) { StudentDirectoryScreen(it, actions::add, {}, {}, {}, { actions.add("approvals") }) }
        step("Список учеников загружается, отображает пустой результат и предлагает повтор") {
            text("Ученики не найдены").assertIsDisplayed()
            show(initial.copy(pendingCount = 1))
            expect(actions, "Заявки · 1", "approvals")
            show(initial.copy(loading = true))
            progress()
            show(initial.copy(error = StudentError.TEMPORARY_FAILURE))
            expect(actions, "Повторить", StudentDirectoryIntent.Reload)
            show(initial.copy(students = listOf(student), hasMore = true))
            tap("8А класс")
            expect(actions, "Иванов Иван", StudentDirectoryIntent.OpenStudent(student.id))
            expect(actions, "Показать ещё", StudentDirectoryIntent.LoadMore)
        }
        step("Фильтры открываются, применяются и сбрасываются") {
            show(initial)
            expect(actions, "Фильтры учеников", StudentDirectoryIntent.OpenFilters)
            show(initial.copy(page = DirectoryPage.FILTERS))
            expect(actions, "Сбросить", StudentDirectoryIntent.SetFilters(null, null, AccountStatus.ACTIVE, false))
            tap("Ожидают")
            expect(actions, "Применить", StudentDirectoryIntent.SetFilters(null, null, AccountStatus.PENDING, false))
            expect(actions, "‹   Ученики", StudentDirectoryIntent.Back)
        }
        step("Карточка ученика и редактирование") {
            show(initial.copy(page = DirectoryPage.DETAIL, selected = student.copy(hasOverdue = true)))
            text("Есть просроченная книга").assertIsDisplayed()
            expect(actions, "Изменить ФИО и класс", StudentDirectoryIntent.Edit)
            show(initial.copy(page = DirectoryPage.EDIT, selected = student))
            button("Сохранить изменения").assertIsNotEnabled()
            val form = StudentEditForm("Иванов", "Иван", "", "8", "А")
            show(initial.copy(page = DirectoryPage.EDIT, selected = student, form = form))
            expect(actions, "Сохранить изменения", StudentDirectoryIntent.Save)
            expect(actions, "‹   Редактирование ученика", StudentDirectoryIntent.Back)
        }
    }

    @Test fun registrationQueueAndRejectionConfirmation() = run {
        val actions = mutableListOf<Any>()
        val student = UiFixture.student.copy(status = AccountStatus.PENDING)
        val initial = StudentApprovalState()
        val show = screen(initial) { StudentApprovalScreen(it, actions::add, { actions.add("back") }) }
        step("Очередь регистрации отображает загрузку, пустой список и ошибку") {
            text("Новых заявок пока нет").assertIsDisplayed()
            expect(actions, "‹  К списку учеников", "back")
            show(initial.copy(loading = true))
            progress()
            show(initial.copy(error = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Повторить", StudentApprovalIntent.Retry)
        }
        step("Решение по регистрации и подтверждение отказа") {
            val queue = initial.copy(students = listOf(student), total = 2)
            show(queue)
            expect(actions, "Одобрить", StudentApprovalIntent.Approve(student))
            expect(actions, "Отклонить", StudentApprovalIntent.AskReject(student))
            expect(actions, "Показать ещё", StudentApprovalIntent.LoadMore)
            show(queue.copy(confirmation = student))
            expect(actions, "Назад", StudentApprovalIntent.CancelReject)
            expect(actions, "Отклонить", StudentApprovalIntent.Reject)
            show(queue.copy(confirmation = student, busy = true))
            button("Выполняется…").assertIsNotEnabled()
            show(queue.copy(message = StudentApprovalMessage(R.string.ui_ne_udalos_zagruzit_dannye)))
            expect(actions, "Понятно", StudentApprovalIntent.DismissMessage)
        }
    }
}
