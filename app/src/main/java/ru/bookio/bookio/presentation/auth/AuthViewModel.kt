package ru.bookio.bookio.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.*

enum class AuthPage { LOADING, LOGIN, REGISTER, WAITING, REJECTED, RETRY, ACTIVE, LEGAL, DOCUMENT, DELETE_ACCOUNT }
enum class LegalDocument(val title: String) {
    TERMS("Пользовательское соглашение"),
    CONSENT("Согласие на обработку данных"),
    PRIVACY("Политика обработки персональных данных"),
}

data class AuthState(
    val page: AuthPage = AuthPage.LOADING,
    val login: String = "", val password: String = "", val repeatPassword: String = "",
    val lastName: String = "", val firstName: String = "", val middleName: String = "",
    val schoolClass: String = "", val busy: Boolean = false, val error: String? = null,
    val session: AuthSession? = null,
    val acceptedTerms: Boolean = false, val acceptedDataProcessing: Boolean = false,
    val legalReturnPage: AuthPage = AuthPage.REGISTER, val document: LegalDocument? = null,
    val documentReturnPage: AuthPage = AuthPage.LEGAL,
    val touched: Set<AuthField> = emptySet(),
    val deletionPassword: String = "", val deletionError: String? = null,
    val confirmingDeletion: Boolean = false, val deletionOutcomeUnknown: Boolean = false,
    val notice: String? = null,
)

fun AuthState.fieldError(field: AuthField): String? {
    val grade = Regex("^\\s*(\\d{1,2})\\s*([^\\d\\s]+)\\s*$").matchEntire(schoolClass)
    return when (field) {
        AuthField.LOGIN -> if (!Regex("[a-zA-Z0-9._-]{3,32}").matches(login.trim())) "3–32 латинские буквы, цифры или . _ -" else null
        AuthField.PASSWORD -> if (!Regex("[!-~]{8,64}").matches(password)) "8–64 латинских символа без пробелов" else null
        AuthField.REPEAT_PASSWORD -> if (repeatPassword.isEmpty() || repeatPassword != password) "Пароли должны совпадать" else null
        AuthField.LAST_NAME -> if (lastName.trim().length !in 1..100) "Введите фамилию (до 100 символов)" else null
        AuthField.FIRST_NAME -> if (firstName.trim().length !in 1..100) "Введите имя (до 100 символов)" else null
        AuthField.MIDDLE_NAME -> if (middleName.trim().length > 100) "Не более 100 символов" else null
        AuthField.SCHOOL_CLASS -> if (grade == null || grade.groupValues[1].toIntOrNull() !in 1..11 || grade.groupValues[2].length > 5) "Укажите класс от 1 до 11 с буквой, например 8А" else null
    }
}
fun AuthState.canSubmit(): Boolean {
    val fields = if (page == AuthPage.REGISTER) AuthField.entries else listOf(AuthField.LOGIN, AuthField.PASSWORD)
    return !busy && fields.all { fieldError(it) == null } && (page != AuthPage.REGISTER || acceptedTerms && acceptedDataProcessing)
}

enum class AuthField { LOGIN, PASSWORD, REPEAT_PASSWORD, LAST_NAME, FIRST_NAME, MIDDLE_NAME, SCHOOL_CLASS }
sealed interface AuthIntent {
    data class Change(val field: AuthField, val value: String) : AuthIntent
    data object OpenLogin : AuthIntent
    data object OpenRegistration : AuthIntent
    data object Submit : AuthIntent
    data object Restore : AuthIntent
    data object Logout : AuthIntent
    data object DismissError : AuthIntent
    data class SetTerms(val accepted: Boolean) : AuthIntent
    data class SetDataProcessing(val accepted: Boolean) : AuthIntent
    data object OpenLegal : AuthIntent
    data class OpenDocument(val document: LegalDocument) : AuthIntent
    data object OpenDeleteAccount : AuthIntent
    data class ChangeDeletionPassword(val value: String) : AuthIntent
    data object ConfirmDeletion : AuthIntent
    data object DismissDeletionConfirmation : AuthIntent
    data object DeleteAccount : AuthIntent
    data object VerifyDeletion : AuthIntent
    data object DismissNotice : AuthIntent
    data object ReturnToActive : AuthIntent
    data object Back : AuthIntent
}
sealed interface AuthEffect { data class Authenticated(val session: AuthSession) : AuthEffect }

