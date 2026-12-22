package ru.bookio.bookio.presentation.studentdirectory

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.components.RefreshableList
import ru.bookio.bookio.presentation.ui.theme.*

@Composable fun StudentDirectoryRoute(viewModel: StudentDirectoryViewModel, onCatalog: () -> Unit, onRequests: () -> Unit, onProfile: () -> Unit, onApprovals: () -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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
                        Text(stringResource(R.string.nav_students), Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                        TextButton(onClick = onApprovals, enabled = !state.busy) { Text(state.pendingCount?.let { stringResource(R.string.student_requests_count, it.toString()) } ?: stringResource(R.string.nav_requests), color = c.accent) }
                    }
                    Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.ui_tolko_prosrochennye), Modifier.weight(1f), color = c.text)
                            Switch(checked = state.overdueOnly, onCheckedChange = { onIntent(StudentDirectoryIntent.SetOverdue(it)) }, enabled = !state.busy)
                            Spacer(Modifier.width(12.dp))
                        }
                    }
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.OpenFilters) }) { Text(stringResource(R.string.ui_filtry_uchenikov), color = c.accent) }
                    RefreshableList(refreshing = state.loading, empty = state.students.isEmpty(), onRefresh = { onIntent(StudentDirectoryIntent.Reload) }, modifier = Modifier.weight(1f).fillMaxWidth(), canRefresh = !state.loadingMore && !state.busy) {
                    when {
                        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                        state.error != null && state.students.isEmpty() -> Column(Modifier.padding(top = 40.dp)) { DirectoryPanel { Text(stringResource(R.string.ui_ne_udalos_zagruzit_dannye), color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text(studentError(state.error), color = c.muted) }; Spacer(Modifier.height(16.dp)); Button(onClick = { onIntent(StudentDirectoryIntent.Reload) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_povtorit)) } }
                        state.students.isEmpty() -> Column(Modifier.padding(top = 40.dp)) { DirectoryPanel { Text(stringResource(R.string.ui_ucheniki_ne_naydeny), color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_poprobuyte_izmenit_filtry), color = c.muted) } }
                        else -> {
                            val groups = state.students.groupBy { it.grade to it.classLetter }.toSortedMap(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second })
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                                groups.forEach { (key, students) -> item(key = "${key.first}-${key.second}") {
                                    DirectoryPanel {
                                        Row(Modifier.fillMaxWidth().clickable { expanded = if (key in expanded) expanded - key else expanded + key }, verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) { Text(stringResource(R.string.ui_klass_3, key.first.toString(), key.second.toString()), color = c.text, fontWeight = BookioFontWeight.bold); Text(stringResource(R.string.ui_ucheniki_klassa), color = c.muted, fontSize = BookioTextSize.helper) }
                                            Text(if (key in expanded) "⌃" else "⌄", color = c.text)
                                        }
                                        if (key in expanded) students.forEach { student ->
                                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                            Row(Modifier.fillMaxWidth().clickable(enabled = !state.busy) { onIntent(StudentDirectoryIntent.OpenStudent(student.id)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) { Text(student.fullName(), color = c.text); if (student.hasOverdue) Text(stringResource(R.string.ui_est_prosrochennaya_kniga), color = BookioColors.error, fontSize = BookioTextSize.helper) }
                                                Text("›", color = c.accent)
                                            }
                                        }
                                    }
                                } }
                                if (state.hasMore) item { TextButton(onClick = { onIntent(StudentDirectoryIntent.LoadMore) }, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) { Text(if (state.loadingMore) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_povtorit_zagruzku) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) } }
                            }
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
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }) { Text(stringResource(R.string.ui_ucheniki_2), color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_filtry_uchenikov), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = grade, onValueChange = { grade = it.filter(Char::isDigit).take(2) }, modifier = Modifier.weight(1f), label = { Text(stringResource(R.string.ui_klass)) }, singleLine = true)
                        OutlinedTextField(value = letter, onValueChange = { letter = it.filterNot(Char::isWhitespace).take(5) }, modifier = Modifier.weight(1f), label = { Text(stringResource(R.string.ui_bukva)) }, singleLine = true)
                    }
                    Spacer(Modifier.height(16.dp)); Text(stringResource(R.string.ui_status_akkaunta), color = c.text)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(null to stringResource(R.string.ui_vse), AccountStatus.ACTIVE to stringResource(R.string.ui_aktivnye), AccountStatus.PENDING to stringResource(R.string.ui_ozhidayut), AccountStatus.REJECTED to stringResource(R.string.ui_otkloneny)).forEach { (value, label) -> TextButton(onClick = { status = value }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text(label, color = if (status == value) c.accent else c.muted, fontSize = BookioTextSize.helper) } }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.ui_tolko_prosrochennye), Modifier.weight(1f), color = c.text); Switch(overdue, onCheckedChange = { overdue = it }) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onIntent(StudentDirectoryIntent.SetFilters(grade.toIntOrNull(), letter.trim().ifEmpty { null }, status, overdue)) }, enabled = (grade.isBlank() || grade.toIntOrNull() in 1..11) && (letter.isBlank() || grade.isNotBlank()), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_primenit)) }
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.SetFilters(null, null, AccountStatus.ACTIVE, false)) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_sbrosit), color = c.accent) }
                    Spacer(Modifier.height(24.dp))
                }
                DirectoryPage.DETAIL -> {
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }, enabled = !state.busy) { Text(stringResource(R.string.ui_kartochka_uchenika), color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(24.dp))
                    state.selected?.let { student -> DirectoryPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).background(c.background, CircleShape), contentAlignment = Alignment.Center) { Text(student.firstName.take(1), color = c.accent) }
                            Spacer(Modifier.width(12.dp)); Column { Text(student.fullName(), color = c.text, fontWeight = BookioFontWeight.bold); Text(stringResource(R.string.ui_klass_3, student.grade.toString(), student.classLetter.toString()), color = c.muted) }
                        }
                        Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_login_2, student.login.toString()), color = c.muted)
                        if (student.hasOverdue) { Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_est_prosrochennaya_kniga), color = BookioColors.error) }
                    } }
                    state.error?.let { Spacer(Modifier.height(12.dp)); Text(studentError(it), color = BookioColors.error) }
                    Spacer(Modifier.height(24.dp)); Button(onClick = { onIntent(StudentDirectoryIntent.Edit) }, enabled = !state.busy && state.selected != null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_izmenit_fio_i_klass)) }
                }
                DirectoryPage.EDIT -> {
                    TextButton(onClick = { onIntent(StudentDirectoryIntent.Back) }, enabled = !state.busy) { Text(stringResource(R.string.ui_redaktirovanie_uchenika), color = c.text, fontSize = BookioTextSize.sectionTitle) }
                    Spacer(Modifier.height(20.dp))
                    val f = state.form
                    @Composable fun Field(value: String, label: String, change: (String) -> StudentEditForm) { OutlinedTextField(value = value, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(change(it))) }, label = { Text(label) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = !state.busy, singleLine = true) }
                    Field(f.lastName, stringResource(R.string.ui_familiya)) { f.copy(lastName = it) }; Field(f.firstName, stringResource(R.string.ui_imya)) { f.copy(firstName = it) }; Field(f.middleName, stringResource(R.string.ui_otchestvo_neobyazatelno)) { f.copy(middleName = it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = f.grade, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(f.copy(grade = it.filter(Char::isDigit).take(2)))) }, label = { Text(stringResource(R.string.ui_klass)) }, modifier = Modifier.weight(1f), enabled = !state.busy, singleLine = true)
                        OutlinedTextField(value = f.classLetter, onValueChange = { onIntent(StudentDirectoryIntent.ChangeForm(f.copy(classLetter = it.filterNot(Char::isWhitespace).take(5)))) }, label = { Text(stringResource(R.string.ui_bukva)) }, modifier = Modifier.weight(1f), enabled = !state.busy, singleLine = true)
                    }
                    Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_login_i_rol_izmenit_nelzya), color = c.muted, fontSize = BookioTextSize.helper)
                    state.error?.let { Spacer(Modifier.height(12.dp)); Text(studentError(it), color = BookioColors.error) }
                    Spacer(Modifier.weight(1f)); Button(onClick = { onIntent(StudentDirectoryIntent.Save) }, enabled = f.valid() && !state.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.busy) stringResource(R.string.ui_sohranyaem) else stringResource(R.string.ui_sohranit_izmeneniya)) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = true, profileSelected = false, onStudents = {}, studentsSelected = true, onRequests = onRequests, enabled = !state.busy)
    }
}

@Composable private fun DirectoryPanel(content: @Composable ColumnScope.() -> Unit) { val c = bookioCatalogColors(); Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), content = content) } }
private fun Student.fullName() = listOfNotNull(lastName, firstName, middleName).joinToString(" ")
@Composable
private fun studentError(error: StudentError) = when (error) { StudentError.TEMPORARY_FAILURE -> stringResource(R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit); StudentError.INVALID_SESSION -> stringResource(R.string.ui_sessiya_zavershena_voydite_snova); StudentError.STUDENT_NOT_FOUND -> stringResource(R.string.ui_uchenik_ne_nayden); StudentError.INVALID_DATA -> stringResource(R.string.ui_proverte_zapolnenie_dannyh); else -> stringResource(R.string.ui_ne_udalos_vypolnit_deystvie_poprobuyte_eschyo_raz) }
