package ru.bookio.bookio.presentation.accountdeletion

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.presentation.ui.theme.*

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
            Text(stringResource(R.string.ui_udalit_akkaunt), color = c.text, fontWeight = BookioFontWeight.bold)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.ui_pered_udaleniem_otmenite_deystvuyuschie_bronirovaniya_i), color = c.muted)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.ui_profil_sessii_izbrannoe_i_otzyvy_budut_udaleny_v_zakryt), color = c.muted)
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.ui_esli_udalit_akkaunt_cherez_prilozhenie_ne_udayotsya_nap), color = c.muted, fontSize = BookioTextSize.helper)
    Spacer(Modifier.height(20.dp))
    OutlinedTextField(
        value = password, onValueChange = onPasswordChange, label = { Text(stringResource(R.string.ui_tekuschiy_parol)) },
        enabled = available && !busy && !outcomeUnknown, singleLine = true, modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    if (!available) { Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_udalenie_akkaunta_poka_nedostupno), color = c.muted, fontSize = BookioTextSize.helper) }
    error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = BookioColors.error, fontSize = BookioTextSize.helper) }
    Spacer(Modifier.height(24.dp))
    Button(onClick = if (outcomeUnknown) onVerify else onDelete, enabled = available && !busy && (outcomeUnknown || password.isNotEmpty()), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) {
        Text(if (busy) stringResource(R.string.ui_podozhdite) else if (outcomeUnknown) stringResource(R.string.ui_proverit_sostoyanie_akkaunta) else stringResource(R.string.ui_udalit_akkaunt_2))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton(onClick = onCancel, enabled = !busy) { Text(stringResource(R.string.ui_otmena), color = c.link) } }
}
