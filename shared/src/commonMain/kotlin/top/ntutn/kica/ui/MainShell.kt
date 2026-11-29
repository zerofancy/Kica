package top.ntutn.kica.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import top.ntutn.kica.data.LibraryRepository
import top.ntutn.kica.ui.store.TagActionStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.*
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import top.ntutn.kica.resources.*
import top.ntutn.kica.ui.navigation.SectionId
import top.ntutn.kica.ui.state.WindowLayout
import top.ntutn.kica.ui.state.classifyWindow

@Composable
private fun NavigationMenuItemScope.PickyModeSidebarToggle(
    library: LibraryRepository,
    actions: TagActionStore,
    expanded: Boolean,
) {
    val settings by library.settings().collectAsState(initial = null)
    val action by actions.state.collectAsState()
    val label = stringResource(Res.string.picky_mode)
    val failure = stringResource(Res.string.tags_save_failed)
    val checked = settings?.pickyModeEnabled == true
    val enabled = settings != null && !action.busy
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.semantics(mergeDescendants = true) {
            contentDescription = label
            role = Role.Switch
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
        }) {
            MenuItem(
                selected = checked,
                enabled = enabled,
                onClick = { actions.setPickyModeEnabled(!checked) },
                text = { Text(label) },
                icon = { Icon(Icons.Regular.Filter, contentDescription = null) },
                badge = if (expanded) {
                    { Switcher(checked = checked, enabled = enabled,
                        onCheckStateChange = actions::setPickyModeEnabled) }
                } else null,
            )
        }
        if (expanded && checked && settings?.allowedTags?.isEmpty() == true) {
            Text(stringResource(Res.string.picky_mode_empty), style = FluentTheme.typography.caption,
                modifier = Modifier.padding(start = 48.dp, end = 16.dp, bottom = 8.dp))
        }
        if (action.error != null) {
            Text(if (expanded) failure else "!", color = FluentTheme.colors.system.critical,
                modifier = Modifier.padding(start = if (expanded) 48.dp else 16.dp, end = 16.dp, bottom = 8.dp)
                    .semantics { contentDescription = failure })
        }
    }
}

private data class SectionDestination(val id: SectionId, val label: StringResource, val icon: ImageVector)
private val destinations = listOf(
    SectionDestination(SectionId.HOME, Res.string.home, Icons.Regular.Home),
    SectionDestination(SectionId.DISCOVER, Res.string.discover, Icons.Regular.Navigation),
    SectionDestination(SectionId.FAVORITES, Res.string.favorites, Icons.Regular.Heart),
    SectionDestination(SectionId.HISTORY, Res.string.history, Icons.Regular.History),
    SectionDestination(SectionId.DOWNLOADS, Res.string.downloads, Icons.Regular.ArrowDownload),
    SectionDestination(SectionId.SETTINGS, Res.string.settings, Icons.Regular.Settings),
)

@Composable
internal fun MainShell(
    selected: SectionId,
    onSelect: (SectionId) -> Unit,
    library: LibraryRepository,
    tagActions: TagActionStore,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = classifyWindow(maxWidth.value.toInt())
        val displayMode = when (layout) {
            WindowLayout.PHONE -> NavigationDisplayMode.LeftCollapsed
            WindowLayout.TABLET -> NavigationDisplayMode.LeftCompact
            WindowLayout.DESKTOP -> NavigationDisplayMode.Left
        }
        val navigation = rememberNavigationState(initialExpanded = layout == WindowLayout.DESKTOP)
        PlatformBackHandler(layout != WindowLayout.DESKTOP && navigation.expanded) {
            navigation.expanded = false
        }
        val select: (SectionId) -> Unit = {
            onSelect(it)
            if (layout != WindowLayout.DESKTOP) navigation.expanded = false
        }
        NavigationView(
            modifier = Modifier.fillMaxSize(), displayMode = displayMode, state = navigation,
            contentPadding = if (layout == WindowLayout.PHONE) PaddingValues(top = 48.dp) else PaddingValues(),
            title = { Text("Kica", style = FluentTheme.typography.subtitle) },
            menuItems = {
                destinations.dropLast(1).forEach { destination ->
                    menuItem(
                        selected = selected == destination.id,
                        onClick = { select(destination.id) },
                        text = { Text(stringResource(destination.label)) },
                        icon = { Icon(destination.icon, contentDescription = null) }, key = destination.id,
                    )
                }
            },
            footerItems = {
                item(key = "picky-mode-toggle") {
                    PickyModeSidebarToggle(library, tagActions, expanded = navigation.expanded)
                }
                val destination = destinations.last()
                menuItem(
                    selected = selected == destination.id,
                    onClick = { select(destination.id) },
                    text = { Text(stringResource(destination.label)) },
                    icon = { Icon(destination.icon, contentDescription = null) }, key = destination.id,
                )
            },
            pane = content,
        )
    }
}
