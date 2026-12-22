package ru.bookio.bookio.presentation.auth

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.bookio.bookio.R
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

enum class AuthPage { LOADING, LOGIN, REGISTER, WAITING, REJECTED, RETRY, ACTIVE, LEGAL, DOCUMENT, DELETE_ACCOUNT, LOCAL_CATALOG }
enum class LegalDocument(val title: Int) {
    TERMS(R.string.ui_polzovatelskoe_soglashenie),
    CONSENT(R.string.ui_soglasie_na_obrabotku_dannyh),
    PRIVACY(R.string.ui_politika_obrabotki_personalnyh_dannyh),
}

data class AuthState(
    val page: AuthPage = AuthPage.LOADING,
    val login: String = "", val password: String = "", val repeatPassword: String = "",
    val lastName: String = "", val firstName: String = "", val middleName: String = "",
    val schoolClass: String = "", val busy: Boolean = false, val error: Int? = null,
    val session: AuthSession? = null,
    val acceptedTerms: Boolean = false, val acceptedDataProcessing: Boolean = false,
    val legalReturnPage: AuthPage = AuthPage.REGISTER, val document: LegalDocument? = null,
    val documentReturnPage: AuthPage = AuthPage.LEGAL,
    val touched: Set<AuthField> = emptySet(),
    val deletionPassword: String = "", val deletionError: Int? = null,
    val confirmingDeletion: Boolean = false, val deletionOutcomeUnknown: Boolean = false,
    val notice: Int? = null,
    val localCatalog: CatalogStartupResult.LocalRead? = null,
)

