package ru.bookio.bookio.presentation.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.R
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.AuthColors
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.BookioFontWeight
import ru.bookio.bookio.presentation.ui.theme.bookioAuthColors
import ru.bookio.bookio.presentation.components.BookioFloatingLabel
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors
import ru.bookio.bookio.presentation.accountdeletion.AccountDeletionContent

@Composable
fun AuthRoute(viewModel: AuthViewModel, onAuthenticated: (AuthSession) -> Unit, activeContent: @Composable ((AuthSession, () -> Unit) -> Unit)? = null, onStudents: (() -> Unit)? = null, onReservations: (() -> Unit)? = null, onRequests: (() -> Unit)? = null, onFavorites: (() -> Unit)? = null, profileState: MutableState<Boolean>? = null, onProfileBack: (() -> Unit)? = null, onCatalog: (() -> Unit)? = null, profileAsDestination: Boolean = false) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localProfileState = remember { mutableStateOf(false) }
    var showingProfile by (profileState ?: localProfileState)
    LaunchedEffect(state.page) { if (state.page in setOf(AuthPage.LOGIN, AuthPage.REGISTER, AuthPage.WAITING, AuthPage.REJECTED)) showingProfile = false }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { if (it is AuthEffect.Authenticated) onAuthenticated(it.session) }
    }
    val session = state.session
    if (state.page == AuthPage.ACTIVE && session != null && activeContent != null && (!showingProfile || profileAsDestination)) {
        activeContent(session) { showingProfile = true }
    } else {
        if (state.page == AuthPage.ACTIVE && showingProfile) {
            BackHandler { if (onProfileBack != null) onProfileBack() else showingProfile = false }
            ProfileScreen(session = state.session, busy = state.busy, onIntent = viewModel::accept, onBack = { if (onProfileBack != null) onProfileBack() else showingProfile = false }, onStudents = onStudents?.let { navigate -> { navigate(); showingProfile = false } }, onReservations = onReservations?.let { navigate -> { navigate(); showingProfile = false } }, onRequests = onRequests?.let { navigate -> { navigate(); showingProfile = false } }, onFavorites = onFavorites?.let { navigate -> { navigate(); showingProfile = false } }, onCatalog = { if (onCatalog != null) onCatalog() else showingProfile = false })
        } else if (session?.user?.role == UserRole.STUDENT && session.user.status == AccountStatus.ACTIVE && state.page == AuthPage.DELETE_ACCOUNT) {
            Column(Modifier.fillMaxSize().background(bookioAuthColors().background).safeDrawingPadding()) {
                Box(Modifier.weight(1f)) { AuthScreen(state, viewModel::accept) }
                BookioNavigationBar(bookioCatalogColors(),
                    onCatalog = { viewModel.accept(AuthIntent.ReturnToActive); if (onCatalog != null) onCatalog() else showingProfile = false },
                    onProfile = { viewModel.accept(AuthIntent.ReturnToActive); showingProfile = true },
                    librarian = false, profileSelected = true,
                    onReservations = onReservations?.let { navigate -> { viewModel.accept(AuthIntent.ReturnToActive); navigate(); showingProfile = false } },
                    onFavorites = onFavorites?.let { navigate -> { viewModel.accept(AuthIntent.ReturnToActive); navigate(); showingProfile = false } },
                    enabled = !state.busy)
            }
        } else AuthScreen(state, viewModel::accept)
    }
}

