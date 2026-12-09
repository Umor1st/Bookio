package ru.bookio.bookio.presentation.studentapproval

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.UUID
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.Student
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun StudentApprovalRoute(viewModel: StudentApprovalViewModel, onBack: () -> Unit, onSignInRequired: () -> Unit, onProfile: () -> Unit = {}, onRequests: (() -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val state by viewModel.state.collectAsState()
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
            TextButton(onClick = { onIntent(StudentApprovalIntent.CancelReject) }, enabled = !state.busy) { Text("‹   Регистрация ученика", color = c.text) }
            Spacer(Modifier.height(32.dp))
            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(state.confirmation.fullName(), color = c.text, fontWeight = BookioFontWeight.bold)
                    Text("${state.confirmation.grade}${state.confirmation.classLetter} класс · ${state.confirmation.login}", color = c.muted)
                    Spacer(Modifier.height(24.dp))
                    Text("Отклонить регистрацию?", color = c.text, fontWeight = BookioFontWeight.bold)
                    Text("Ученик увидит статус после входа.", color = c.muted)
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = { onIntent(StudentApprovalIntent.Reject) }, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error), modifier = Modifier.fillMaxWidth()) { Text(if (state.busy) "Выполняется…" else "Отклонить") }
            TextButton(onClick = { onIntent(StudentApprovalIntent.CancelReject) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text("Назад", color = c.accent) }
        } else {
            Text("Ученики", color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
            TextButton(onClick = onBack) { Text("‹  К списку учеников", color = c.accent) }
            Spacer(Modifier.height(16.dp))
            Text("Заявки на регистрацию", color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.sectionTitle)
            Text("Ожидают подтверждения · ${state.total}", color = c.muted, fontSize = BookioTextSize.helper)
            Spacer(Modifier.height(16.dp))
            when {
                state.loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                state.error != null && state.students.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(state.error, color = c.text)
                    Button(onClick = { onIntent(StudentApprovalIntent.Retry) }) { Text("Повторить") }
                }
                state.students.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("Новых заявок пока нет", color = c.text, fontWeight = BookioFontWeight.bold)
                    Text("Заявки появятся здесь после регистрации", color = c.muted, fontSize = BookioTextSize.helper)
                }
                else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.students, key = { it.id }) { student ->
                        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(44.dp).background(c.background, CircleShape), contentAlignment = Alignment.Center) { Text(student.firstName.take(1), color = c.accent) }
                                    Spacer(Modifier.width(12.dp))
                                    Column { Text(student.fullName(), color = c.text, fontWeight = BookioFontWeight.bold); Text("${student.grade}${student.classLetter} класс", color = c.muted) }
                                }
                                Spacer(Modifier.height(12.dp))
                                Text("Логин: ${student.login}", color = c.muted)
                                Text("Ожидает одобрения", color = c.muted, fontSize = BookioTextSize.helper)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onIntent(StudentApprovalIntent.Approve(student)) }, enabled = !state.busy, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Одобрить") }
                                    TextButton(onClick = { onIntent(StudentApprovalIntent.AskReject(student)) }, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text("Отклонить", color = BookioColors.error) }
                                }
                            }
                        }
                    }
                    if (state.students.size < state.total || state.error != null) item {
                        TextButton(onClick = { onIntent(StudentApprovalIntent.LoadMore) }, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) { Text(if (state.loadingMore) "Загрузка…" else if (state.error != null) "Повторить загрузку" else "Показать ещё", color = c.accent) }
                    }
                }
            }
        }
      }
        if (state.confirmation == null) {
            BookioNavigationBar(c, onCatalog = onCatalog, onProfile = onProfile, librarian = true, profileSelected = false, onStudents = onBack, studentsSelected = true, onRequests = onRequests)
        }
        state.message?.let { message ->
            AlertDialog(onDismissRequest = { onIntent(StudentApprovalIntent.DismissMessage) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { onIntent(StudentApprovalIntent.DismissMessage) }) { Text("Понятно") } })
        }
    }
}

private fun Student.fullName() = listOfNotNull(lastName, firstName, middleName).joinToString(" ")

@Preview(name = "Регистрации — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Регистрации — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun StudentApprovalPreview() {
    val student = Student(UUID(0, 1), "ivanov.a", "Иванов", "Александр", "Сергеевич", 9, "А", AccountStatus.PENDING, false)
    StudentApprovalScreen(StudentApprovalState(students = listOf(student), total = 1), {}, {})
}

@Preview(name = "Нет заявок", showBackground = true, widthDp = 390, heightDp = 844)
@Composable private fun StudentApprovalEmptyPreview() { StudentApprovalScreen(StudentApprovalState(), {}, {}) }
