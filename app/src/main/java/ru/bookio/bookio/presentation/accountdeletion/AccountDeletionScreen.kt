package ru.bookio.bookio.presentation.accountdeletion

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.presentation.ui.theme.*

/** Содержимое экрана подготовлено к подключению операции удаления через domain. */
@Composable
fun AccountDeletionContent(
    password: String,
    onPasswordChange: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    available: Boolean,
    busy: Boolean = false,
    error: String? = null,
    outcomeUnknown: Boolean = false,
    onVerify: () -> Unit = {},
) {
    val c = bookioAuthColors()
    Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text("Удалить аккаунт?", color = c.text, fontWeight = BookioFontWeight.bold)
            Spacer(Modifier.height(16.dp))
            Text("Перед удалением отмените действующие бронирования и верните выданные книги.", color = c.muted)
            Spacer(Modifier.height(12.dp))
            Text("Профиль, сессии, избранное и отзывы будут удалены. В закрытой истории библиотекаря временно останутся записи о бронированиях с техническим идентификатором аккаунта. Срок хранения указан в политике обработки персональных данных. Для подтверждения введите текущий пароль.", color = c.muted)
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("Если удалить аккаунт через приложение не удаётся, напишите на pustobaev.k.a@edu.mirea.ru. Укажите логин и опишите проблему. Пароль по почте не отправляйте.", color = c.muted, fontSize = BookioTextSize.helper)
    Spacer(Modifier.height(20.dp))
    OutlinedTextField(
        value = password, onValueChange = onPasswordChange, label = { Text("Текущий пароль") },
        enabled = available && !busy && !outcomeUnknown, singleLine = true, modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    if (!available) { Spacer(Modifier.height(12.dp)); Text("Удаление аккаунта пока недоступно.", color = c.muted, fontSize = BookioTextSize.helper) }
    error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = BookioColors.error, fontSize = BookioTextSize.helper) }
    Spacer(Modifier.height(24.dp))
    Button(onClick = if (outcomeUnknown) onVerify else onDelete, enabled = available && !busy && (outcomeUnknown || password.isNotEmpty()), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) {
        Text(if (busy) "Подождите…" else if (outcomeUnknown) "Проверить состояние аккаунта" else "Удалить аккаунт")
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton(onClick = onCancel, enabled = !busy) { Text("Отмена", color = c.link) } }
}

@Preview(name = "Удаление аккаунта — светлая", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Удаление аккаунта — тёмная", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun AccountDeletionPreview() {
    Column(Modifier.padding(16.dp)) { AccountDeletionContent("", {}, {}, {}, available = false) }
}