@Composable
fun AuthScreen(state: AuthState, onIntent: (AuthIntent) -> Unit) {
    val c = bookioAuthColors()
    BackHandler(enabled = state.page in setOf(AuthPage.REGISTER, AuthPage.LEGAL, AuthPage.DOCUMENT, AuthPage.DELETE_ACCOUNT)) {
        if (!state.busy) onIntent(if (state.page == AuthPage.REGISTER) AuthIntent.OpenLogin else AuthIntent.Back)
    }
    Box(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        when (state.page) {
            AuthPage.LOCAL_CATALOG -> Unit
            AuthPage.LOGIN, AuthPage.REGISTER -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp),
            ) {
                if (state.page == AuthPage.LOGIN) {
                    Spacer(Modifier.height(66.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painter = painterResource(R.drawable.bookio_logo), contentDescription = null, modifier = Modifier.size(58.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(R.string.app_name), color = c.text, fontSize = BookioTextSize.brand, fontWeight = BookioFontWeight.bold)
                    }
                    Spacer(Modifier.height(72.dp))
                    Text(stringResource(R.string.auth_welcome), color = c.text, fontSize = BookioTextSize.screenTitle, lineHeight = BookioTextSize.headingLineHeight, fontWeight = BookioFontWeight.bold)
                    Text(stringResource(R.string.auth_tagline), color = c.muted, fontSize = BookioTextSize.helper)
                    Text(stringResource(R.string.auth_demo), color = c.link, fontSize = BookioTextSize.helper)
                    Spacer(Modifier.height(48.dp))
                } else {
                    Spacer(Modifier.height(24.dp))
                    Text("←", Modifier.clickable(enabled = !state.busy) { onIntent(AuthIntent.OpenLogin) }, color = c.link, fontSize = BookioTextSize.screenTitle)
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.ui_sozdanie_akkaunta), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                    Text(stringResource(R.string.ui_zaregistriruytes_chtoby_bronirovat_knigi), color = c.muted, fontSize = BookioTextSize.helper)
                    Text(stringResource(R.string.auth_demo), color = c.link, fontSize = BookioTextSize.helper)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.ui_mozhno_ukazat_vymyshlennye_familiyu_i_imya_a_takzhe_otc), color = c.muted, fontSize = BookioTextSize.helper)
                    Spacer(Modifier.height(12.dp))
                    AuthInput(state.lastName, stringResource(R.string.ui_familiya), AuthField.LAST_NAME, state.busy, c, onIntent, error = state.visibleError(AuthField.LAST_NAME))
                    AuthInput(state.firstName, stringResource(R.string.ui_imya), AuthField.FIRST_NAME, state.busy, c, onIntent, error = state.visibleError(AuthField.FIRST_NAME))
                    AuthInput(state.middleName, stringResource(R.string.ui_otchestvo_neobyazatelno), AuthField.MIDDLE_NAME, state.busy, c, onIntent, error = state.visibleError(AuthField.MIDDLE_NAME))
                    AuthInput(state.schoolClass, stringResource(R.string.ui_klass_naprimer_8a), AuthField.SCHOOL_CLASS, state.busy, c, onIntent, error = state.visibleError(AuthField.SCHOOL_CLASS))
                }
                AuthInput(state.login, stringResource(R.string.ui_login), AuthField.LOGIN, state.busy, c, onIntent, error = state.visibleError(AuthField.LOGIN))
                AuthInput(state.password, stringResource(R.string.ui_parol), AuthField.PASSWORD, state.busy, c, onIntent, true, state.visibleError(AuthField.PASSWORD))
                if (state.page == AuthPage.REGISTER) AuthInput(state.repeatPassword, stringResource(R.string.ui_povtorite_parol), AuthField.REPEAT_PASSWORD, state.busy, c, onIntent, true, state.visibleError(AuthField.REPEAT_PASSWORD))
                if (state.page == AuthPage.REGISTER) {
                    ConsentRow(state.acceptedTerms, !state.busy, c, { onIntent(AuthIntent.SetTerms(it)) },
                        stringResource(R.string.ui_ya_prinimayu), stringResource(R.string.ui_polzovatelskoe_soglashenie), stringResource(R.string.ui_i_podtverzhdayu_chto_mne_ispolnilos_18_let),
                        LegalDocument.TERMS, onIntent)
                    ConsentRow(state.acceptedDataProcessing, !state.busy, c, { onIntent(AuthIntent.SetDataProcessing(it)) },
                        stringResource(R.string.ui_ya_dayu), stringResource(R.string.ui_soglasie_na_obrabotku_personalnyh_dannyh), ".",
                        LegalDocument.CONSENT, onIntent)
                    TextButton(onClick = { onIntent(AuthIntent.OpenDocument(LegalDocument.PRIVACY)) }, enabled = !state.busy) { Text(stringResource(R.string.ui_politika_obrabotki_personalnyh_dannyh), color = c.link, fontSize = BookioTextSize.helper) }
                }
                Spacer(Modifier.height(16.dp))
                AuthButton(if (state.busy) { if (state.page == AuthPage.LOGIN) stringResource(R.string.ui_vhodim) else stringResource(R.string.ui_registriruem) } else if (state.page == AuthPage.LOGIN) stringResource(R.string.ui_voyti) else stringResource(R.string.ui_sozdat_akkaunt), state.canSubmit(), c) { onIntent(AuthIntent.Submit) }
                Spacer(Modifier.height(18.dp))
                TextButton(onClick = { onIntent(if (state.page == AuthPage.LOGIN) AuthIntent.OpenRegistration else AuthIntent.OpenLogin) }, enabled = !state.busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (state.page == AuthPage.LOGIN) stringResource(R.string.ui_net_akkaunta_zaregistrirovatsya) else stringResource(R.string.ui_uzhe_est_akkaunt_voyti), color = c.link, fontSize = BookioTextSize.bodySmall)
                }
            }
            AuthPage.LOADING -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.app_name), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_proveryaem_uchyotnuyu_zapis), color = c.muted)
                Spacer(Modifier.height(32.dp)); CircularProgressIndicator(Modifier.size(20.dp), color = c.primary, strokeWidth = 2.dp)
            }
            AuthPage.WAITING -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Spacer(Modifier.height(40.dp)); Text(stringResource(R.string.app_name), color = c.text, fontSize = BookioTextSize.toolbarTitle, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(52.dp))
                Surface(color = c.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(26.dp)) {
                        Text("◷", color = c.link, fontSize = BookioTextSize.statusIcon, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(40.dp)); Text(stringResource(R.string.ui_zayavka_otpravlena), color = c.text, fontSize = BookioTextSize.cardTitle, fontWeight = BookioFontWeight.bold)
                        Spacer(Modifier.height(16.dp)); Text(stringResource(R.string.ui_ozhidayte_podtverzhdeniya_bibliotekarya), color = c.text, fontWeight = BookioFontWeight.medium)
                        Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_posle_odobreniya_uchyotnoy_zapisi_vy_smozhete_polzovats), color = c.muted)
                        Spacer(Modifier.height(40.dp)); Text(stringResource(R.string.ui_esli_ozhidanie_zatyanulos_obratites_k_bibliotekaryu), color = c.muted)
                    }
                }
                Spacer(Modifier.height(36.dp)); AuthButton(stringResource(R.string.ui_proverit_status), !state.busy, c) { onIntent(AuthIntent.Restore) }
                TextButton(onClick = { onIntent(AuthIntent.OpenDeleteAccount) }, enabled = !state.busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.ui_udalit_akkaunt_2), color = BookioColors.error) }
                TextButton(onClick = { onIntent(AuthIntent.Logout) }, enabled = !state.busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.ui_vyyti_iz_akkaunta), color = c.link) }
            }
            AuthPage.REJECTED, AuthPage.RETRY -> Column(Modifier.fillMaxSize().padding(16.dp)) {
                Spacer(Modifier.height(34.dp)); Text(if (state.page == AuthPage.REJECTED) stringResource(R.string.ui_registratsiya) else stringResource(R.string.ui_vhod), color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(40.dp)); Text(if (state.page == AuthPage.REJECTED) stringResource(R.string.ui_registratsiya_otklonena) else stringResource(R.string.ui_ne_udalos_proverit_sessiyu), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(20.dp))
                Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.page == AuthPage.REJECTED) stringResource(R.string.ui_dostup_poka_nedostupen_n_nispravte_dannye_i_otpravte_za) else stringResource(R.string.ui_net_svyazi_s_serverom_n_nproverte_podklyuchenie_k_inter), Modifier.padding(18.dp), color = c.text)
                }
                Spacer(Modifier.weight(1f))
                AuthButton(if (state.page == AuthPage.REJECTED) stringResource(R.string.ui_zaregistrirovatsya_snova) else stringResource(R.string.ui_povtorit), !state.busy, c) { onIntent(if (state.page == AuthPage.REJECTED) AuthIntent.OpenRegistration else AuthIntent.Restore) }
                if (state.page == AuthPage.REJECTED) TextButton(onClick = { onIntent(AuthIntent.OpenDeleteAccount) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_udalit_akkaunt_2), color = BookioColors.error) }
                TextButton(onClick = { onIntent(AuthIntent.Logout) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_vyyti_iz_akkaunta), color = c.link) }
                Spacer(Modifier.height(50.dp))
            }
            AuthPage.ACTIVE -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.ui_vhod_vypolnen), color = c.text, fontSize = BookioTextSize.title, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(12.dp))
                Text(if (state.session?.user?.role == UserRole.LIBRARIAN) stringResource(R.string.ui_bibliotekar) else stringResource(R.string.ui_uchenik), color = c.muted)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.ui_osnovnoy_razdel_prilozheniya_poka_razrabatyvaetsya), color = c.muted)
                Spacer(Modifier.height(24.dp))
                AuthButton(stringResource(R.string.ui_pravovaya_informatsiya), !state.busy, c) { onIntent(AuthIntent.OpenLegal) }
                TextButton(onClick = { onIntent(AuthIntent.OpenDeleteAccount) }, enabled = !state.busy) { Text(stringResource(R.string.ui_udalit_akkaunt_2), color = BookioColors.error) }
                AuthButton(stringResource(R.string.ui_vyyti_iz_akkaunta), !state.busy, c) { onIntent(AuthIntent.Logout) }
            }
            AuthPage.LEGAL, AuthPage.DOCUMENT, AuthPage.DELETE_ACCOUNT -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(24.dp))
                Text("‹", Modifier.clickable { onIntent(AuthIntent.Back) }.padding(end = 20.dp, bottom = 16.dp), color = c.link, fontSize = BookioTextSize.brand)
                val title = when (state.page) {
                    AuthPage.LEGAL -> stringResource(R.string.ui_pravovaya_informatsiya)
                    AuthPage.DOCUMENT -> state.document?.title?.let { stringResource(it) }.orEmpty()
                    else -> stringResource(R.string.ui_udalenie_akkaunta)
                }
                Text(title, color = c.text, fontSize = BookioTextSize.title, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(24.dp))
                when (state.page) {
                    AuthPage.LEGAL -> {
                        Text(stringResource(R.string.ui_dokumenty_bookio), color = c.muted, fontSize = BookioTextSize.bodySmall)
                        Spacer(Modifier.height(20.dp))
                        LegalDocument.entries.forEach { document ->
                            Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).clickable { onIntent(AuthIntent.OpenDocument(document)) }) {
                                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(document.title), color = c.text, modifier = Modifier.weight(1f)); Text("›", color = c.link)
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp)); Text(stringResource(R.string.ui_dlya_obrascheniy_pustobaev_k_a_edu_mirea_ru), color = c.muted, fontSize = BookioTextSize.helper)
                    }
                    AuthPage.DOCUMENT -> {
                        Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp).heightIn(min = 260.dp)) {
                                val context = LocalContext.current
                                val document = state.document
                                val text = remember(document) {
                                    val resource = when (document) {
                                        LegalDocument.TERMS -> R.raw.legal_terms
                                        LegalDocument.CONSENT -> R.raw.legal_consent
                                        LegalDocument.PRIVACY -> R.raw.legal_privacy
                                        null -> null
                                    }
                                    resource?.let { context.resources.openRawResource(it).bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() } }.orEmpty()
                                }
                                Text(text, color = c.text)
                            }
                        }
                        Spacer(Modifier.height(24.dp)); Text(stringResource(R.string.ui_prokrutite_chtoby_prochitat_dokument_tselikom), color = c.muted, fontSize = BookioTextSize.helper)
                    }
                    AuthPage.DELETE_ACCOUNT -> {
                        AccountDeletionContent(password = state.deletionPassword, onPasswordChange = { onIntent(AuthIntent.ChangeDeletionPassword(it)) }, onDelete = { onIntent(AuthIntent.ConfirmDeletion) }, onCancel = { onIntent(AuthIntent.Back) }, available = true, busy = state.busy, error = state.deletionError?.let { stringResource(it) }, outcomeUnknown = state.deletionOutcomeUnknown, onVerify = { onIntent(AuthIntent.VerifyDeletion) })
                    }
                    else -> Unit
                }
            }
        }
        if (state.confirmingDeletion) AlertDialog(onDismissRequest = { onIntent(AuthIntent.DismissDeletionConfirmation) }, title = { Text(stringResource(R.string.ui_udalit_akkaunt)) }, text = { Text(stringResource(R.string.ui_profil_sessii_izbrannoe_i_otzyvy_budut_udaleny_v_zakryt_2)) }, confirmButton = { TextButton(onClick = { onIntent(AuthIntent.DeleteAccount) }, enabled = !state.busy) { Text(if (state.busy) stringResource(R.string.ui_udalyaem) else stringResource(R.string.ui_udalit), color = BookioColors.error) } }, dismissButton = { TextButton(onClick = { onIntent(AuthIntent.DismissDeletionConfirmation) }, enabled = !state.busy) { Text(stringResource(R.string.ui_otmena)) } })
        state.notice?.let { message -> AlertDialog(onDismissRequest = { onIntent(AuthIntent.DismissNotice) }, text = { Text(stringResource(message)) }, confirmButton = { TextButton(onClick = { onIntent(AuthIntent.DismissNotice) }) { Text(stringResource(R.string.ui_ponyatno)) } }) }
        state.error?.let { message -> AlertDialog(onDismissRequest = { onIntent(AuthIntent.DismissError) }, title = { Text(stringResource(R.string.ui_ne_udalos_vypolnit_deystvie)) }, text = { Text(stringResource(message)) }, confirmButton = { TextButton(onClick = { onIntent(AuthIntent.DismissError) }) { Text(stringResource(R.string.ui_ponyatno)) } }) }
    }
}

