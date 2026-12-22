package ru.bookio.bookio.presentation

import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import com.kaspersky.components.composesupport.config.withComposeSupport
import com.kaspersky.kaspresso.kaspresso.Kaspresso
import com.kaspersky.kaspresso.testcases.api.testcase.TestCase
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import java.util.regex.Pattern
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.BuildConfig
import ru.bookio.bookio.MainActivity
import ru.bookio.bookio.di.RepositoryBindings
import ru.bookio.bookio.di.RepositoryModule
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.CatalogReader
import ru.bookio.bookio.domain.repository.CatalogStartup
import ru.bookio.bookio.domain.repository.CatalogStartupResult
import ru.bookio.bookio.domain.repository.CatalogReadResult
import ru.bookio.bookio.domain.repository.CatalogSource
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookCoverRepository
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.ReservationCirculation
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationDecisions
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.StudentDirectoryRepository
import ru.bookio.bookio.domain.repository.StudentRepository
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.FakeStudentRepository

@HiltAndroidTest
@UninstallModules(RepositoryBindings::class, RepositoryModule::class)
@RunWith(AndroidJUnit4::class)
class MainActivityUiTest : TestCase(kaspressoBuilder = Kaspresso.Builder.withComposeSupport()) {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()
    private val authRepository = FakeAuthRepository()
    private val studentRepository = FakeStudentRepository()
    private val books = FakeCatalogFixture(authRepository)

