package ru.bookio.bookio.presentation.reservationdecisions

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.components.RefreshableList
import ru.bookio.bookio.presentation.ui.theme.*
import ru.bookio.bookio.presentation.reservations.reservationDate

@Composable fun LibrarianRequestsRoute(viewModel: LibrarianRequestsViewModel, onCatalog: () -> Unit, onStudents: (() -> Unit)?, onProfile: () -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.effects.collect { if (it is LibrarianRequestsEffect.SignInRequired) onSignInRequired() } }
    LibrarianRequestsScreen(state, viewModel::accept, onCatalog, onStudents, onProfile)
}

@Composable fun LibrarianRequestsScreen(state: LibrarianRequestsState, onIntent: (LibrarianRequestsIntent) -> Unit, onCatalog: () -> Unit, onStudents: (() -> Unit)?, onProfile: () -> Unit) {
    val c = bookioCatalogColors()
    BackHandler(enabled = state.page != RequestPage.LIST) { onIntent(LibrarianRequestsIntent.Back) }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            if (state.page == RequestPage.LIST) {
                Text(stringResource(R.string.nav_requests), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf(ReservationStatus.PROCESSING to stringResource(R.string.ui_v_obrabotke), ReservationStatus.APPROVED to stringResource(R.string.ui_odobreny), ReservationStatus.ISSUED to stringResource(R.string.ui_vydany), ReservationStatus.OVERDUE to stringResource(R.string.ui_prosrocheny), null to stringResource(R.string.ui_vse_aktivnye), ReservationStatus.COMPLETED to stringResource(R.string.ui_zaversheny), ReservationStatus.REJECTED to stringResource(R.string.ui_otkloneny)).forEach { (status, title) ->
                        TextButton(onClick = { onIntent(LibrarianRequestsIntent.Filter(status)) }, enabled = !state.loading && !state.busy) { Text(title, color = if (state.filter == status) c.accent else c.muted, fontSize = BookioTextSize.bodySmall) }
                    }
                }
                RefreshableList(refreshing = state.loading && state.items.isEmpty(), empty = state.items.isEmpty(), onRefresh = { onIntent(LibrarianRequestsIntent.Reload) }, modifier = Modifier.weight(1f).fillMaxWidth(), canRefresh = !state.loading && !state.busy) {
                when {
                    state.loading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                    state.error != null && state.items.isEmpty() -> Column { RequestPanel { Text(requestError(state.error), color = c.text) }; TextButton(onClick = { onIntent(LibrarianRequestsIntent.Reload) }) { Text(stringResource(R.string.ui_povtorit), color = c.accent) } }
                    state.items.isEmpty() -> RequestPanel { Text(stringResource(R.string.ui_zayavok_poka_net), color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_novye_zayavki_poyavyatsya_zdes), color = c.muted) }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(state.items, key = { it.reservation.id }) { item ->
                            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = !state.busy) { onIntent(LibrarianRequestsIntent.Open(item.reservation.id)) }) {
                                Column(Modifier.padding(16.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(studentName(item.student), color = c.text, fontWeight = BookioFontWeight.bold, modifier = Modifier.weight(1f)); Text(requestStatus(item.reservation.status), color = c.accent, fontSize = BookioTextSize.helper) }
                                    Spacer(Modifier.height(8.dp)); Text(listOfNotNull(studentClass(item.student), item.reservation.book.title).joinToString(" · "), color = c.muted)
                                    Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_zayavka_ot, item.reservation.createdAt.toString().take(10).toString()), color = c.muted, fontSize = BookioTextSize.helper)
                                    Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_podrobnee), color = c.accent, fontSize = BookioTextSize.bodySmall)
                                }
                            }
                        }
                        if (state.hasMore) item { TextButton(onClick = { onIntent(LibrarianRequestsIntent.LoadMore) }, enabled = !state.loading) { Text(if (state.loading) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_povtorit_zagruzku) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) } }
                    }
                }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.primary)
                if (state.error != null && state.items.isNotEmpty()) Text(requestError(state.error), color = BookioColors.error)
            } else {
                TextButton(onClick = { onIntent(LibrarianRequestsIntent.Back) }, enabled = !state.busy) { Text("‹   " + when (state.page) { RequestPage.APPROVE -> stringResource(R.string.ui_odobrenie_zayavki); RequestPage.REJECT -> stringResource(R.string.ui_otklonenie_zayavki); RequestPage.CANCEL -> stringResource(R.string.ui_otmena_zayavki); else -> stringResource(R.string.ui_informatsiya_o_zayavke) }, color = c.text, fontSize = BookioTextSize.sectionTitle) }
                val item = state.selected
                if (item != null) {
                    Spacer(Modifier.height(20.dp))
                    Text(if (state.page == RequestPage.REJECT) stringResource(R.string.ui_otklonit_zayavku_na_knigu) else if (state.page == RequestPage.CANCEL) stringResource(R.string.ui_otmenit_zayavku_2) else requestStatus(item.reservation.status), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    RequestPanel {
                        Text(listOfNotNull(studentName(item.student), studentClass(item.student)).joinToString(" · "), color = c.text, fontWeight = BookioFontWeight.medium)
                        Spacer(Modifier.height(8.dp)); Text(item.reservation.book.title, color = c.text)
                        Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_uchenik_zaprosil_dney, item.reservation.requestedDurationDays.days.toString()), color = c.muted, fontSize = BookioTextSize.helper)
                        item.reservation.approvedDurationDays?.let { Text(stringResource(R.string.ui_podtverzhdyonnyy_srok_dney, it.days.toString()), color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.pickupDeadlineAt?.let { Text(stringResource(R.string.ui_poluchit_do, reservationDate(it).toString()), color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.issuedAt?.let { Text(stringResource(R.string.ui_vydana, reservationDate(it).toString()), color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.dueAt?.let { Text(stringResource(R.string.ui_vernut_do, reservationDate(it).toString()), color = if (item.reservation.status == ReservationStatus.OVERDUE) BookioColors.error else c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.closedAt?.let { Text(stringResource(R.string.ui_zavershena, reservationDate(it).toString()), color = c.muted, fontSize = BookioTextSize.helper) }
                        item.reservation.rejectionReason?.let { Text(stringResource(R.string.ui_prichina, it.toString()), color = c.muted, fontSize = BookioTextSize.helper) }
                    }
                    Spacer(Modifier.height(20.dp))
                    if (state.page == RequestPage.APPROVE) {
                        Text(stringResource(R.string.ui_itogovyy_srok_vydachi), color = c.text, fontWeight = BookioFontWeight.bold)
                        LoanDuration.entries.forEach { value -> Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(c.surface, RoundedCornerShape(12.dp)).clickable(enabled = !state.busy) { onIntent(LibrarianRequestsIntent.Duration(value)) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = state.duration == value, onClick = { onIntent(LibrarianRequestsIntent.Duration(value)) }, enabled = !state.busy); Text(stringResource(R.string.ui_dney, value.days.toString()), color = c.text)
                        } }
                        Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_srok_vozvrata_otschityvaetsya_ot_fakticheskoy_vydachi_k), color = c.muted, fontSize = BookioTextSize.helper)
                    }
                    if (state.page == RequestPage.REJECT) OutlinedTextField(value = state.reason, onValueChange = { onIntent(LibrarianRequestsIntent.Reason(it)) }, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ui_poyasnenie_neobyazatelno)) }, enabled = !state.busy, maxLines = 4)
                    if (state.page == RequestPage.CANCEL) Text(stringResource(R.string.ui_rezerv_budet_osvobozhdyon), color = c.muted)
                    if (state.error != null) { Spacer(Modifier.height(12.dp)); Text(requestError(state.error), color = BookioColors.error) }
                    if (state.error == null) state.notice?.let { Spacer(Modifier.height(12.dp)); Text(stringResource(it), color = c.accent, fontSize = BookioTextSize.bodySmall) }
                    if (state.busy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
                    Spacer(Modifier.weight(1f))
                    if (state.refreshRequired) Button(onClick = { onIntent(LibrarianRequestsIntent.RefreshDetail) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_obnovit_zayavku)) }
                    else if (state.page == RequestPage.DETAIL) {
                        if (item.reservation.status == ReservationStatus.PROCESSING) {
                            Button(onClick = { onIntent(LibrarianRequestsIntent.AskApprove) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_odobrit)) }
                            TextButton(onClick = { onIntent(LibrarianRequestsIntent.AskReject) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_otklonit), color = BookioColors.error) }
                        }
                        if (item.reservation.status == ReservationStatus.APPROVED) {
                            Button(onClick = { onIntent(LibrarianRequestsIntent.Issue) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) stringResource(R.string.ui_vydayom) else stringResource(R.string.ui_vydat)) }
                            TextButton(onClick = { onIntent(LibrarianRequestsIntent.AskCancel) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_otmenit_zayavku), color = BookioColors.error) }
                        }
                        if (item.reservation.status == ReservationStatus.ISSUED || item.reservation.status == ReservationStatus.OVERDUE) Button(onClick = { onIntent(LibrarianRequestsIntent.Return) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) stringResource(R.string.ui_prinimaem) else stringResource(R.string.ui_prinyat_vozvrat)) }
                    } else Button(onClick = { onIntent(LibrarianRequestsIntent.Confirm) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (state.page == RequestPage.CANCEL) BookioColors.error else c.primary)) { Text(if (state.busy) stringResource(R.string.ui_vypolnyaetsya) else when (state.page) { RequestPage.APPROVE -> stringResource(R.string.ui_odobrit_zayavku); RequestPage.REJECT -> stringResource(R.string.ui_otklonit); else -> stringResource(R.string.ui_otmenit_zayavku) }) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = true, profileSelected = false, onStudents = onStudents, onRequests = {}, requestsSelected = true, enabled = !state.busy)
    }
}