@Suppress("DEPRECATION")
@Composable private fun ConsentRow(checked: Boolean, enabled: Boolean, c: AuthColors, onCheckedChange: (Boolean) -> Unit,
    prefix: String, link: String, suffix: String, document: LegalDocument, onIntent: (AuthIntent) -> Unit,
    secondLink: String? = null, secondDocument: LegalDocument? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled, modifier = Modifier.size(40.dp),
            colors = CheckboxDefaults.colors(checkedColor = BookioColors.fieldFocus))
        val text = buildAnnotatedString {
            append(prefix)
            pushStringAnnotation("document", document.name)
            withStyle(SpanStyle(color = c.link, textDecoration = TextDecoration.Underline)) { append(link) }
            pop()
            append(suffix)
            if (secondLink != null && secondDocument != null) {
                pushStringAnnotation("document", secondDocument.name)
                withStyle(SpanStyle(color = c.link, textDecoration = TextDecoration.Underline)) { append(secondLink) }
                pop(); append(".")
            }
        }
        ClickableText(text = text, modifier = Modifier.weight(1f).padding(top = 8.dp), style = TextStyle(color = c.text, fontSize = BookioTextSize.helper, lineHeight = BookioTextSize.helperLineHeight), onClick = { offset ->
            text.getStringAnnotations("document", offset, offset).firstOrNull()?.let { onIntent(AuthIntent.OpenDocument(LegalDocument.valueOf(it.item))) }
        })
    }
}

