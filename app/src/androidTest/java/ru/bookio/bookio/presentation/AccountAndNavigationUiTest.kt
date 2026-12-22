package ru.bookio.bookio.presentation

import androidx.compose.ui.test.*
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ru.bookio.bookio.R
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.usecase.DeleteOwnAccount
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.ObserveAuthSession
import ru.bookio.bookio.domain.usecase.RegisterStudent
import ru.bookio.bookio.domain.usecase.RestoreSession
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.presentation.auth.*
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

@RunWith(AndroidJUnit4::class)
class AccountAndNavigationUiTest : ScreenTestCase() {
    @Test fun loginAndLogoutThroughActualAuthRoute() = run {
        val fake = FakeAuthRepository()
        val model = compose.runOnIdle {
            AuthViewModel(Login(fake), RegisterStudent(fake), RestoreSession(fake), Logout(fake),
                ObserveAuthSession(fake), DeleteOwnAccount(fake))
        }
        step("Введённые данные открывают раздел ученика через AuthViewModel") {
            compose.setContent {
                BookioTheme {
                    AuthRoute(model, onAuthenticated = {}, activeContent = { session, onProfile ->
                        androidx.compose.material3.TextButton(onClick = onProfile) {
                            Text("Раздел ${session.user.login}")
                        }
                    })
                }
            }
            val editable = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
            compose.onNode(editable and hasText("Логин")).performTextReplacement("student")
            compose.onNode(editable and hasText("Пароль")).performTextReplacement(FakeAuthRepository.FAKE_PASSWORD)
            tap("Войти", scroll = true)
            text("Раздел student").assertIsDisplayed()
        }
        step("После выхода через профиль снова видна форма входа") {
            tap("Раздел student")
            tap("Выйти из аккаунта")
            button("Войти").assertIsNotEnabled()
        }
    }

    @Test fun authenticationPagesAndLegalDocuments() = run {
        val actions = mutableListOf<Any>()
        val show = screen(AuthState()) { AuthScreen(it, actions::add) }
        step("Восстановление сессии, ошибка и повтор") {
            text("Проверяем учётную запись…").assertIsDisplayed()
            show(AuthState(page = AuthPage.RETRY))
            expect(actions, "Повторить", AuthIntent.Restore)
            expect(actions, "Выйти из аккаунта", AuthIntent.Logout)
        }
        step("Ожидание и отклонение регистрации") {
            show(AuthState(page = AuthPage.WAITING))
            text("Заявка отправлена").assertIsDisplayed()
            expect(actions, "Удалить аккаунт", AuthIntent.OpenDeleteAccount, scroll = true)
            expect(actions, "Выйти из аккаунта", AuthIntent.Logout, scroll = true)
            show(AuthState(page = AuthPage.REJECTED))
            text("Регистрация отклонена").assertIsDisplayed()
            expect(actions, "Зарегистрироваться снова", AuthIntent.OpenRegistration)
            expect(actions, "Удалить аккаунт", AuthIntent.OpenDeleteAccount)
            expect(actions, "Выйти из аккаунта", AuthIntent.Logout)
        }
        step("Переходы между входом и регистрацией") {
            show(AuthState(page = AuthPage.LOGIN))
            expect(actions, "Нет аккаунта? Зарегистрироваться", AuthIntent.OpenRegistration, scroll = true)
            show(AuthState(page = AuthPage.REGISTER))
            text("Создание аккаунта").assertIsDisplayed()
            button("Создать аккаунт").assertIsNotEnabled()
            expect(actions, "Уже есть аккаунт? Войти", AuthIntent.OpenLogin, scroll = true)
        }
        step("Каждый правовой документ открывается из списка и имеет возврат") {
            for (document in LegalDocument.entries) {
                show(AuthState(page = AuthPage.LEGAL))
                expect(actions, InstrumentationRegistry.getInstrumentation().targetContext.getString(document.title), AuthIntent.OpenDocument(document))
                show(AuthState(page = AuthPage.DOCUMENT, document = document))
                text(InstrumentationRegistry.getInstrumentation().targetContext.getString(document.title)).assertIsDisplayed()
                expect(actions, "‹", AuthIntent.Back)
            }
        }
    }

