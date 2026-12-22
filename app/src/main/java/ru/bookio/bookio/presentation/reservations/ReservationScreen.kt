package ru.bookio.bookio.presentation.reservations

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ru.bookio.bookio.presentation.bookcovers.RemoteCoverImage
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.components.RefreshableList
import ru.bookio.bookio.presentation.ui.theme.*
import ru.bookio.bookio.presentation.reviews.ReviewsEffect
import ru.bookio.bookio.presentation.reviews.ReviewsIntent
import ru.bookio.bookio.presentation.reviews.ReviewsViewModel

@Composable
fun ReservationRoute(viewModel: ReservationViewModel, onBack: () -> Unit, onProfile: () -> Unit, onSignInRequired: () -> Unit, onFavorites: (() -> Unit)? = null, reviewsViewModel: ReviewsViewModel? = null, onCatalog: () -> Unit = onBack) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { when (it) {
            ReservationEffect.Created -> { viewModel.accept(ReservationIntent.Load(ReservationGroup.ACTIVE)) }
            ReservationEffect.SignInRequired -> onSignInRequired()
        } }
    }
    val reviewsState = reviewsViewModel?.state?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(reviewsViewModel) {
        reviewsViewModel?.effects?.collect { effect -> when (effect) {
            ReviewsEffect.SignInRequired -> onSignInRequired()
            is ReviewsEffect.Updated -> viewModel.accept(ReservationIntent.Load(viewModel.state.value.group))
            is ReviewsEffect.RefreshBook -> Unit
        } }
    }
    if (reviewsState?.confirmingDelete == true) {
        AlertDialog(onDismissRequest = { reviewsViewModel?.accept(ReviewsIntent.CancelDelete) },
            title = { Text(stringResource(R.string.ui_udalit_retsenziyu)) },
            text = { Column { Text(stringResource(R.string.ui_vasha_otsenka_i_tekst_budut_udaleny)); if (reviewsState.actionError != null) Text(stringResource(R.string.ui_ne_udalos_udalit_retsenziyu_poprobuyte_eschyo_raz), color = BookioColors.error) } },
            confirmButton = { TextButton(onClick = { reviewsViewModel?.accept(ReviewsIntent.Delete) }, enabled = !reviewsState.busy) { Text(if (reviewsState.busy) stringResource(R.string.ui_udalyaem) else stringResource(R.string.ui_udalit)) } },
            dismissButton = { TextButton(onClick = { reviewsViewModel?.accept(ReviewsIntent.CancelDelete) }, enabled = !reviewsState.busy) { Text(stringResource(R.string.ui_otmena)) } })
    }
    ReservationScreen(state, viewModel::accept, onBack, onProfile, onFavorites, reviewsViewModel?.let { vm -> { id -> vm.accept(ReviewsIntent.OpenBook(id)); vm.accept(ReviewsIntent.AskDelete) } }, onCatalog)
}