fun AuthState.fieldError(field: AuthField): Int? {
    val grade = Regex("^\\s*(\\d{1,2})\\s*([^\\d\\s]+)\\s*$").matchEntire(schoolClass)
    return when (field) {
        AuthField.LOGIN -> if (!Regex("[a-zA-Z0-9._-]{3,32}").matches(login.trim())) R.string.auth_error_login_format else null
        AuthField.PASSWORD -> if (!Regex("[!-~]{8,64}").matches(password)) R.string.auth_error_password_format else null
        AuthField.REPEAT_PASSWORD -> if (repeatPassword.isEmpty() || repeatPassword != password) R.string.auth_error_password_mismatch else null
        AuthField.LAST_NAME -> if (lastName.trim().length !in 1..100) R.string.auth_error_last_name else null
        AuthField.FIRST_NAME -> if (firstName.trim().length !in 1..100) R.string.auth_error_first_name else null
        AuthField.MIDDLE_NAME -> if (middleName.trim().length > 100) R.string.auth_error_middle_name else null
        AuthField.SCHOOL_CLASS -> if (grade == null || grade.groupValues[1].toIntOrNull() !in 1..11 || grade.groupValues[2].length > 5) R.string.auth_error_class else null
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
    data object EnterLocalCatalog : AuthIntent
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

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val login: Login,
    private val register: RegisterStudent,
    private val restore: RestoreSession,
    private val logout: Logout,
    private val observeSession: ObserveAuthSession,
    private val deleteOwnAccount: DeleteOwnAccount? = null,
    private val restoreCatalog: RestoreCatalog? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AuthState())
    val state = mutableState.asStateFlow()
    private val effectChannel = Channel<AuthEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            observeSession().collect { session ->
                if (session == null && mutableState.value.session != null && !mutableState.value.busy) {
                    mutableState.update { AuthState(page = AuthPage.LOGIN, error = R.string.ui_sessiya_zavershena_voydite_v_akkaunt_eschyo_raz) }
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
            AuthIntent.EnterLocalCatalog -> mutableState.update { it.copy(page = AuthPage.LOCAL_CATALOG, session = null, localCatalog = null) }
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
                when (val startup = restoreCatalog?.invoke() ?: CatalogStartupResult.Online(restore())) {
                    is CatalogStartupResult.LocalRead -> mutableState.update { it.copy(page = AuthPage.LOCAL_CATALOG, session = null, localCatalog = startup) }
                    is CatalogStartupResult.Online -> when (val result = startup.result) {
                        is RestoreSessionResult.Restored -> route(result.session)
                        RestoreSessionResult.NoSession -> mutableState.update { AuthState(page = AuthPage.LOGIN) }
                        RestoreSessionResult.RetryableFailure -> mutableState.update { it.copy(page = AuthPage.RETRY, localCatalog = null) }
                    }
                }
            }
            AuthIntent.Logout -> runAction {
                if (logout() == LogoutResult.SUCCESS) mutableState.update { AuthState(page = AuthPage.LOGIN) }
                else mutableState.update { it.copy(error = R.string.ui_ne_udalos_vyyti_iz_akkaunta_poprobuyte_eschyo_raz) }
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
                DeleteOwnAccountResult.SUCCESS -> mutableState.update { AuthState(page = AuthPage.LOGIN, notice = R.string.ui_akkaunt_udalyon) }
                DeleteOwnAccountResult.INVALID_SESSION -> mutableState.update { AuthState(page = AuthPage.LOGIN, error = R.string.ui_sessiya_zavershena_voydite_snova) }
                else -> mutableState.update { it.copy(confirmingDeletion = false, deletionPassword = if (result == DeleteOwnAccountResult.UNKNOWN_OUTCOME) "" else it.deletionPassword, deletionOutcomeUnknown = result == DeleteOwnAccountResult.UNKNOWN_OUTCOME, deletionError = when (result) {
                    DeleteOwnAccountResult.INVALID_DATA -> R.string.ui_proverte_format_parolya
                    DeleteOwnAccountResult.INVALID_PASSWORD -> R.string.ui_nevernyy_tekuschiy_parol
                    DeleteOwnAccountResult.FORBIDDEN -> R.string.ui_udalenie_dostupno_tolko_ucheniku
                    DeleteOwnAccountResult.ACTIVE_RESERVATIONS -> R.string.ui_otmenite_dostupnye_dlya_otmeny_bronirovaniya_ili_obrati
                    DeleteOwnAccountResult.UNKNOWN_OUTCOME -> R.string.ui_ne_udalos_podtverdit_rezultat_udaleniya_proverte_sostoy
                    else -> null
                }) }
            }
        }
    }

    private fun verifyDeletion() {
        if (!state.value.deletionOutcomeUnknown) return
        runAction { when (val result = restore()) {
            is RestoreSessionResult.Restored -> { mutableState.update { it.copy(session = result.session, deletionOutcomeUnknown = false, deletionError = R.string.ui_akkaunt_dostupen_pri_neobhodimosti_povtorite_udalenie) } }
            RestoreSessionResult.NoSession -> mutableState.update { AuthState(page = AuthPage.LOGIN, notice = R.string.ui_sessiya_zavershena_ne_udalos_podtverdit_rezultat_udalen) }
            RestoreSessionResult.RetryableFailure -> mutableState.update { it.copy(deletionError = R.string.ui_ne_udalos_proverit_sostoyanie_akkaunta_proverte_podklyu) }
        } }
    }

    private fun submit() {
        val s = state.value
        if (!s.canSubmit()) return
        if (s.page == AuthPage.REGISTER && (!s.acceptedTerms || !s.acceptedDataProcessing)) {
            mutableState.update { it.copy(error = R.string.ui_dlya_registratsii_otmette_oba_soglasiya) }; return
        }
        if (s.page == AuthPage.REGISTER && s.password != s.repeatPassword) {
            mutableState.update { it.copy(error = R.string.ui_paroli_ne_sovpadayut) }; return
        }
        val gradeAndLetter = Regex("^\\s*(\\d{1,2})\\s*([^\\d\\s]+)\\s*$").matchEntire(s.schoolClass)
        if (s.page == AuthPage.REGISTER && gradeAndLetter == null) {
            mutableState.update { it.copy(error = R.string.ui_ukazhite_klass_naprimer_8a) }; return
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
                    AuthError.LOGIN_ALREADY_EXISTS -> R.string.ui_login_uzhe_zanyat_vyberite_drugoy_login
                    AuthError.INVALID_CREDENTIALS -> R.string.ui_nevernye_dannye_proverte_login_i_parol
                    AuthError.INVALID_DATA -> R.string.ui_proverte_pravilnost_zapolneniya_poley
                    AuthError.TEMPORARY_FAILURE -> R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit_2
                    AuthError.UNKNOWN -> R.string.ui_ne_udalos_vypolnit_zapros_poprobuyte_eschyo_raz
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
        mutableState.update { it.copy(page = page, session = session, localCatalog = null, password = "", repeatPassword = "", error = null) }
        if (page == AuthPage.ACTIVE) effectChannel.send(AuthEffect.Authenticated(session))
    }

    private fun runAction(action: suspend () -> Unit) {
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch { try { action() } finally { mutableState.update { it.copy(busy = false) } } }
    }
}
