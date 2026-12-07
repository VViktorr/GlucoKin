package tk.glucodata.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.util.GlucoseFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlucoseUnitConverterButton(modifier: Modifier = Modifier, onManageTiles: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier.fillMaxWidth()) {
        Text(stringResource(R.string.glucose_converter_button))
    }
    if (!open) return

    var input by rememberSaveable { mutableStateOf("") }
    var inputIsMmol by rememberSaveable { mutableStateOf(false) }
    val value = input.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
    val converted = value?.let {
        if (inputIsMmol) GlucoseFormatter.mmolToMg(it) else GlucoseFormatter.mgToMmol(it)
    }?.takeIf { it.isFinite() }?.let { GlucoseFormatter.format(it, !inputIsMmol) }.orEmpty()
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.glucose_converter_title), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = if (inputIsMmol) converted else input,
                    onValueChange = {
                        input = it
                        inputIsMmol = false
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("mg/dL") },
                    keyboardOptions = decimal,
                    singleLine = true
                )
                OutlinedTextField(
                    value = if (inputIsMmol) input else converted,
                    onValueChange = {
                        input = it
                        inputIsMmol = true
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("mmol/L") },
                    keyboardOptions = decimal,
                    singleLine = true
                )
            }
            TextButton(onClick = {
                open = false
                onManageTiles()
            }) {
                Text(stringResource(R.string.stats_pinned_pick_title))
            }
        }
    }
}