@Composable
fun ReservationScreen(state: ReservationState, onIntent: (ReservationIntent) -> Unit, onBack: () -> Unit, onProfile: () -> Unit, onFavorites: (() -> Unit)? = null, onDeleteArchivedReview: ((java.util.UUID) -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val c = bookioCatalogColors()
    val back = {
        when {
            state.confirmingCancel -> onIntent(ReservationIntent.DismissCancel)
            state.selected != null -> onIntent(ReservationIntent.CloseDetails)
            state.book != null && !state.submitting -> { onIntent(ReservationIntent.CloseCreate); onBack() }
            state.book == null -> onBack()
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            if (state.book != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", Modifier.clickable(enabled = !state.submitting) { back() }.padding(end = 20.dp), color = c.text, fontSize = BookioTextSize.toolbarTitle)
                    Text(stringResource(R.string.ui_bronirovanie), color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
                }
                Spacer(Modifier.height(24.dp))
                if (state.error != null) {
                    Text(if (state.uncertain) stringResource(R.string.ui_ne_udalos_poluchit_otvet) else stringResource(R.string.ui_ne_udalos_otpravit_zayavku), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    ReservationPanel { Text(reservationError(state.error), color = c.text) }
                } else {
                    ReservationPanel {
                        Text(state.book.title, color = c.text, fontWeight = BookioFontWeight.bold)
                        Spacer(Modifier.height(6.dp))
                        Text(state.book.authors.joinToString(", "), color = c.muted, fontSize = BookioTextSize.bodySmall)
                        Spacer(Modifier.height(22.dp))
                        Text(stringResource(R.string.ui_dostupno_dlya_bronirovaniya), color = c.accent, fontSize = BookioTextSize.helper)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.ui_na_kakoy_srok_nuzhna_kniga), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    LoanDuration.entries.forEach { duration ->
                        Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable(enabled = !state.submitting) { onIntent(ReservationIntent.SelectDuration(duration)) }) {
                            Row(Modifier.height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = state.duration == duration, onClick = { onIntent(ReservationIntent.SelectDuration(duration)) }, enabled = !state.submitting, colors = RadioButtonDefaults.colors(selectedColor = c.text))
                                Text(stringResource(R.string.ui_dney, duration.days.toString()), color = c.text)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.ui_okonchatelnyy_srok_podtverdit_bibliotekar_pri_odobrenii), color = c.muted, fontSize = BookioTextSize.helper)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    if (state.uncertain) { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.Load(ReservationGroup.ACTIVE)) }
                    else if (state.error != null) { onIntent(ReservationIntent.CloseCreate); onBack() }
                    else onIntent(ReservationIntent.Submit)
                }, enabled = !state.submitting, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) {
                    Text(if (state.submitting) stringResource(R.string.ui_otpravlyaem) else if (state.uncertain) stringResource(R.string.ui_moi_bronirovaniya) else if (state.error != null) stringResource(R.string.ui_obnovit_kartochku_knigi) else stringResource(R.string.ui_otpravit_zayavku))
                }
                Spacer(Modifier.height(24.dp))
            } else if (state.selected != null) {
                TextButton(onClick = { if (state.confirmingCancel) onIntent(ReservationIntent.DismissCancel) else onIntent(ReservationIntent.CloseDetails) }, enabled = !state.actionBusy) { Text(if (state.confirmingCancel) stringResource(R.string.ui_otmena_bronirovaniya) else stringResource(R.string.ui_moya_zayavka), color = c.text) }
                Spacer(Modifier.height(24.dp))
                Text(if (state.confirmingCancel) stringResource(R.string.ui_otmenit_zayavku_2) else statusTitle(state.selected.reservation.status), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(16.dp))
                ReservationPanel {
                    val reservation = state.selected.reservation
                    Text(reservation.book.title, color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.ui_zaproshennyy_srok_dney, reservation.requestedDurationDays.days.toString()), color = c.muted)
                    reservation.approvedDurationDays?.let { Text(stringResource(R.string.ui_podtverzhdyonnyy_srok_dney, it.days.toString()), color = c.muted) }
                    reservation.pickupDeadlineAt?.let { Text(stringResource(R.string.ui_poluchit_do, reservationDate(it).toString()), color = c.muted) }
                    reservation.issuedAt?.let { Text(stringResource(R.string.ui_vydana, reservationDate(it).toString()), color = c.muted) }
                    reservation.dueAt?.let { Text(stringResource(R.string.ui_vernut_do, reservationDate(it).toString()), color = if (reservation.status == ReservationStatus.OVERDUE) BookioColors.error else c.muted) }
                    reservation.closedAt?.let { Text(stringResource(R.string.ui_zavershena, reservationDate(it).toString()), color = c.muted) }
                    reservation.closeReason?.let { Text(stringResource(closeReasonText(it)), color = c.muted) }
                    if (reservation.status == ReservationStatus.OVERDUE) Text(stringResource(R.string.ui_vernite_prosrochennuyu_knigu_v_biblioteku), color = BookioColors.error)
                    reservation.rejectionReason?.let { Text(stringResource(R.string.ui_prichina, it.toString()), color = c.muted) }
                    if (state.confirmingCancel) { Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_posle_otmeny_rezerv_budet_osvobozhdyon), color = c.muted) }
                }
                state.actionError?.let { error -> Spacer(Modifier.height(12.dp)); Text(if (error == ReservationError.TEMPORARY_FAILURE) stringResource(R.string.ui_ne_udalos_poluchit_otvet_obnovite_zayavku_pered_povtoro) else stringResource(R.string.ui_sostoyanie_zayavki_moglo_izmenitsya_obnovite_dannye), color = BookioColors.error) }
                if (state.actionBusy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
                Spacer(Modifier.weight(1f))
                if (state.refreshRequired) Button(onClick = { onIntent(ReservationIntent.RefreshSelected) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_obnovit_zayavku)) }
                else if (state.confirmingCancel) Button(onClick = { onIntent(ReservationIntent.ConfirmCancel) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) { Text(if (state.actionBusy) stringResource(R.string.ui_vypolnyaetsya) else stringResource(R.string.ui_otmenit_bronirovanie)) }
                else if (state.selected.reservation.status in setOf(ReservationStatus.PROCESSING, ReservationStatus.APPROVED)) Button(onClick = { onIntent(ReservationIntent.AskCancel) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_otmenit_zayavku)) }
                Spacer(Modifier.height(24.dp))
            } else {
                Text(stringResource(R.string.ui_moi_bronirovaniya), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                if (state.created != null) {
                    Spacer(Modifier.height(12.dp))
                    ReservationPanel { Text(stringResource(R.string.ui_zayavka_uspeshno_otpravlena), color = c.accent) }
                }
                Row(Modifier.fillMaxWidth()) {
                    ReservationGroup.entries.forEach { group -> TextButton(onClick = { onIntent(ReservationIntent.Load(group)) }, enabled = !state.loading) { Text(if (group == ReservationGroup.ACTIVE) stringResource(R.string.ui_aktivnye) else stringResource(R.string.ui_zavershyonnye), color = if (state.group == group) c.accent else c.muted) } }
                }
                RefreshableList(refreshing = state.loading && state.items.isEmpty(), empty = state.items.isEmpty(), onRefresh = { onIntent(ReservationIntent.Load(state.group)) }, modifier = Modifier.weight(1f).fillMaxWidth(), canRefresh = !state.loading) {
                when {
                    state.loading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                    state.error != null && state.items.isEmpty() -> Column(Modifier.fillMaxWidth().padding(top = 48.dp)) {
                        ReservationPanel { Text(if (state.error == ReservationError.TEMPORARY_FAILURE) stringResource(R.string.ui_ne_udalos_zagruzit_zayavki_proverte_podklyuchenie_i_pov) else reservationError(state.error), color = c.text) }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { onIntent(ReservationIntent.Load(state.group)) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_povtorit)) }
                    }
                    state.items.isEmpty() -> Column(Modifier.padding(top = 48.dp)) { ReservationPanel(minHeight = 220) { Text(stringResource(R.string.ui_zayavok_poka_net), color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_zdes_poyavyatsya_dannye_kogda_oni_budut_dostupny), color = c.muted, fontSize = BookioTextSize.bodySmall) } }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.items, key = { it.reservation.id }) { item ->
                            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable { onIntent(ReservationIntent.OpenDetails(item)) }) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(stringResource(R.string.ui_zayavka_ot, item.reservation.createdAt.toString().take(10).toString()), color = c.muted, fontSize = BookioTextSize.helper)
                                        Column(horizontalAlignment = Alignment.End) {
                                            Surface(color = c.primary.copy(alpha = .35f), shape = RoundedCornerShape(6.dp)) {
                                                Text(statusTitle(item.reservation.status), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = c.accent, fontSize = BookioTextSize.helper)
                                            }
                                            if (item.reservation.status == ReservationStatus.COMPLETED) item.reservation.closeReason?.let {
                                                Text(stringResource(closeReasonText(it)), color = c.muted, fontSize = BookioTextSize.helper)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(verticalAlignment = Alignment.Top) {
                                        RemoteCoverImage(item.reservation.book.coverUrl, item.reservation.book.title, Modifier.width(50.dp).height(72.dp).clip(RoundedCornerShape(5.dp)).background(c.primary)) {}
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(item.reservation.book.title, color = c.text, fontWeight = BookioFontWeight.medium, fontSize = BookioTextSize.bodySmall)
                                            Spacer(Modifier.height(4.dp))
                                            Text(item.reservation.book.authors.joinToString(", "), color = c.muted, fontSize = BookioTextSize.helper)
                                            Spacer(Modifier.height(8.dp))
                                            Text(when (item.reservation.status) {
                                                ReservationStatus.PROCESSING -> stringResource(R.string.ui_ozhidayte_podtverzhdeniya)
                                                ReservationStatus.APPROVED -> stringResource(R.string.ui_zayavka_odobrena)
                                                ReservationStatus.ISSUED -> stringResource(R.string.ui_kniga_vydana)
                                                ReservationStatus.OVERDUE -> stringResource(R.string.ui_srok_vozvrata_istyok)
                                                ReservationStatus.REJECTED -> stringResource(R.string.ui_zayavka_otklonena)
                                                ReservationStatus.COMPLETED -> stringResource(R.string.ui_zayavka_zavershena)
                                            }, color = c.accent, fontSize = BookioTextSize.helper)
                                        }
                                    }
                                    if (item.reservation.book.archived && item.hasMyReview && onDeleteArchivedReview != null) {
                                        TextButton(onClick = { onDeleteArchivedReview(item.reservation.bookId) }) { Text(stringResource(R.string.ui_udalit_moyu_retsenziyu), color = c.accent) }
                                    }
                                }
                            }
                        }
                        if (state.hasMore) item { TextButton(onClick = { onIntent(ReservationIntent.LoadMore) }, enabled = !state.loading) { Text(if (state.loading) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_ne_udalos_zagruzit_eschyo_povtorit) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) } }
                    }
                }
                }
            }
        }
        BookioNavigationBar(c,
            onCatalog = { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); onCatalog() },
            onProfile = { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); onProfile() },
            librarian = false, profileSelected = false,
            onReservations = {
                if (state.book != null) onIntent(ReservationIntent.CloseCreate)
                if (state.selected != null) onIntent(ReservationIntent.CloseDetails)
                onIntent(ReservationIntent.Load(ReservationGroup.ACTIVE))
            }, reservationsSelected = true, enabled = !state.submitting && !state.actionBusy, onFavorites = onFavorites?.let { navigate -> { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); navigate() } })
    }
}