@Composable private fun RequestPanel(content: @Composable ColumnScope.() -> Unit) { val c = bookioCatalogColors(); Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), content = content) } }
@Composable
private fun studentName(student: ReservationStudent): String = when (student) {
    is StudentBrief -> "${student.lastName} ${student.firstName}"
    is DeletedStudentBrief -> stringResource(R.string.ui_udalyonnyy_polzovatel)
}
private fun studentClass(student: ReservationStudent): String? = when (student) {
    is StudentBrief -> "${student.grade}${student.classLetter}"
    is DeletedStudentBrief -> null
}
@Composable
private fun requestStatus(status: ReservationStatus) = when (status) { ReservationStatus.PROCESSING -> stringResource(R.string.ui_v_obrabotke); ReservationStatus.APPROVED -> stringResource(R.string.ui_odobreno); ReservationStatus.ISSUED -> stringResource(R.string.ui_vydano); ReservationStatus.OVERDUE -> stringResource(R.string.ui_prosrocheno); ReservationStatus.REJECTED -> stringResource(R.string.ui_otkloneno); ReservationStatus.COMPLETED -> stringResource(R.string.ui_zaversheno) }
@Composable
private fun requestError(error: ReservationError) = when (error) { ReservationError.TEMPORARY_FAILURE -> stringResource(R.string.ui_net_svyazi_s_serverom_obnovite_zayavku_pered_povtorom); ReservationError.INVALID_RESERVATION_STATE -> stringResource(R.string.ui_sostoyanie_zayavki_izmenilos_obnovite_dannye); ReservationError.PICKUP_EXPIRED -> stringResource(R.string.ui_srok_polucheniya_istyok_obnovite_zayavku); ReservationError.INVALID_SESSION -> stringResource(R.string.ui_sessiya_zavershena_voydite_snova); else -> stringResource(R.string.ui_ne_udalos_vypolnit_deystvie_obnovite_dannye_i_povtorite) }
