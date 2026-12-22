package ru.bookio.bookio.presentation.reviews

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun ReviewsSection(book: BookDetail, state: ReviewsState, onIntent: (ReviewsIntent) -> Unit, student: Boolean) {
    val c = bookioCatalogColors()
    Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.ui_otsenki_i_retsenzii), color = c.text, fontWeight = BookioFontWeight.bold)
            Spacer(Modifier.height(8.dp))
            Text(if (book.summary.averageRating != null) stringResource(R.string.book_reviews_summary, book.summary.averageRating.toString(), book.summary.reviewCount.toString()) else stringResource(R.string.ui_otsenok_poka_net), color = c.muted)
            if (student) {
                val own = book.myReview
                if (own != null) {
                    Spacer(Modifier.height(14.dp)); Text(stringResource(R.string.ui_moya_retsenziya), color = c.text, fontWeight = BookioFontWeight.medium); Spacer(Modifier.height(8.dp))
                    ReviewBody(own)
                    Row {
                        if (book.canReview) TextButton(onClick = { onIntent(ReviewsIntent.Edit(own)) }, enabled = !state.busy) { Text(stringResource(R.string.ui_izmenit), color = c.accent) }
                        TextButton(onClick = { onIntent(ReviewsIntent.AskDelete) }, enabled = !state.busy) { Text(stringResource(R.string.ui_udalit), color = BookioColors.error) }
                    }
                } else if (book.canReview) {
                    Spacer(Modifier.height(8.dp)); TextButton(onClick = { onIntent(ReviewsIntent.Edit(null)) }) { Text(stringResource(R.string.ui_napisat_retsenziyu), color = c.accent) }
                } else {
                    Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_retsenziyu_mozhno_ostavit_posle_polucheniya_knigi_v_bib), color = c.muted, fontSize = BookioTextSize.helper)
                }
            }
            Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_otzyvy_chitateley), color = c.text, fontWeight = BookioFontWeight.medium)
            when {
                state.loading && state.reviews.isEmpty() -> { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(Modifier.size(24.dp), color = c.primary) }
                state.listError != null && state.reviews.isEmpty() -> { Spacer(Modifier.height(8.dp)); Text(reviewError(state.listError), color = c.muted); TextButton(onClick = { onIntent(ReviewsIntent.Reload) }) { Text(stringResource(R.string.ui_povtorit), color = c.accent) } }
                state.reviews.isEmpty() -> { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_retsenziy_poka_net), color = c.muted) }
                else -> {
                    state.reviews.filterNot { it.id == book.myReview?.id }.forEach { review -> Spacer(Modifier.height(12.dp)); ReviewBody(review) }
                    if (state.reviews.all { it.id == book.myReview?.id }) { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_drugih_retsenziy_poka_net), color = c.muted) }
                    if (state.listError != null) Text(reviewError(state.listError), color = BookioColors.error)
                    if (state.hasMore) TextButton(onClick = { onIntent(ReviewsIntent.LoadMore) }, enabled = !state.loadingMore) { Text(if (state.loadingMore) stringResource(R.string.ui_zagruzka) else if (state.listError != null) stringResource(R.string.ui_povtorit) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) }
                    else if (state.listError != null) TextButton(onClick = { onIntent(ReviewsIntent.Reload) }) { Text(stringResource(R.string.ui_povtorit), color = c.accent) }
                }
            }
        }
    }
    if (state.editing) {
        AlertDialog(onDismissRequest = { onIntent(ReviewsIntent.CloseEditor) }, title = { Text(if (book.myReview == null) stringResource(R.string.ui_novaya_retsenziya) else stringResource(R.string.ui_izmenit_retsenziyu)) }, text = {
            Column {
                Text(stringResource(R.string.ui_vasha_otsenka), color = c.text)
                Row { (1..5).forEach { value -> TextButton(onClick = { onIntent(ReviewsIntent.Rating(value)) }, enabled = !state.busy, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(42.dp)) { Text(if (value <= state.rating) "★" else "☆", color = c.accent, fontSize = BookioTextSize.title) } } }
                OutlinedTextField(value = state.text, onValueChange = { onIntent(ReviewsIntent.Text(it)) }, label = { Text(stringResource(R.string.ui_retsenziya)) }, modifier = Modifier.fillMaxWidth(), minLines = 3, enabled = !state.busy, isError = state.text.isNotBlank() && state.text.trim().codePointCount(0, state.text.trim().length) > 1000, supportingText = { Text(stringResource(R.string.ui_ot_1_do_1000_simvolov)) })
                state.actionError?.let { Text(reviewError(it), color = BookioColors.error) }
            }
        }, confirmButton = { TextButton(onClick = { onIntent(ReviewsIntent.Save) }, enabled = state.valid && !state.busy) { Text(if (state.busy) stringResource(R.string.ui_sohranyaem) else stringResource(R.string.ui_sohranit)) } }, dismissButton = { TextButton(onClick = { onIntent(ReviewsIntent.CloseEditor) }, enabled = !state.busy) { Text(stringResource(R.string.ui_otmena)) } })
    }
    if (state.confirmingDelete) {
        AlertDialog(onDismissRequest = { onIntent(ReviewsIntent.CancelDelete) }, title = { Text(stringResource(R.string.ui_udalit_retsenziyu)) }, text = { Column { Text(stringResource(R.string.ui_vasha_otsenka_i_tekst_budut_udaleny)); state.actionError?.let { Text(reviewError(it), color = BookioColors.error) } } }, confirmButton = { TextButton(onClick = { onIntent(ReviewsIntent.Delete) }, enabled = !state.busy) { Text(if (state.busy) stringResource(R.string.ui_udalyaem) else stringResource(R.string.ui_udalit), color = BookioColors.error) } }, dismissButton = { TextButton(onClick = { onIntent(ReviewsIntent.CancelDelete) }, enabled = !state.busy) { Text(stringResource(R.string.ui_otmena)) } })
    }
}
@Composable private fun ReviewBody(review: BookReview) {
    val c = bookioCatalogColors()
    Surface(color = c.reviewSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(review.author, color = c.text, fontWeight = BookioFontWeight.medium, fontSize = BookioTextSize.bodySmall)
            Spacer(Modifier.height(3.dp))
            Text((1..5).joinToString("") { if (it <= review.rating) "★" else "☆" }, color = c.reviewStar, fontSize = BookioTextSize.bodySmall)
            Spacer(Modifier.height(10.dp))
            Text(review.text, color = c.muted, fontSize = BookioTextSize.bodySmall)
        }
    }
}
@Composable
private fun reviewError(error: ReviewError) = when (error) {
    ReviewError.TEMPORARY_FAILURE -> stringResource(R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit)
    ReviewError.REVIEW_NOT_ALLOWED -> stringResource(R.string.ui_ostavit_retsenziyu_mozhno_posle_vydachi_knigi_obnovite)
    ReviewError.INVALID_DATA -> stringResource(R.string.ui_proverte_otsenku_i_tekst_retsenzii)
    ReviewError.BOOK_NOT_FOUND -> stringResource(R.string.ui_kniga_nedostupna_obnovite_kartochku)
    ReviewError.INVALID_SESSION -> stringResource(R.string.ui_sessiya_zavershena_voydite_snova)
    else -> stringResource(R.string.ui_ne_udalos_vypolnit_deystvie_poprobuyte_eschyo_raz)
}
