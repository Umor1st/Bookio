package ru.bookio.bookio.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kaspersky.components.composesupport.config.withComposeSupport
import com.kaspersky.kaspresso.kaspresso.Kaspresso
import com.kaspersky.kaspresso.testcases.api.testcase.TestCase
import java.util.UUID
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

abstract class ScreenTestCase : TestCase(kaspressoBuilder = Kaspresso.Builder.withComposeSupport()) {
    @get:Rule val compose = createComposeRule()

    protected fun <S> screen(initial: S, content: @Composable (S) -> Unit): (S) -> Unit {
        val state = mutableStateOf(initial)
        compose.setContent { BookioTheme { content(state.value) } }
        return { next -> compose.runOnIdle { state.value = next } }
    }

    protected fun text(label: String) = compose.onNodeWithText(label)
    protected fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())
    protected fun tap(label: String, scroll: Boolean = false) {
        val node = button(label)
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().assertIsEnabled().performClick()
    }

    protected fun progress() {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assertIsDisplayed()
    }

    protected fun expect(actions: MutableList<Any>, label: String, expected: Any, scroll: Boolean = false) {
        compose.runOnIdle { actions.clear() }
        tap(label, scroll)
        compose.runOnIdle { assertEquals(listOf(expected), actions) }
    }
}

internal object UiFixture {
    val now = Instant.parse("2026-01-01T10:00:00Z")
    val summary = BookSummary(UUID(0, 1), "Тестовая книга", listOf("Автор"), listOf("Роман"),
        null, BookStock(totalCopies = 3), acceptingReservations = true)
    val book = BookDetail(summary, "Издательство", 2024, null, null, null, now, now, canReview = true)
    val student = Student(UUID(0, 2), "reader", "Иванов", "Иван", null, 8, "А", AccountStatus.ACTIVE, false)
    val reservation = Reservation(UUID(0, 3), BookForReservation(summary.id, summary.title,
        summary.authors, null, false), ReservationStatus.PROCESSING, LoanDuration.DAYS_14, now)
    val review = BookReview(UUID(0, 4), "Иван", summary.id, 4, "Моя тестовая рецензия", now, now)
}
