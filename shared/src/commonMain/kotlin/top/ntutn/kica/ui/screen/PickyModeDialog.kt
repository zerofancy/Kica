package top.ntutn.kica.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.composefluent.component.Switcher
import io.github.composefluent.component.Text
import org.jetbrains.compose.resources.stringResource
import top.ntutn.kica.data.LibraryRepository
import top.ntutn.kica.data.tagKey
import top.ntutn.kica.model.AppSettings
import top.ntutn.kica.resources.*
import top.ntutn.kica.ui.PlatformVerticalScrollbar
import top.ntutn.kica.ui.component.*
import top.ntutn.kica.ui.store.LocalTagActions

@Composable
internal fun PickyModeSettingsEntry(library: LibraryRepository) {
    var open by remember { mutableStateOf(false) }
    val settings by library.settings().collectAsState(initial = AppSettings())
    FluentButton(onClick = { open = true }) {
        Text(stringResource(Res.string.picky_mode_manage, settings.allowedTags.size))
    }
    if (open) PickyModeDialog(library) { open = false }
}

@Composable
internal fun PickyModeDialog(library: LibraryRepository, onDismiss: () -> Unit) {
    val settingsValue by library.settings().collectAsState(initial = null)
    val settings = settingsValue ?: AppSettings()
    val actions = checkNotNull(LocalTagActions.current)
    val action by actions.state.collectAsState()
    val busy = action.busy || settingsValue == null
    var input by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var seenVersion by remember { mutableIntStateOf(action.version) }
    val saved = stringResource(Res.string.tags_updated)
    val failed = stringResource(Res.string.tags_save_failed)
    val duplicate = stringResource(Res.string.tags_duplicate)
    LaunchedEffect(action.version, action.error) {
        if (action.version > seenVersion) {
            seenVersion = action.version
            feedback = saved
            input = ""
        }
        if (action.error != null) feedback = failed
    }
    TagDialog(stringResource(Res.string.picky_mode_manage, settings.allowedTags.size), onDismiss) {
        Text(stringResource(Res.string.picky_mode_hint))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switcher(checked = settings.pickyModeEnabled, enabled = !busy,
                onCheckStateChange = { enabled -> actions.updatePickyMode { it.copy(pickyModeEnabled = enabled) } })
            Text(stringResource(Res.string.picky_mode))
        }
        if (settings.allowedTags.isEmpty()) Text(stringResource(Res.string.picky_mode_empty))
        Text(stringResource(Res.string.picky_mode_unknown))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FluentTextField(input, { input = it }, Modifier.weight(1f), enabled = !busy,
                placeholder = { Text(stringResource(Res.string.tags_input)) })
            FluentButton(enabled = !busy && input.isNotBlank(), onClick = {
                val tag = input.trim()
                if (settings.allowedTags.any { tagKey(it) == tagKey(tag) }) feedback = duplicate
                else actions.updatePickyMode { current ->
                    current.copy(allowedTags = if (current.allowedTags.any { tagKey(it) == tagKey(tag) })
                        current.allowedTags else current.allowedTags + tag)
                }
            }) { Text(stringResource(Res.string.tags_add)) }
        }
        FluentTextField(filter, { filter = it }, Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(Res.string.tags_filter)) })
        val shown = settings.allowedTags.filter { tagKey(filter) in tagKey(it) }.sortedBy(::tagKey)
        val listState = rememberLazyListState()
        Box(Modifier.fillMaxWidth().heightIn(min = 64.dp, max = 240.dp)) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().padding(end = 12.dp)) {
                if (shown.isEmpty()) item { Text(stringResource(Res.string.tags_rule_empty)) }
                items(shown, key = { it }) { tag ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tag, Modifier.weight(1f))
                        FluentTextButton(enabled = !busy, onClick = {
                            actions.updatePickyMode { it.copy(allowedTags = it.allowedTags - tag) }
                        }) { Text(stringResource(Res.string.picky_mode_remove)) }
                    }
                }
            }
            PlatformVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
        }
        feedback?.let { Text(it) }
        FluentButton(enabled = !busy && settings.allowedTags.isNotEmpty(), onClick = { confirm = true }) {
            Text(stringResource(Res.string.picky_mode_clear))
        }
    }
    if (confirm) TagDialog(stringResource(Res.string.picky_mode_clear), { confirm = false }) {
        Text(stringResource(Res.string.picky_mode_clear_confirm))
        FluentButton(enabled = !busy, onClick = {
            confirm = false
            actions.updatePickyMode { it.copy(allowedTags = emptySet()) }
        }) { Text(stringResource(Res.string.tags_confirm)) }
    }
}
