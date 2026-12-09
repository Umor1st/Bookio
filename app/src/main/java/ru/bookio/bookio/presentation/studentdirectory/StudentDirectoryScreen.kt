package ru.bookio.bookio.presentation.studentdirectory

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*

@Composable fun StudentDirectoryRoute(viewModel: StudentDirectoryViewModel, onCatalog: () -> Unit, onRequests: () -> Unit, onProfile: () -> Unit, onApprovals: () -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.accept(StudentDirectoryIntent.OpenList); viewModel.effects.collect { if (it is StudentDirectoryEffect.SignInRequired) onSignInRequired() } }
    StudentDirectoryScreen(state, viewModel::accept, onCatalog, onRequests, onProfile, onApprovals)
}

@Composable fun StudentDirectoryScreen(state: StudentDirectoryState, onIntent: (StudentDirectoryIntent) -> Unit, onCatalog: () -> Unit, onRequests: () -> Unit, onProfile: () -> Unit, onApprovals: () -> Unit) {
    val c = bookioCatalogColors()
    var expanded by remember { mutableStateOf(setOf<Pair<Int, String>>()) }
    BackHandler(enabled = state.page != DirectoryPage.LIST) { onIntent(StudentDirectoryIntent.Back) }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            when (state.page) {
                DirectoryPage.LIST -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Ученики", Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                        TextButton(onClick = onApprovals, enabled = !state.busy) { Text("Заявки${state.pendingCount?.let { " · $it" }.orEmpty()}", color = c.accent) }
                    }
                    Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Только просроченные", Modifier.weight(1f), color = c.text)
                            Switch(checked = state.overdueOnly, onCheckedChange = { onIntent(StudentDirectoryIntent.SetOverdue(it)) }, enabled = !state.busy)
                            Spacer(Modifier.width(12.dp))
                        }
                    }
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.OpenFilters) }) { Text("Фильтры учеников", color = c.accent) }
                    when {
                        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                        state.error != null && state.students.isEmpty() -> Column(Modifier.padding(top = 40.dp)) { DirectoryPanel { Text("Не удалось загрузить данные", color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text(studentError(state.error), color = c.muted) }; Spacer(Modifier.height(16.dp)); Button(onClick = { onIntent(StudentDirectoryIntent.Reload) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Повторить") } }
                        state.students.isEmpty() -> Column(Modifier.padding(top = 40.dp)) { DirectoryPanel { Text("Ученики не найдены", color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text("Попробуйте изменить фильтры.", color = c.muted) } }
                        else -> {
                            val groups = state.students.groupBy { it.grade to it.classLetter }.toSortedMap(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second })
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                                groups.forEach { (key, students) -> item(key = "${key.first}-${key.second}") {
                                    DirectoryPanel {
                                        Row(Modifier.fillMaxWidth().clickable { expanded = if (key in expanded) expanded - key else expanded + key }, verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) { Text("${key.first}${key.second} класс", color = c.text, fontWeight = BookioFontWeight.bold); Text("Ученики класса", color = c.muted, fontSize = BookioTextSize.helper) }
                                            Text(if (key in expanded) "⌃" else "⌄", color = c.text)
                                        }
                                        if (key in expanded) students.forEach { student ->
                                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                            Row(Modifier.fillMaxWidth().clickable(enabled = !state.busy) { onIntent(StudentDirectoryIntent.OpenStudent(student.id)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) { Text(student.fullName(), color = c.text); if (student.hasOverdue) Text("Есть просроченная книга", color = BookioColors.error, fontSize = BookioTextSize.helper) }
                                                Text("›", color = c.accent)
                                            }
                                        }
                                    }
                                } }
                                if (state.hasMore) item { TextButton(onClick = { onIntent(StudentDirectoryIntent.LoadMore) }, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) { Text(if (state.loadingMore) "Загрузка…" else if (state.error != null) "Повторить загрузку" else "Показать ещё", color = c.accent) } }
                            }
                        }
                    }
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.primary)
                    if (state.error != null && state.students.isNotEmpty()) Text(studentError(state.error), color = BookioColors.error)
                }
                DirectoryPage.FILTERS -> {
                    var grade by remember { mutableStateOf(state.grade?.toString().orEmpty()) }
                    var letter by remember { mutableStateOf(state.classLetter.orEmpty()) }
                    var status by remember { mutableStateOf(state.status) }
                    var overdue by remember { mutableStateOf(state.overdueOnly) }
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }) { Text("‹   Ученики", color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(20.dp)); Text("Фильтры учеников", color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = grade, onValueChange = { grade = it.filter(Char::isDigit).take(2) }, modifier = Modifier.weight(1f), label = { Text("Класс") }, singleLine = true)
                        OutlinedTextField(value = letter, onValueChange = { letter = it.filterNot(Char::isWhitespace).take(5) }, modifier = Modifier.weight(1f), label = { Text("Буква") }, singleLine = true)
                    }
                    Spacer(Modifier.height(16.dp)); Text("Статус аккаунта", color = c.text)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(null to "Все", AccountStatus.ACTIVE to "Активные", AccountStatus.PENDING to "Ожидают", AccountStatus.REJECTED to "Отклонены").forEach { (value, label) -> TextButton(onClick = { status = value }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text(label, color = if (status == value) c.accent else c.muted, fontSize = BookioTextSize.helper) } }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Только просроченные", Modifier.weight(1f), color = c.text); Switch(overdue, onCheckedChange = { overdue = it }) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onIntent(StudentDirectoryIntent.SetFilters(grade.toIntOrNull(), letter.trim().ifEmpty { null }, status, overdue)) }, enabled = (grade.isBlank() || grade.toIntOrNull() in 1..11) && (letter.isBlank() || grade.isNotBlank()), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Применить") }
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.SetFilters(null, null, AccountStatus.ACTIVE, false)) }, modifier = Modifier.fillMaxWidth()) { Text("Сбросить", color = c.accent) }
                    Spacer(Modifier.height(24.dp))
                }
                DirectoryPage.DETAIL -> {
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }, enabled = !state.busy) { Text("‹   Карточка ученика", color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(24.dp))
                    state.selected?.let { student -> DirectoryPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).background(c.background, CircleShape), contentAlignment = Alignment.Center) { Text(student.firstName.take(1), color = c.accent) }
                            Spacer(Modifier.width(12.dp)); Column { Text(student.fullName(), color = c.text, fontWeight = BookioFontWeight.bold); Text("${student.grade}${student.classLetter} класс", color = c.muted) }
                        }
                        Spacer(Modifier.height(20.dp)); Text("Логин: ${student.login}", color = c.muted)
                        if (student.hasOverdue) { Spacer(Modifier.height(12.dp)); Text("Есть просроченная книга", color = BookioColors.error) }
                    } }
                    state.error?.let { Spacer(Modifier.height(12.dp)); Text(studentError(it), color = BookioColors.error) }
                    Spacer(Modifier.height(24.dp)); Button(onClick = { onIntent(StudentDirectoryIntent.Edit) }, enabled = !state.busy && state.selected != null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Изменить ФИО и класс") }
                }
                DirectoryPage.EDIT -> {
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }, enabled = !state.busy) { Text("‹   Редактирование ученика", color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(20.dp))
                    val f = state.form
                    @Composable fun Field(value: String, label: String, change: (String) -> StudentEditForm) { OutlinedTextField(value = value, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(change(it))) }, label = { Text(label) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = !state.busy, singleLine = true) }
                    Field(f.lastName, "Фамилия") { f.copy(lastName = it) }; Field(f.firstName, "Имя") { f.copy(firstName = it) }; Field(f.middleName, "Отчество (необязательно)") { f.copy(middleName = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = f.grade, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(f.copy(grade = it.filter(Char::isDigit).take(2)))) }, label = { Text("Класс") }, modifier = Modifier.weight(1f), enabled = !state.busy, singleLine = true)
                        OutlinedTextField(value = f.classLetter, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(f.copy(classLetter = it.filterNot(Char::isWhitespace).take(5)))) }, label = { Text("Буква") }, modifier = Modifier.weight(1f), enabled = !state.busy, singleLine = true)
                    }
                    Spacer(Modifier.height(12.dp)); Text("Логин и роль изменить нельзя.", color = c.muted, fontSize = BookioTextSize.helper)
                    state.error?.let { Spacer(Modifier.height(12.dp)); Text(studentError(it), color = BookioColors.error) }
                    Spacer(Modifier.weight(1f)); Button(onClick = { onIntent(StudentDirectoryIntent.Save) }, enabled = f.valid() && !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) "Сохраняем…" else "Сохранить изменения") }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = true, profileSelected = false, onStudents = {}, studentsSelected = true, onRequests = onRequests, enabled = !state.busy)
    }
}

@Composable private fun DirectoryPanel(content: @Composable ColumnScope.() -> Unit) { val c = bookioCatalogColors(); Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), content = content) } }
private fun Student.fullName() = listOfNotNull(lastName, firstName, middleName).joinToString(" ")
private fun studentError(error: StudentError) = when (error) { StudentError.TEMPORARY_FAILURE -> "Нет связи с сервером. Проверьте подключение и повторите."; StudentError.INVALID_SESSION -> "Сессия завершена. Войдите снова."; StudentError.STUDENT_NOT_FOUND -> "Ученик не найден."; StudentError.INVALID_DATA -> "Проверьте заполнение данных."; else -> "Не удалось выполнить действие. Попробуйте ещё раз." }

@Preview(name = "Ученики — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Ученики — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun DirectoryPreview() {
    val student = Student(java.util.UUID(0, 1), "ivanov.a", "Иванов", "Александр", "Сергеевич", 9, "А", AccountStatus.ACTIVE, true)
    StudentDirectoryScreen(StudentDirectoryState(students = listOf(student), pendingCount = 2), {}, {}, {}, {}, {})
}