    @BindValue @JvmField val authRepositoryBinding: AuthRepository = authRepository
    @BindValue @JvmField val catalogStartupBinding: CatalogStartup = object : CatalogStartup {
        override suspend fun restoreCatalog() = CatalogStartupResult.Online(authRepository.restoreSession())
    }
    @BindValue @JvmField val catalogReaderBinding: CatalogReader = object : CatalogReader {
        override suspend fun books(query: BookListQuery, source: CatalogSource) = when (val result = books.bookRepository.listBooks(query)) {
            is BookResult.Success -> CatalogReadResult.Server(result.value)
            is BookResult.Failure -> CatalogReadResult.Failure(result.error)
        }
        override suspend fun genres(limit: Int, offset: Int, source: CatalogSource) = when (val result = books.bookRepository.listGenres(limit, offset)) {
            is BookResult.Success -> CatalogReadResult.Server(result.value)
            is BookResult.Failure -> CatalogReadResult.Failure(result.error)
        }
        override suspend fun book(bookId: java.util.UUID, source: CatalogSource) = when (val result = books.bookRepository.getBook(bookId)) {
            is BookResult.Success -> CatalogReadResult.Server(result.value)
            is BookResult.Failure -> CatalogReadResult.Failure(result.error)
        }
    }
    @BindValue @JvmField val studentRepositoryBinding: StudentRepository = studentRepository
    @BindValue @JvmField val studentDirectoryRepositoryBinding: StudentDirectoryRepository = studentRepository
    @BindValue @JvmField val bookRepositoryBinding: BookRepository = books.bookRepository
    @BindValue @JvmField val bookCoverRepositoryBinding: BookCoverRepository = books.bookRepository
    @BindValue @JvmField val favoritesRepositoryBinding: FavoritesRepository = books.bookRepository
    @BindValue @JvmField val reviewRepositoryBinding: ReviewRepository = books.bookRepository
    @BindValue @JvmField val reservationCreatorBinding: ReservationCreator = books.reservationRepository
    @BindValue @JvmField val reservationReaderBinding: ReservationReader = books.reservationRepository
    @BindValue @JvmField val reservationDecisionsBinding: ReservationDecisions = books.reservationRepository
    @BindValue @JvmField val reservationCirculationBinding: ReservationCirculation = books.reservationRepository

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val uiDevice = UiDevice.getInstance(instrumentation)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun requireStaging() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.BUILD_TYPE == "staging")
    }

    @After fun closeActivity() {
        scenario?.close()
    }

    @Test fun studentNavigationPreservesTheOriginOfBookDetails() = run {
        lateinit var book: BookSummary
        step("Открываем каталог ученика с книгой в избранном") {
            book = launch("student", favorite = true)
            waitForText(book.title)
        }
        step("Назад из карточки возвращает в избранное, а вкладка «Каталог» открывает список") {
            tap("Избранное")
            waitForText(book.title)
            tap(book.title)
            waitForText("О книге")
            backInApp()
            val favoritesHeading = compose.onAllNodes(hasText("Избранное") and !hasClickAction())
            compose.waitUntil("Возврат в избранное", 8_000) { favoritesHeading.fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("О книге").assertDoesNotExist()
            tap(book.title)
            waitForText("О книге")
            tap("Каталог")
            waitForText("Название или автор")
            compose.onNodeWithText("О книге").assertDoesNotExist()
        }
        step("Из профиля открываются бронирования, а назад возвращает в профиль") {
            tap("Профиль")
            waitForText("Правовая информация")
            tap("Брони")
            waitForText("Мои бронирования")
            backInApp()
            waitForText("Правовая информация")
            tap("Каталог")
            waitForText("Название или автор")
        }
    }

    @Test fun librarianNavigationOpensRequestsStudentsAndRegistrationQueue() = run {
        step("Библиотекарь переходит из каталога в заявки и в список учеников") {
            launch("librarian")
            waitForText("+ Добавить")
            tap("Заявки")
            waitForText("Заявок пока нет")
            tap("Ученики")
            waitForText("Фильтры учеников")
        }
        step("Из списка открывается очередь регистраций и назад возвращает в список") {
            compose.onNode(
                hasText("Заявки", substring = true) and hasClickAction() and
                    SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role,
                        androidx.compose.ui.semantics.Role.Button),
            ).performClick()
            waitForText("Заявки на регистрацию")
            backInApp()
            waitForText("Фильтры учеников")
            tap("Профиль")
            waitForText("Правовая информация")
            tap("Каталог")
            waitForText("+ Добавить")
        }
    }

    @Test fun reservationSuccessBannerExpiresAfterTenSeconds() = run {
        val banner = "Заявка успешно отправлена"
        lateinit var book: BookSummary
        var submittedAt = 0L
        step("Отправляем заявку из карточки и видим подтверждение") {
            book = launch("student")
            waitForText(book.title)
            tap(book.title)
            waitForText("О книге")
            waitForText("Забронировать")
            tap("Забронировать", scroll = true)
            waitForText("Отправить заявку")
            submittedAt = SystemClock.elapsedRealtime()
            tap("Отправить заявку")
            waitForText(banner)
            waitForText(book.title)
        }
        step("До 10 секунд плашка видна, после исчезает, а заявка остаётся") {
            val beforeExpiry = submittedAt + 8_000
            compose.waitUntil(10_000) { SystemClock.elapsedRealtime() >= beforeExpiry }
            compose.onNodeWithText(banner).assertIsDisplayed()
            compose.waitUntil(7_000) { compose.onAllNodesWithText(banner).fetchSemanticsNodes().isEmpty() }
            val elapsed = SystemClock.elapsedRealtime() - submittedAt
            assertTrue("Подтверждение исчезло слишком рано: ${elapsed} мс", elapsed >= 10_000)
            compose.onNodeWithText(book.title).assertIsDisplayed()
            tap("Профиль")
            waitForText("Правовая информация")
            tap("Брони")
            waitForText(book.title)
            compose.onNodeWithText(banner).assertDoesNotExist()
        }
    }

    @Test fun systemPickerCancelsAndSelectsAnActualPng() = run {
        step("Отмена системного выбора оставляет форму без обложки") {
            launch("librarian")
            waitForText("+ Добавить")
            tap("+ Добавить")
            tap("Добавить обложку")
            waitForPicker()
            uiDevice.pressBack()
            waitForApp()
            waitForText("Добавить обложку")
            compose.onNodeWithText("Изменить обложку").assertDoesNotExist()
        }
        step("Выбираем PNG и убираем файл из формы") {
            tap("Добавить обложку")
            waitForPicker()
            val name = TestCoverDocumentsProvider.FILE_NAME.removeSuffix(".png")
            val fileText = By.textContains(name)
            val fileDescription = By.descContains(name)
            if (!uiDevice.hasObject(fileText) && !uiDevice.hasObject(fileDescription)) {
                val drawer = uiDevice.wait(Until.findObject(By.desc(Pattern.compile(
                    "Open roots|Show roots|Open navigation drawer|Показать корневые папки|Открыть меню навигации",
                    Pattern.CASE_INSENSITIVE,
                ))), 5_000)
                assertNotNull("В файловом пикере не найдено меню папок", drawer)
                drawer.click()
                val source = uiDevice.findObject(UiSelector().text(TestCoverDocumentsProvider.ROOT_TITLE))
                assertTrue("В пикере не найден тестовый источник файлов", source.waitForExists(5_000))
                assertTrue(source.click())
            }
            val selected = uiDevice.wait({ device ->
                device.findObject(fileText) ?: device.findObject(fileDescription)
            }, 10_000)
            assertNotNull("В файловом пикере не найден тестовый PNG", selected)
            val pickerPackage = uiDevice.currentPackageName
            selected.longClick()
            val open = uiDevice.wait({ device ->
                device.findObject(By.res(Pattern.compile(".+:id/(action_menu_open|action_menu_select|menu_open)")))
                    ?: device.findObject(By.text(Pattern.compile("Open|Select|Открыть|Выбрать", Pattern.CASE_INSENSITIVE)))
                    ?: device.findObject(By.desc(Pattern.compile("Open|Select|Открыть|Выбрать", Pattern.CASE_INSENSITIVE)))
            }, 3_000)
            if (open != null) {
                open.click()
            } else {
                check(uiDevice.currentPackageName == pickerPackage)
                uiDevice.pressEnter()
            }
            waitForApp()
            waitForText("Изменить обложку")
            tap("Удалить")
            waitForText("Добавить обложку")
        }
    }

    private fun waitForPicker() {
        val app = instrumentation.targetContext.packageName
        assertTrue("После нажатия должен открыться системный пикер",
            uiDevice.wait({ device -> device.currentPackageName?.let { it != app } == true }, 8_000))
    }

    private fun waitForApp() {
        val app = instrumentation.targetContext.packageName
        assertTrue("После закрытия пикера должна открыться форма Bookio",
            uiDevice.wait({ device -> device.currentPackageName == app }, 8_000))
        compose.waitUntil(8_000) {
            requireNotNull(scenario).state == androidx.lifecycle.Lifecycle.State.RESUMED
        }
    }

    private fun waitForText(label: String) {
        compose.waitUntil("Отображается «$label»", 8_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun backInApp() {
        requireNotNull(scenario).onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun tap(label: String, scroll: Boolean = false) {
        val node = compose.onNode(hasText(label) and hasClickAction())
        if (scroll) node.performScrollTo()
        node.assertIsDisplayed().assertIsEnabled().performClick()
    }

    private fun launch(login: String, favorite: Boolean = false): BookSummary {
        val firstBook = runBlocking {
            assertTrue(authRepository.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
            (ListBooks(books.bookRepository)() as BookResult.Success).value.items.first {
                it.acceptingReservations && it.stock.availableCopies > 0
            }.also { if (favorite) assertTrue(AddFavorite(books.bookRepository)(it.id) is BookResult.Success) }
        }
        hilt.inject()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        return firstBook
    }
}
