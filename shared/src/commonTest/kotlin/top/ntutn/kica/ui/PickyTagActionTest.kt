package top.ntutn.kica.ui

import kotlinx.coroutines.flow.first
import top.ntutn.kica.model.AppSettings
import top.ntutn.kica.ui.store.TagActionStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PickyTagActionTest {
    @Test
    fun sidebarTogglePreservesTagsAndOtherSettingsAndUsesLatestState() = navigationTest {
        val initial = AppSettings(allowedTags = setOf("Alpha"), blockedTags = setOf("Beta"),
            blockedCategories = setOf("category"), titleTranslationEnabled = true)
        library.updateSettings(initial)
        val actions = TagActionStore(library)
        try {
            actions.setPickyModeEnabled(true)
            assertEquals(initial.copy(pickyModeEnabled = true), library.settings().first())
            // Simulate an allowlist edit from another entry before switching off.
            library.updatePickyMode { it.copy(allowedTags = it.allowedTags + "Gamma") }
            actions.setPickyModeEnabled(false)
            assertEquals(initial.copy(allowedTags = setOf("Alpha", "Gamma")), library.settings().first())
            assertFalse(actions.state.value.busy)
            assertEquals(2, actions.state.value.version)
        } finally { actions.onDestroy() }
    }

    @Test
    fun failedSidebarToggleKeepsPersistedStateAndReportsError() = navigationTest {
        val failing = object : top.ntutn.kica.data.LibraryRepository by library {
            override suspend fun updatePickyMode(transform: (AppSettings) -> AppSettings) { error("write failed") }
        }
        val actions = TagActionStore(failing)
        try {
            actions.setPickyModeEnabled(true)
            assertFalse(library.settings().first().pickyModeEnabled)
            assertFalse(actions.state.value.busy)
            assertEquals("write failed", actions.state.value.error)
            assertEquals(0, actions.state.value.version)
        } finally { actions.onDestroy() }
    }

    @Test
    fun tagActionsAddAndRemoveNormalizedTagsWithoutEnablingTheMode() = navigationTest {
        val initial = AppSettings(blockedTags = setOf("Alpha"))
        library.updateSettings(initial)
        val actions = TagActionStore(library)
        try {
            actions.setPickyTag(" Alpha ", included = true)
            assertEquals(initial.copy(allowedTags = setOf("Alpha")), library.settings().first())
            actions.setPickyTag("ALPHA", included = true)
            assertEquals(setOf("Alpha"), library.settings().first().allowedTags)
            actions.setPickyTag("Beta", included = true)
            assertEquals(setOf("Alpha", "Beta"), library.settings().first().allowedTags)
            actions.setPickyTag(" alpha ", included = false)
            assertEquals(initial.copy(allowedTags = setOf("Beta")), library.settings().first())
            assertFalse(actions.state.value.busy)
            assertEquals(4, actions.state.value.version)
        } finally { actions.onDestroy() }
    }

    @Test
    fun removingLastTagKeepsPickyModeEnabledAndBlankTagsAreIgnored() = navigationTest {
        val initial = AppSettings(pickyModeEnabled = true, allowedTags = setOf("Alpha", " ALPHA "))
        library.updateSettings(initial)
        val actions = TagActionStore(library)
        try {
            actions.setPickyTag("  ", included = true)
            assertEquals(initial, library.settings().first())
            assertEquals(0, actions.state.value.version)
            actions.setPickyTag("alpha", included = false)
            assertEquals(initial.copy(allowedTags = emptySet()), library.settings().first())
        } finally { actions.onDestroy() }
    }
}
