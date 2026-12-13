package tk.glucodata.ui.designsystem

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tk.glucodata.R

private enum class ThemeAction(val title: Int) {
    CREATE(R.string.theme_store_new), RENAME(R.string.theme_store_rename),
    COPY(R.string.theme_store_copy), REPLACE(R.string.theme_store_replace),
    DELETE(R.string.theme_store_delete)
}

// Keep named copies independent from Design.save(), which replaces the active settings.
@Composable
internal fun SavedThemes(draft: AppearanceProfile, preview: (AppearanceProfile) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("glucokin_saved_themes", Context.MODE_PRIVATE) }
    var open by rememberSaveable { mutableStateOf(false) }
    var action by rememberSaveable { mutableStateOf<ThemeAction?>(null) }
    var source by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    tk.glucodata.ui.components.SettingsItem(title = stringResource(R.string.theme_store_title),
        icon = tk.glucodata.ui.symbols.Symbols.FolderOpenFilled, iconTint = MaterialTheme.colorScheme.primary,
        onClick = { open = true }, trailingContent = { Icon(tk.glucodata.ui.symbols.Symbols.ChevronRightFilled, null) })
    if (!open) return
    val names = remember(revision, prefs) { prefs.all.keys.sortedWith(String.CASE_INSENSITIVE_ORDER) }
    fun begin(operation: ThemeAction, name: String = "") {
        source = name
        input = if (operation == ThemeAction.RENAME) name else ""
        error = false
        action = operation
    }
    val operation = action
    if (operation != null) {
        val naming = operation == ThemeAction.CREATE || operation == ThemeAction.RENAME || operation == ThemeAction.COPY
        val name = if (naming) input.trim() else source
        val conflict = naming && names.any { it.equals(name, ignoreCase = true) &&
            !(operation == ThemeAction.RENAME && it == source) }
        AlertDialog(onDismissRequest = { action = null },
            title = { Text(stringResource(operation.title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (source.isNotEmpty()) Text(source)
                    if (naming) OutlinedTextField(
                        value = input, onValueChange = { input = it.take(60) },
                        singleLine = true, label = { Text(stringResource(R.string.theme_store_name)) },
                        isError = conflict
                    )
                    if (conflict) Text(stringResource(R.string.theme_store_exists), color = MaterialTheme.colorScheme.error)
                    if (error) Text(stringResource(R.string.design_error), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotEmpty() && !conflict &&
                    !(operation == ThemeAction.RENAME && name == source), onClick = {
                    val edit = prefs.edit()
                    when (operation) {
                        ThemeAction.DELETE -> edit.remove(source)
                        ThemeAction.CREATE, ThemeAction.REPLACE -> edit.putString(name, draft.encode())
                        ThemeAction.COPY, ThemeAction.RENAME -> {
                            val value = prefs.getString(source, null)
                            if (value == null) {
                                error = true
                                return@TextButton
                            }
                            if (operation == ThemeAction.RENAME) edit.remove(source)
                            edit.putString(name, value)
                        }
                    }
                    edit.apply()
                    revision++
                    action = null
                }) { Text(stringResource(if (operation == ThemeAction.DELETE) R.string.theme_store_delete else R.string.save)) }
            },
            dismissButton = { TextButton({ action = null }) { Text(stringResource(android.R.string.cancel)) } })
        return
    }
    AlertDialog(
        onDismissRequest = { open = false; error = false },
        title = { Text(stringResource(R.string.theme_store_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.theme_store_hint), style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton({ begin(ThemeAction.CREATE) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.theme_store_new))
                }
                if (error) Text(stringResource(R.string.design_error), color = MaterialTheme.colorScheme.error)
                for (name in names) key(name) {
                    var menu by remember { mutableStateOf(false) }
                    val saved = remember(revision, draft, name) {
                        runCatching { draft.importProfile(requireNotNull(prefs.getString(name, null))) }.getOrNull()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            if (saved == null) error = true else {
                                preview(saved)
                                error = false
                                open = false
                            }
                        }, modifier = Modifier.weight(1f)) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (saved != null) Text(
                                    (saved.styles[Area.APP] ?: Skin.CLASSIC).label + " · " + saved.font.displayName(context),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Box {
                            IconButton({ menu = true }) {
                                Icon(tk.glucodata.ui.symbols.Symbols.SettingsFilled,
                                    contentDescription = stringResource(R.string.theme_store_manage, name))
                            }
                            StyledDropdownMenu(menu, { menu = false }) {
                                for (item in ThemeAction.entries) if (item != ThemeAction.CREATE) {
                                    DropdownMenuItem(text = { Text(stringResource(item.title)) },
                                        onClick = { menu = false; begin(item, name) })
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false; error = false }) { Text(stringResource(R.string.close)) } })
}
