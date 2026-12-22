package ru.bookio.bookio.presentation.accountdeletion

import ru.bookio.bookio.R

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.defaultFakeUsers
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.usecase.DeleteOwnAccount
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.ObserveAuthSession
import ru.bookio.bookio.domain.usecase.RegisterStudent
import ru.bookio.bookio.domain.usecase.RestoreSession
import ru.bookio.bookio.presentation.auth.*
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class AccountDeletionFlowTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10_000.milliseconds) { while (!condition()) delay(
        20.milliseconds
    ) }
    private suspend fun createVm(fake: FakeAuthRepository): AuthViewModel {
        assertTrue(fake.login(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        lateinit var vm: AuthViewModel
        onMain { vm = AuthViewModel(Login(fake), RegisterStudent(fake), RestoreSession(fake), Logout(fake), ObserveAuthSession(fake), DeleteOwnAccount(fake)) }
        waitUntil { vm.state.value.page == AuthPage.ACTIVE && !vm.state.value.busy }
        onMain { vm.accept(AuthIntent.OpenDeleteAccount) }
        return vm
    }
    private fun submit(vm: AuthViewModel, password: String) = onMain {
        vm.accept(AuthIntent.ChangeDeletionPassword(password)); vm.accept(AuthIntent.ConfirmDeletion); vm.accept(AuthIntent.DeleteAccount)
    }
    @Test fun wrongPasswordAndUnknownOutcomeRequireVerificationBeforeDeletion() = runBlocking {
        val fake = FakeAuthRepository()
        val vm = createVm(fake)
        submit(vm, "wrong-password")
        waitUntil { !vm.state.value.busy && vm.state.value.deletionError != null }
        assertEquals(AuthPage.DELETE_ACCOUNT, vm.state.value.page)
        assertNotNull(fake.currentSession())
        fake.makeNextAccountDeletionOutcomeUnknown()
        submit(vm, FakeAuthRepository.FAKE_PASSWORD)
        waitUntil { !vm.state.value.busy && vm.state.value.deletionOutcomeUnknown }
        assertEquals("", vm.state.value.deletionPassword)
        onMain { vm.accept(AuthIntent.VerifyDeletion) }
        waitUntil { !vm.state.value.busy && !vm.state.value.deletionOutcomeUnknown }
        assertEquals(AuthPage.DELETE_ACCOUNT, vm.state.value.page)
        submit(vm, FakeAuthRepository.FAKE_PASSWORD)
        waitUntil { !vm.state.value.busy && vm.state.value.page == AuthPage.LOGIN }
        assertNull(fake.currentSession())
        assertEquals("", vm.state.value.deletionPassword)
        assertEquals(R.string.ui_akkaunt_udalyon, vm.state.value.notice)
    }
    @Test fun activeReservationsKeepTheAccount() = runBlocking {
        val student = defaultFakeUsers().single { it.login == "student" }
        val fake = FakeAuthRepository(accountDeletionBlockedUserIds = setOf(student.id))
        val vm = createVm(fake)
        submit(vm, FakeAuthRepository.FAKE_PASSWORD)
        waitUntil { !vm.state.value.busy && vm.state.value.deletionError != null }
        assertTrue(InstrumentationRegistry.getInstrumentation().targetContext.getString(vm.state.value.deletionError!!).contains("бронирования"))
        assertNotNull(fake.currentSession())
    }
}
