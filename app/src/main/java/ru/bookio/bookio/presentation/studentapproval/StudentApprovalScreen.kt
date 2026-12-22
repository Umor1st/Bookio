package ru.bookio.bookio.presentation.studentapproval

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.components.RefreshableList
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun StudentApprovalRoute(viewModel: StudentApprovalViewModel, onBack: () -> Unit, onSignInRequired: () -> Unit, onProfile: () -> Unit = {}, onRequests: (() -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.accept(StudentApprovalIntent.Retry); viewModel.effects.collect { if (it is StudentApprovalEffect.SignInRequired) onSignInRequired() } }
    StudentApprovalScreen(state, viewModel::accept, onBack, onProfile, onRequests, onCatalog)
}

@Composable
fun StudentApprovalScreen(state: StudentApprovalState, onIntent: (StudentApprovalIntent) -> Unit, onBack: () -> Unit, onProfile: () -> Unit = {}, onRequests: (() -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val c = bookioCatalogColors()
    BackHandler { if (state.confirmation != null) onIntent(StudentApprovalIntent.CancelReject) else onBack() }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
      Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(24.dp))
        if (state.confirmation != null) {
            TextButton(onClick = { onIntent(StudentApprovalIntent.CancelReject) }, enabled = !state.busy) { Text(stringResource(R.string.ui_registratsiya_uchenika), color = c.text) }
            Spacer(Modifier.height(32.dp))
            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(state.confirmation.fullName(), color = c.text, fontWeight = BookioFontWeight.bold)
                    Text(stringResource(R.string.ui_klass_2, state.confirmation.grade.toString(), state.confirmation.classLetter.toString(), state.confirmation.login.toString()), color = c.muted)
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.ui_otklonit_registratsiyu), color = c.text, fontWeight = BookioFontWeight.bold)
                    Text(stringResource(R.string.ui_uchenik_uvidit_status_posle_vhoda), color = c.muted)
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = { onIntent(StudentApprovalIntent.Reject) }, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error), modifier = Modifier.fillMaxWidth()) { Text(if (state.busy) stringResource(R.string.ui_vypolnyaetsya) else stringResource(R.string.ui_otklonit)) }
            TextButton(onClick = { onIntent(StudentApprovalIntent.CancelReject) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_nazad), color = c.accent) }
        } else {
            Text(stringResource(R.string.nav_students), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
            TextButton(onClick = onBack) { Text(stringResource(R.string.ui_k_spisku_uchenikov), color = c.accent) }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.ui_zayavki_na_registratsiyu), color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.sectionTitle)
            Text(stringResource(R.string.ui_ozhidayut_podtverzhdeniya, state.total.toString()), color = c.muted, fontSize = BookioTextSize.helper)
            Spacer(Modifier.height(16.dp))
            RefreshableList(refreshing = state.loading, empty = state.students.isEmpty(), onRefresh = { onIntent(StudentApprovalIntent.Retry) }, modifier = Modifier.weight(1f).fillMaxWidth(), canRefresh = !state.loadingMore && !state.busy) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                state.error != null && state.students.isEmpty() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(stringResource(state.error), color = c.text)
                    Button(onClick = { onIntent(StudentApprovalIntent.Retry) }) { Text(stringResource(R.string.ui_povtorit)) }
                }
                state.students.isEmpty() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.ui_novyh_zayavok_poka_net), color = c.text, fontWeight = BookioFontWeight.bold)
                    Text(stringResource(R.string.ui_zayavki_poyavyatsya_zdes_posle_registratsii), color = c.muted, fontSize = BookioTextSize.helper)
                }
                else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.students, key = { it.id }) { student ->
                        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(44.dp).background(c.background, CircleShape), contentAlignment = Alignment.Center) { Text(student.firstName.take(1), color = c.accent) }
                                    Spacer(Modifier.width(12.dp))
                                    Column { Text(student.fullName(), color = c.text, fontWeight = BookioFontWeight.bold); Text(stringResource(R.string.ui_klass_3, student.grade.toString(), student.classLetter.toString()), color = c.muted) }
                                }
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.ui_login_2, student.login.toString()), color = c.muted)
                                Text(stringResource(R.string.ui_ozhidaet_odobreniya), color = c.muted, fontSize = BookioTextSize.helper)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onIntent(StudentApprovalIntent.Approve(student)) }, enabled = !state.busy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_odobrit)) }
                                    TextButton(onClick = { onIntent(StudentApprovalIntent.AskReject(student)) }, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.ui_otklonit), color = BookioColors.error) }
                                }
                            }
                        }
                    }
                    if (state.students.size < state.total || state.error != null) item {
                        TextButton(onClick = { onIntent(StudentApprovalIntent.LoadMore) }, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) { Text(if (state.loadingMore) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_povtorit_zagruzku) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) }
                    }
                }
            }
            }
        }
      }
        if (state.confirmation == null) {
            BookioNavigationBar(c, onCatalog = onCatalog, onProfile = onProfile, librarian = true, profileSelected = false, onStudents = onBack, studentsSelected = true, onRequests = onRequests)
        }
        state.message?.let { message ->
            AlertDialog(onDismissRequest = { onIntent(StudentApprovalIntent.DismissMessage) }, text = { Text(if (message.studentName == null) stringResource(message.textRes) else stringResource(message.textRes, message.studentName)) }, confirmButton = { TextButton(onClick = { onIntent(StudentApprovalIntent.DismissMessage) }) { Text(stringResource(R.string.ui_ponyatno)) } })
        }
    }
}

private fun Student.fullName() = listOfNotNull(lastName, firstName, middleName).joinToString(" ")
