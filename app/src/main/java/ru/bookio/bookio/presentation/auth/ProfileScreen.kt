package ru.bookio.bookio.presentation.auth

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.BookioFontWeight
import ru.bookio.bookio.presentation.ui.theme.bookioAuthColors
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors

@Composable
internal fun ProfileScreen(session: AuthSession?, busy: Boolean, onIntent: (AuthIntent) -> Unit, onBack: () -> Unit, onStudents: (() -> Unit)? = null, onReservations: (() -> Unit)? = null, onRequests: (() -> Unit)? = null, onFavorites: (() -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val c = bookioAuthColors()
    val user = session?.user ?: return
    val librarian = user.role == UserRole.LIBRARIAN
    val deleteAccountDescription = stringResource(R.string.ui_udalit_akkaunt_2)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (librarian) Text("‹", Modifier.clickable(onClick = onBack).padding(end = 16.dp), color = c.link, fontSize = BookioTextSize.toolbarTitle)
                Text(stringResource(R.string.nav_profile), Modifier.weight(1f), color = c.text, fontSize = if (librarian) BookioTextSize.sectionTitle else BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                if (!librarian) IconButton(onClick = { onIntent(AuthIntent.OpenDeleteAccount) }, enabled = !busy, modifier = Modifier.semantics { contentDescription = deleteAccountDescription }) {
                    Canvas(Modifier.size(20.dp)) {
                        val stroke = 1.7.dp.toPx()
                        drawRect(BookioColors.error, Offset(size.width * .28f, size.height * .28f), Size(size.width * .44f, size.height * .55f), style = Stroke(stroke))
                        drawLine(BookioColors.error, Offset(size.width * .2f, size.height * .24f), Offset(size.width * .8f, size.height * .24f), stroke)
                        drawLine(BookioColors.error, Offset(size.width * .4f, size.height * .13f), Offset(size.width * .6f, size.height * .13f), stroke)
                    }
                }
            }
            Text(stringResource(R.string.auth_demo), color = c.link, fontSize = BookioTextSize.helper)
            if (librarian) {
                Spacer(Modifier.height(34.dp)); Text(stringResource(R.string.ui_bibliotekar), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(16.dp))
                Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(listOfNotNull(user.firstName, user.middleName).joinToString(" "), color = c.text, fontWeight = BookioFontWeight.medium)
                        Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.profile_librarian_login, user.login), color = c.muted)
                    }
                }
            } else {
                Spacer(Modifier.height(40.dp))
                val initials = listOf(user.firstName, user.lastName).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
                Box(Modifier.align(Alignment.CenterHorizontally).size(96.dp).background(c.primary, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Text(initials, color = BookioColors.onArtwork, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.title) }
                Spacer(Modifier.height(24.dp))
                Text(listOfNotNull(user.lastName, user.firstName, user.middleName).joinToString(" "), Modifier.align(Alignment.CenterHorizontally), color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.profileName, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.profile_student_class, user.grade?.toString().orEmpty(), user.classLetter.orEmpty()), Modifier.align(Alignment.CenterHorizontally), color = c.muted)
                Spacer(Modifier.height(40.dp))
                Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp)) { Text(stringResource(R.string.ui_login), color = c.muted, modifier = Modifier.weight(1f)); Text(user.login, color = c.text, modifier = Modifier.weight(2f)) } }
            }
            if (librarian) { Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_dlya_udaleniya_akkaunta_obratites_pustobaev_k_a_edu_mir), color = c.muted, fontSize = BookioTextSize.helper) }
            Spacer(Modifier.height(18.dp))
            Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) { onIntent(AuthIntent.OpenLegal) }) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(stringResource(R.string.ui_pravovaya_informatsiya), color = c.text); Text("›", color = c.link) }
            }
            Spacer(Modifier.weight(1f))
            if (librarian) Button(onClick = { onIntent(AuthIntent.Logout) }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = BookioColors.onArtwork)) { Text(stringResource(R.string.ui_vyyti_iz_akkaunta)) }
            else TextButton(onClick = { onIntent(AuthIntent.Logout) }, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.ui_vyyti_iz_akkaunta), color = BookioColors.error) }
            Spacer(Modifier.height(12.dp))
        }
        BookioNavigationBar(bookioCatalogColors(), onCatalog = onCatalog, onProfile = {}, librarian = librarian, profileSelected = true, onStudents = onStudents, onReservations = onReservations, onRequests = onRequests, onFavorites = onFavorites)
    }
}
