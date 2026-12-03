package tk.glucodata.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.util.Calendar
import tk.glucodata.R
import tk.glucodata.bluediag

@Composable
internal fun Libre2WearDialog(
    originalStartMs: Long,
    confirmedStartMs: Long,
    onStartChanged: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.libre2_confirmed_start)) },
        text = {
            Column {
                if (confirmedStartMs > 0L) Text(bluediag.datestr(confirmedStartMs))
                Text(stringResource(R.string.libre2_wear_scan_hint))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val date = Calendar.getInstance()
                val startMs = confirmedStartMs.takeIf { it > 0L } ?: originalStartMs
                if (startMs > 0L) date.timeInMillis = startMs
                DatePickerDialog(context, { _, year, month, day ->
                    val initialHour = date.get(Calendar.HOUR_OF_DAY)
                    val initialMinute = date.get(Calendar.MINUTE)
                    TimePickerDialog(context, { _, hour, minute ->
                        date.clear()
                        date.set(year, month, day, hour, minute)
                        if (date.timeInMillis > System.currentTimeMillis()) {
                            Toast.makeText(context, R.string.libre2_start_in_future, Toast.LENGTH_SHORT).show()
                        } else {
                            onStartChanged(date.timeInMillis)
                            onDismiss()
                        }
                    }, initialHour, initialMinute, DateFormat.is24HourFormat(context)).show()
                }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).apply {
                    datePicker.maxDate = System.currentTimeMillis()
                }.show()
            }) { Text(stringResource(R.string.libre2_select_start)) }
        },
        dismissButton = {
            if (confirmedStartMs > 0L) {
                TextButton(onClick = {
                    onStartChanged(0L)
                    onDismiss()
                }) { Text(stringResource(R.string.clear)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
