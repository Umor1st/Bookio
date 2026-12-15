package ru.bookio.bookio.presentation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kaspersky.components.composesupport.config.withComposeSupport
import com.kaspersky.kaspresso.kaspresso.Kaspresso
import com.kaspersky.kaspresso.testcases.api.testcase.TestCase
import io.github.kakaocup.compose.node.element.ComposeScreen
import io.github.kakaocup.compose.node.element.ComposeScreen.Companion.onComposeScreen
import io.github.kakaocup.compose.node.element.KNode
import java.util.UUID
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.Reservation
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.presentation.auth.AuthIntent
import ru.bookio.bookio.presentation.auth.AuthField
import ru.bookio.bookio.presentation.auth.AuthPage
import ru.bookio.bookio.presentation.auth.AuthScreen
import ru.bookio.bookio.presentation.auth.AuthState
import ru.bookio.bookio.presentation.catalog.CatalogScreen
import ru.bookio.bookio.presentation.catalog.CatalogState
import ru.bookio.bookio.presentation.catalog.studentState
import ru.bookio.bookio.presentation.reservations.ReservationIntent
import ru.bookio.bookio.presentation.reservations.ReservationScreen
import ru.bookio.bookio.presentation.reservations.ReservationState
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

@RunWith(AndroidJUnit4::class)
class BookioUiTest : TestCase(kaspressoBuilder = Kaspresso.Builder.withComposeSupport()) {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loginButtonRespondsToInputValidation() = run {
        val state = mutableStateOf(AuthState(page = AuthPage.LOGIN))
        var submissions = 0
        step("Пустую форму входа отправить нельзя") {
            compose.setContent {
                BookioTheme {
                    AuthScreen(state.value) { intent ->
                        when (intent) {
                            is AuthIntent.Change -> {
                                val current = state.value
                                val updated = when (intent.field) {
                                    AuthField.LOGIN -> current.copy(login = intent.value)
                                    AuthField.PASSWORD -> current.copy(password = intent.value)
                                    else -> current
                                }
                                state.value = updated.copy(touched = updated.touched + intent.field)
                            }
                            AuthIntent.Submit -> submissions++
                            else -> Unit
                        }
                    }
                }
            }
            compose.onNodeWithText("Войти").assertIsNotEnabled()
        }
        step("Короткий логин показывает ошибку и блокирует кнопку") {
            val editable = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
            compose.onNode(editable and hasText("Пароль")).performTextReplacement("Bookio123")
            compose.onNode(editable and hasText("Логин")).performTextReplacement("ab")
            compose.onNodeWithText("3–32 латинские буквы, цифры или . _ -")
                .performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Войти").assertIsNotEnabled()
        }
        step("Корректный логин позволяет отправить форму") {
            val editable = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
            compose.onNode(editable and hasText("Логин")).performTextReplacement("reader")
            compose.onNodeWithText("Войти").performScrollTo().assertIsEnabled().performClick()
            compose.runOnIdle { assertEquals(1, submissions) }
        }
    }

    @Test
    fun activeReservationBlocksRebookingEvenWithAvailableCopies() = run {
        val summary = BookSummary(UUID(0, 1), "Тестовая книга", listOf("Автор"), emptyList(),
            null, BookStock(totalCopies = 3, borrowedCopies = 1), acceptingReservations = true)
        val timestamp = Instant.parse("2026-01-01T10:00:00Z")
        val book = BookDetail(summary, "Издательство", 2024, null, null, null, timestamp, timestamp)
        val requested = mutableStateOf(true)
        val issued = mutableStateOf(false)
        step("При активной заявке нельзя забронировать ещё один экземпляр") {
            compose.setContent {
                BookioTheme {
                    CatalogScreen(
                        state = CatalogState(detail = book, detailOpen = true).studentState(),
                        onIntent = {},
                        onProfile = {},
                        onReserve = {},
                        requestedBookIds = if (requested.value) setOf(summary.id) else emptySet(),
                        issuedBookIds = if (issued.value) setOf(summary.id) else emptySet(),
                    )
                }
            }
            compose.onNodeWithText("Уже создана заявка").performScrollTo().assertIsNotEnabled()
        }
        step("После выдачи отображается «Уже выдана»") {
            compose.runOnIdle {
                requested.value = false
                issued.value = true
            }
            compose.onNodeWithText("Уже выдана").performScrollTo().assertIsNotEnabled()
        }
        step("После возврата книгу снова можно забронировать") {
            compose.runOnIdle { issued.value = false }
            compose.onNodeWithText("Забронировать").performScrollTo().assertIsEnabled()
        }
    }

    @Test
    fun historyShowsPickupExpiryOnCardAndInDetails() = run {
        val item = StudentReservation(
            Reservation(
                id = UUID(0, 2),
                book = BookForReservation(UUID(0, 1), "Тестовая книга", listOf("Автор"), null, false),
                status = ReservationStatus.COMPLETED,
                requestedDurationDays = LoanDuration.DAYS_14,
                createdAt = Instant.parse("2026-01-01T10:00:00Z"),
                closeReason = CloseReason.PICKUP_EXPIRED,
            ),
        )
        val state = mutableStateOf(ReservationState())
        step("В завершённых бронированиях видна причина закрытия заявки") {
            compose.setContent {
                BookioTheme {
                    ReservationScreen(state.value, onIntent = { intent ->
                        when (intent) {
                            is ReservationIntent.Load -> state.value = state.value.copy(
                                group = intent.group,
                                items = if (intent.group == ReservationGroup.COMPLETED) listOf(item) else emptyList(),
                            )
                            is ReservationIntent.OpenDetails -> state.value = state.value.copy(selected = intent.item)
                            else -> Unit
                        }
                    }, onBack = {}, onProfile = {})
                }
            }
            onComposeScreen<ReservationHistoryScreen>(compose) {
                completedTab {
                    assertIsDisplayed()
                    performClick()
                }
                pickupExpiry { assertIsDisplayed() }
            }
        }
        step("В подробностях заявки отображается та же причина") {
            compose.onNodeWithText("Тестовая книга").performClick()
            compose.onNodeWithText("Моя заявка", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Истёк срок получения").assertIsDisplayed()
        }
    }
}

class ReservationHistoryScreen(provider: SemanticsNodeInteractionsProvider) :
    ComposeScreen<ReservationHistoryScreen>(semanticsProvider = provider) {
    val completedTab: KNode = child { hasText("Завершённые") }
    val pickupExpiry: KNode = child { hasText("Истёк срок получения") }
}