internal fun closeReasonText(reason: CloseReason): Int = when (reason) {
    CloseReason.RETURNED -> R.string.reservation_close_returned
    CloseReason.CANCELLED_BY_STUDENT -> R.string.reservation_close_by_student
    CloseReason.CANCELLED_BY_LIBRARIAN -> R.string.reservation_close_by_librarian
    CloseReason.PICKUP_EXPIRED -> R.string.reservation_close_pickup_expired
}

@Composable private fun ReservationPanel(minHeight: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    val c = bookioCatalogColors()
    Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.heightIn(min = minHeight.dp).padding(16.dp), content = content) }
}

@Composable
private fun statusTitle(status: ReservationStatus): String = when (status) {
    ReservationStatus.PROCESSING -> stringResource(R.string.ui_v_obrabotke)
    ReservationStatus.APPROVED -> stringResource(R.string.ui_odobreno)
    ReservationStatus.ISSUED -> stringResource(R.string.ui_vydano)
    ReservationStatus.OVERDUE -> stringResource(R.string.ui_prosrocheno)
    ReservationStatus.REJECTED -> stringResource(R.string.ui_otkloneno)
    ReservationStatus.COMPLETED -> stringResource(R.string.ui_zaversheno)
}
@Composable
private fun reservationError(error: ReservationError): String = when (error) {
    ReservationError.TEMPORARY_FAILURE -> stringResource(R.string.ui_sostoyanie_zayavki_neizvestno_proverte_svoi_bronirovani)
    ReservationError.ACTIVE_RESERVATION_EXISTS -> stringResource(R.string.ui_u_vas_uzhe_est_deystvuyuschaya_zayavka_na_etu_knigu)
    ReservationError.NO_AVAILABLE_COPIES -> stringResource(R.string.ui_svobodnyh_ekzemplyarov_bolshe_net_obnovite_kartochku_kn)
    ReservationError.OVERDUE_BLOCK -> stringResource(R.string.ui_vernite_prosrochennye_knigi_prezhde_chem_sozdavat_novuy)
    ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS -> stringResource(R.string.ui_bronirovanie_etoy_knigi_priostanovleno)
    ReservationError.INVALID_SESSION -> stringResource(R.string.ui_sessiya_zavershena_voydite_snova)
    else -> stringResource(R.string.ui_ne_udalos_vypolnit_deystvie_obnovite_dannye_i_poprobuyt)
}