    @Test fun deletionConfirmationErrorsAndVerification() = run {
        val actions = mutableListOf<Any>()
        val initial = AuthState(page = AuthPage.DELETE_ACCOUNT)
        val show = screen(initial) { AuthScreen(it, actions::add) }
        step("Для удаления нужен пароль") {
            button("Удалить аккаунт").performScrollTo().assertIsNotEnabled()
            show(initial.copy(deletionPassword = "Bookio123"))
            expect(actions, "Удалить аккаунт", AuthIntent.ConfirmDeletion, scroll = true)
            expect(actions, "Отмена", AuthIntent.Back, scroll = true)
        }
        step("Диалог удаления поддерживает подтверждение и отмену") {
            show(initial.copy(confirmingDeletion = true))
            expect(actions, "Удалить", AuthIntent.DeleteAccount)
            val cancel = compose.onNode(hasText("Отмена") and hasAnyAncestor(isDialog()))
            cancel.assertIsDisplayed().performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(AuthIntent.DismissDeletionConfirmation, actions.last()) }
            show(initial.copy(confirmingDeletion = true, busy = true))
            button("Удаляем…").assertIsNotEnabled()
        }
        step("При неопределённом результате можно проверить состояние аккаунта") {
            show(initial.copy(deletionError = R.string.ui_nevernyy_tekuschiy_parol, deletionOutcomeUnknown = true))
            text("Неверный текущий пароль.").performScrollTo().assertIsDisplayed()
            expect(actions, "Проверить состояние аккаунта", AuthIntent.VerifyDeletion, scroll = true)
            show(initial.copy(notice = R.string.ui_akkaunt_udalyon))
            expect(actions, "Понятно", AuthIntent.DismissNotice)
            show(initial.copy(error = R.string.ui_net_svyazi_s_serverom_povtorite_popytku))
            expect(actions, "Понятно", AuthIntent.DismissError)
        }
    }

    @Test fun registrationRequiresBothConsents() = run {
        val actions = mutableListOf<Any>()
        val form = AuthState(page = AuthPage.REGISTER, login = "reader", password = "Bookio123",
            repeatPassword = "Bookio123", firstName = "Иван", lastName = "Иванов", schoolClass = "8А")
        val show = screen(form) { AuthScreen(it, actions::add) }
        step("Готовая форма требует принятия обоих согласий") {
            val checkbox = SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.Role,
                androidx.compose.ui.semantics.Role.Checkbox,
            )
            compose.onAllNodes(checkbox)[0].performScrollTo().performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(AuthIntent.SetTerms(true), actions.last()) }
            show(form.copy(acceptedTerms = true))
            button("Создать аккаунт").performScrollTo().assertIsNotEnabled()
            compose.onAllNodes(checkbox)[1].performScrollTo().performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(AuthIntent.SetDataProcessing(true), actions.last()) }
            expect(actions, InstrumentationRegistry.getInstrumentation().targetContext.getString(LegalDocument.PRIVACY.title), AuthIntent.OpenDocument(LegalDocument.PRIVACY), scroll = true)
            show(form.copy(acceptedTerms = true, acceptedDataProcessing = true))
            expect(actions, "Создать аккаунт", AuthIntent.Submit, scroll = true)
            show(form.copy(acceptedTerms = true, acceptedDataProcessing = true, busy = true))
            button("Регистрируем…").performScrollTo().assertIsNotEnabled()
        }
    }

    @Test fun profileActionsAndTabsForBothRoles() = run {
        val actions = mutableListOf<Any>()
        val user = User("test", "reader", "Иванов", "Иван", null, 8, "А", UserRole.STUDENT, AccountStatus.ACTIVE)
        val session = AuthSession("test", UiFixture.now, user)
        val show = screen(session) {
            ProfileScreen(it, false, actions::add, { actions.add("back") },
                onStudents = { actions.add("students") }, onReservations = { actions.add("reservations") },
                onRequests = { actions.add("requests") }, onFavorites = { actions.add("favorites") },
                onCatalog = { actions.add("catalog") })
        }
        step("Профиль ученика открывает документы, удаление и разделы") {
            expect(actions, "Правовая информация", AuthIntent.OpenLegal)
            compose.onNodeWithContentDescription("Удалить аккаунт").performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(AuthIntent.OpenDeleteAccount, actions.last()) }
            expect(actions, "Каталог", "catalog")
            expect(actions, "Избранное", "favorites")
            expect(actions, "Брони", "reservations")
            expect(actions, "Выйти из аккаунта", AuthIntent.Logout)
        }
        step("Профиль библиотекаря открывает заявки и учеников") {
            show(session.copy(user = user.copy(role = UserRole.LIBRARIAN)))
            compose.onNodeWithContentDescription("Удалить аккаунт").assertDoesNotExist()
            expect(actions, "‹", "back")
            expect(actions, "Заявки", "requests")
            expect(actions, "Ученики", "students")
            expect(actions, "Каталог", "catalog")
            expect(actions, "Правовая информация", AuthIntent.OpenLegal)
            expect(actions, "Выйти из аккаунта", AuthIntent.Logout)
        }
    }
}