private fun AuthState.visibleError(field: AuthField): Int? = if (field in touched) fieldError(field) else null

@Composable private fun AuthInput(value: String, label: String, field: AuthField, busy: Boolean, c: AuthColors, onIntent: (AuthIntent) -> Unit, password: Boolean = false, error: Int? = null) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val floating = focused || value.isNotEmpty()
    val inputSurface = c.fieldSurface
    OutlinedTextField(value = value, onValueChange = { onIntent(AuthIntent.Change(field, it)) }, enabled = !busy,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(stringResource(it), color = BookioColors.error) } },
        label = { BookioFloatingLabel(label, floating, inputSurface) },
        interactionSource = interactionSource,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
        shape = RoundedCornerShape(8.dp), colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = inputSurface, unfocusedContainerColor = inputSurface, disabledContainerColor = inputSurface,
            errorContainerColor = inputSurface,
            focusedTextColor = c.text, unfocusedTextColor = c.text, disabledTextColor = c.text,
            focusedBorderColor = BookioColors.fieldFocus, unfocusedBorderColor = BookioColors.fieldOutline, disabledBorderColor = BookioColors.fieldOutline,
            errorBorderColor = BookioColors.error, errorLabelColor = BookioColors.error, errorCursorColor = BookioColors.error,
            focusedLabelColor = c.focusedLabel, unfocusedLabelColor = c.muted, disabledLabelColor = c.muted,
            cursorColor = BookioColors.fieldFocus))
}

@Composable private fun AuthButton(text: String, enabled: Boolean, c: AuthColors, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.primary), shape = RoundedCornerShape(50)) { Text(text) }
}