class AuthViewModel(
    private val login: Login,
    private val register: RegisterStudent,
    private val restore: RestoreSession,
    private val logout: Logout,
    private val observeSession: ObserveAuthSession,
    private val deleteOwnAccount: DeleteOwnAccount? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AuthState())
    val state = mutableState.asStateFlow()
    private val effectChannel = Channel<AuthEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            observeSession().collect { session ->
                if (session == null && mutableState.value.session != null && !mutableState.value.busy) {
                    mutableState.update { AuthState(page = AuthPage.LOGIN, error = "Сессия завершена. Войдите в аккаунт ещё раз.") }
                }
            }
        }
        accept(AuthIntent.Restore)
    }

    fun accept(intent: AuthIntent) {
        if (mutableState.value.busy && intent !is AuthIntent.DismissError) return
        when (intent) {
            is AuthIntent.Change -> mutableState.update { old -> val s = old.copy(touched = old.touched + intent.field); when (intent.field) {
                AuthField.LOGIN -> s.copy(login = intent.value)
                AuthField.PASSWORD -> s.copy(password = intent.value)
                AuthField.REPEAT_PASSWORD -> s.copy(repeatPassword = intent.value)
                AuthField.LAST_NAME -> s.copy(lastName = intent.value)
                AuthField.FIRST_NAME -> s.copy(firstName = intent.value)
                AuthField.MIDDLE_NAME -> s.copy(middleName = intent.value)
                AuthField.SCHOOL_CLASS -> s.copy(schoolClass = intent.value)
            } }
            AuthIntent.OpenLogin -> mutableState.update { AuthState(page = AuthPage.LOGIN) }
            AuthIntent.OpenRegistration -> mutableState.update { AuthState(page = AuthPage.REGISTER) }
            AuthIntent.DismissError -> mutableState.update { it.copy(error = null) }
            is AuthIntent.SetTerms -> mutableState.update { it.copy(acceptedTerms = intent.accepted) }
            is AuthIntent.SetDataProcessing -> mutableState.update { it.copy(acceptedDataProcessing = intent.accepted) }
            AuthIntent.OpenLegal -> mutableState.update { it.copy(legalReturnPage = it.page, page = AuthPage.LEGAL) }
            is AuthIntent.OpenDocument -> mutableState.update { it.copy(document = intent.document, documentReturnPage = it.page, page = AuthPage.DOCUMENT) }
            AuthIntent.OpenDeleteAccount -> if (state.value.session?.user?.role == ru.bookio.bookio.domain.model.UserRole.STUDENT) mutableState.update { it.copy(page = AuthPage.DELETE_ACCOUNT, deletionPassword = "", deletionError = null, deletionOutcomeUnknown = false) }
            is AuthIntent.ChangeDeletionPassword -> mutableState.update { it.copy(deletionPassword = intent.value, deletionError = null) }
            AuthIntent.ConfirmDeletion -> if (state.value.deletionPassword.isNotEmpty() && !state.value.deletionOutcomeUnknown) mutableState.update { it.copy(confirmingDeletion = true) }
            AuthIntent.DismissDeletionConfirmation -> mutableState.update { it.copy(confirmingDeletion = false) }
            AuthIntent.DeleteAccount -> deleteAccount()
            AuthIntent.VerifyDeletion -> verifyDeletion()
            AuthIntent.DismissNotice -> mutableState.update { it.copy(notice = null) }
            AuthIntent.ReturnToActive -> mutableState.update {
                if (it.session?.user?.status == AccountStatus.ACTIVE && it.page in setOf(AuthPage.LEGAL, AuthPage.DOCUMENT, AuthPage.DELETE_ACCOUNT)) it.copy(page = AuthPage.ACTIVE, deletionPassword = "", deletionError = null, confirmingDeletion = false, deletionOutcomeUnknown = false) else it
            }
            AuthIntent.Back -> mutableState.update { it.copy(page = when (it.page) {
                AuthPage.DOCUMENT -> it.documentReturnPage
                AuthPage.LEGAL -> it.legalReturnPage
                AuthPage.DELETE_ACCOUNT -> when (it.session?.user?.status) { AccountStatus.PENDING -> AuthPage.WAITING; AccountStatus.REJECTED -> AuthPage.REJECTED; else -> AuthPage.ACTIVE }
                else -> it.page
            }, deletionPassword = "", deletionError = null, confirmingDeletion = false, deletionOutcomeUnknown = false) }
            AuthIntent.Restore -> runAction {
                when (val result = restore()) {
                    is RestoreSessionResult.Restored -> route(result.session)
                    RestoreSessionResult.NoSession -> mutableState.update { AuthState(page = AuthPage.LOGIN) }
                    RestoreSessionResult.RetryableFailure -> mutableState.update { it.copy(page = AuthPage.RETRY) }
                }
            }
            AuthIntent.Logout -> runAction {
                if (logout() == LogoutResult.SUCCESS) mutableState.update { AuthState(page = AuthPage.LOGIN) }
                else mutableState.update { it.copy(error = "Не удалось выйти из аккаунта. Попробуйте ещё раз.") }
            }
            AuthIntent.Submit -> submit()
        }
    }

    private fun deleteAccount() {
        val s = state.value
        val action = deleteOwnAccount ?: return
        if (s.page != AuthPage.DELETE_ACCOUNT || !s.confirmingDeletion || s.deletionPassword.isEmpty() || s.deletionOutcomeUnknown) return
        runAction {
            val result = action(s.deletionPassword)
            when (result) {
                DeleteOwnAccountResult.SUCCESS -> mutableState.update { AuthState(page = AuthPage.LOGIN, notice = "Аккаунт удалён.") }
                DeleteOwnAccountResult.INVALID_SESSION -> mutableState.update { AuthState(page = AuthPage.LOGIN, error = "Сессия завершена. Войдите снова.") }
                else -> mutableState.update { it.copy(confirmingDeletion = false, deletionPassword = if (result == DeleteOwnAccountResult.UNKNOWN_OUTCOME) "" else it.deletionPassword, deletionOutcomeUnknown = result == DeleteOwnAccountResult.UNKNOWN_OUTCOME, deletionError = when (result) {
                    DeleteOwnAccountResult.INVALID_DATA -> "Проверьте формат пароля."
                    DeleteOwnAccountResult.INVALID_PASSWORD -> "Неверный текущий пароль."
                    DeleteOwnAccountResult.FORBIDDEN -> "Удаление доступно только ученику."
                    DeleteOwnAccountResult.ACTIVE_RESERVATIONS -> "Отмените доступные для отмены бронирования или обратитесь к библиотекарю для завершения выдачи."
                    DeleteOwnAccountResult.UNKNOWN_OUTCOME -> "Не удалось подтвердить результат удаления. Проверьте состояние аккаунта перед повтором."
                    else -> null
                }) }
            }
        }
    }

    private fun verifyDeletion() {
        if (!state.value.deletionOutcomeUnknown) return
        runAction { when (val result = restore()) {
            is RestoreSessionResult.Restored -> { mutableState.update { it.copy(session = result.session, deletionOutcomeUnknown = false, deletionError = "Аккаунт доступен. При необходимости повторите удаление.") } }
            RestoreSessionResult.NoSession -> mutableState.update { AuthState(page = AuthPage.LOGIN, notice = "Сессия завершена. Не удалось подтвердить результат удаления; попробуйте войти в аккаунт.") }
            RestoreSessionResult.RetryableFailure -> mutableState.update { it.copy(deletionError = "Не удалось проверить состояние аккаунта. Проверьте подключение и повторите.") }
        } }
    }

    private fun submit() {
        val s = state.value
        if (!s.canSubmit()) return
        if (s.page == AuthPage.REGISTER && (!s.acceptedTerms || !s.acceptedDataProcessing)) {
            mutableState.update { it.copy(error = "Для регистрации отметьте оба согласия.") }; return
        }
        if (s.page == AuthPage.REGISTER && s.password != s.repeatPassword) {
            mutableState.update { it.copy(error = "Пароли не совпадают.") }; return
        }
        val gradeAndLetter = Regex("^\\s*(\\d{1,2})\\s*([^\\d\\s]+)\\s*$").matchEntire(s.schoolClass)
        if (s.page == AuthPage.REGISTER && gradeAndLetter == null) {
            mutableState.update { it.copy(error = "Укажите класс, например 8А.") }; return
        }
        if (s.page != AuthPage.LOGIN && s.page != AuthPage.REGISTER) return
        runAction {
            val result = if (s.page == AuthPage.LOGIN) login(LoginParams(s.login.trim(), s.password)) else {
                register(RegisterStudentParams(s.login.trim(), s.password, s.lastName, s.firstName,
                    s.middleName.takeIf { it.isNotBlank() }, gradeAndLetter!!.groupValues[1].toInt(), gradeAndLetter.groupValues[2]))
            }
            when (result) {
                is AuthResult.Success -> route(result.session)
                is AuthResult.Failure -> mutableState.update { it.copy(error = when (result.error) {
                    AuthError.LOGIN_ALREADY_EXISTS -> "Логин уже занят. Выберите другой логин."
                    AuthError.INVALID_CREDENTIALS -> "Неверные данные. Проверьте логин и пароль."
                    AuthError.INVALID_DATA -> "Проверьте правильность заполнения полей."
                    AuthError.TEMPORARY_FAILURE -> "Нет связи с сервером. Проверьте подключение и повторите попытку."
                    AuthError.UNKNOWN -> "Не удалось выполнить запрос. Попробуйте ещё раз."
                }) }
            }
        }
    }

    private suspend fun route(session: AuthSession) {
        val page = when (session.user.status) {
            AccountStatus.PENDING -> AuthPage.WAITING
            AccountStatus.REJECTED -> AuthPage.REJECTED
            AccountStatus.ACTIVE -> AuthPage.ACTIVE
        }
        mutableState.update { it.copy(page = page, session = session, password = "", repeatPassword = "", error = null) }
        if (page == AuthPage.ACTIVE) effectChannel.send(AuthEffect.Authenticated(session))
    }

    private fun runAction(action: suspend () -> Unit) {
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { try { action() } finally { mutableState.update { it.copy(busy = false) } } }
    }
}
