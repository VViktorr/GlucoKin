package tk.glucodata.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import tk.glucodata.R
import tk.glucodata.data.ExportPackageExporter
import java.text.DateFormat
import java.util.Date

@Composable
internal fun backupImportDescription(uri: Uri): String {
    val context = LocalContext.current
    var description by remember(uri) { mutableStateOf("") }
    LaunchedEffect(uri) {
        description = ExportPackageExporter.validateBackup(context, uri).fold(
            onSuccess = { backup ->
                buildList {
                    if (backup.createdAtEpochMillis > 0) {
                        add(DateFormat.getDateTimeInstance().format(Date(backup.createdAtEpochMillis)))
                    }
                    if (backup.reconnectProfiles.isNotEmpty()) {
                        add("Libre 2 Gen1 · " + backup.reconnectProfiles.joinToString())
                    }
                    if (backup.sensorViewModes.isNotEmpty()) {
                        val labels = listOf(R.string.auto, R.string.raw, R.string.auto_raw, R.string.raw_auto)
                        add(context.getString(R.string.data_mode) + " · " +
                            backup.sensorViewModes.joinToString { context.getString(labels[it]) })
                    }
                    add(context.getString(R.string.scheduled_backup_test_success,
                        backup.historyReadings, backup.journalEntries, backup.journalFoods,
                        backup.insulinPresets, backup.calibrations,
                        context.getString(if (backup.settingsIncluded) android.R.string.yes else android.R.string.no)))
                }.joinToString("\n")
            },
            onFailure = { context.getString(R.string.scheduled_backup_test_failed,
                it.localizedMessage ?: context.getString(R.string.unknown_error)) }
        )
    }
    return listOf(description, stringResource(R.string.settings_import_confirm_message))
        .filter(String::isNotBlank).joinToString("\n\n")
}
