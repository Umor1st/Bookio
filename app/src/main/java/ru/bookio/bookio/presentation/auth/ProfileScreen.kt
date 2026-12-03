package ru.bookio.bookio.presentation.auth

import android.content.res.Configuration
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.bookio.bookio.R
import ru.bookio.bookio.domain.model.AuthSession
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.AuthColors
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.BookioFontWeight
import ru.bookio.bookio.presentation.ui.theme.bookioAuthColors
import ru.bookio.bookio.presentation.components.BookioFloatingLabel
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors

@Composable
internal fun ProfileScreen(session: AuthSession?, busy: Boolean, onIntent: (AuthIntent) -> Unit, onBack: () -> Unit) {
    val c = bookioAuthColors()
    val user = session?.user ?: return
    val librarian = user.role == UserRole.LIBRARIAN
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("←", Modifier.clickable(onClick = onBack).padding(end = 16.dp), color = c.link, fontSize = BookioTextSize.toolbarTitle)
            Text("Профиль", Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.toolbarTitle, fontWeight = BookioFontWeight.bold)
            TextButton(onClick = { onIntent(AuthIntent.OpenDeleteAccount) }, enabled = !busy) { Text("Удалить", color = BookioColors.error) }
        }
        if (librarian) {
            Spacer(Modifier.height(34.dp)); Text("Библиотекарь", color = c.text, fontWeight = BookioFontWeight.bold)
            Spacer(Modifier.height(16.dp))
            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(listOfNotNull(user.firstName, user.middleName).joinToString(" "), color = c.text, fontWeight = BookioFontWeight.medium)
                    Spacer(Modifier.height(12.dp)); Text("Логин: ${user.login}\nРоль: библиотекарь", color = c.muted)
                }
            }
        } else {
            Spacer(Modifier.height(40.dp))
            val initials = listOf(user.firstName, user.lastName).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
            Box(Modifier.align(Alignment.CenterHorizontally).size(96.dp).background(c.primary, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Text(initials, color = BookioColors.onArtwork, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.title) }
            Spacer(Modifier.height(24.dp))
            Text(listOfNotNull(user.lastName, user.firstName, user.middleName).joinToString(" "), Modifier.align(Alignment.CenterHorizontally), color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.profileName)
            Spacer(Modifier.height(8.dp)); Text("${user.grade ?: ""}${user.classLetter.orEmpty()} класс · Ученик", Modifier.align(Alignment.CenterHorizontally), color = c.muted)
            Spacer(Modifier.height(40.dp))
            Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp)) { Text("Логин", color = c.muted, modifier = Modifier.weight(1f)); Text(user.login, color = c.text, modifier = Modifier.weight(2f)) } }
        }
        Spacer(Modifier.height(18.dp))
        Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) { onIntent(AuthIntent.OpenLegal) }) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text("Правовая информация", color = c.text); Text("›", color = c.link) }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { onIntent(AuthIntent.Logout) }, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Выйти из аккаунта", color = BookioColors.error) }
        Spacer(Modifier.height(12.dp))
        BookioNavigationBar(bookioCatalogColors(), onCatalog = onBack, onProfile = {}, librarian = librarian, profileSelected = true)
    }
}

private class ProfilePreviewProvider : PreviewParameterProvider<AuthSession> {
    override val values = sequenceOf(UserRole.STUDENT, UserRole.LIBRARIAN).map { role ->
        AuthSession("preview", kotlin.time.Instant.parse("2030-01-01T00:00:00Z"), ru.bookio.bookio.domain.model.User(
            "preview", "ivanov.a", "Иванов", "Александр", "Сергеевич", if (role == UserRole.STUDENT) 9 else null,
            if (role == UserRole.STUDENT) "А" else null, role, ru.bookio.bookio.domain.model.AccountStatus.ACTIVE))
    }
}

@Preview(name = "Профили — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Профили — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun ProfilesPreview(@PreviewParameter(ProfilePreviewProvider::class) session: AuthSession) { ProfileScreen(session, false, {}, {}) }

