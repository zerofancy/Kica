package top.ntutn.kica.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import top.ntutn.kica.model.AppSettings
import top.ntutn.kica.model.ComicSummary
import top.ntutn.kica.model.NetworkSettings
import top.ntutn.kica.model.ThemePreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PickyModeTest {
    private val comic = ComicSummary("one", "Book")
    private val picky = AppSettings(pickyModeEnabled = true, allowedTags = setOf(" TRAVEL ", "科幻"))

    @Test
    fun legacySettingsDefaultToDisabledAndEmptyAllowlist() {
        val settings = Json.decodeFromString<AppSettings>("""{"titleTranslationEnabled":true}""")
        assertFalse(settings.pickyModeEnabled)
        assertEquals(emptySet(), settings.allowedTags)
        assertTrue(settings.titleTranslationEnabled)
        assertEquals(AppSettings(), Json.decodeFromString<AppSettings>("{}"))
    }

    @Test
    fun pickyModeRequiresAnyWholeNormalizedAllowedTag() {
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, picky, listOf("unrelated", "travel")))
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, picky, listOf(" 科幻 ")))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, picky, listOf("travelling", "科幻冒险")))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, picky, emptyList()))
        assertEquals(ComicVisibility.UNKNOWN, comicVisibility(comic, picky))
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic.copy(tags = listOf("travel")), picky))
    }

    @Test
    fun emptyAllowlistBlocksEvenUnknownAndCategoryAndBlacklistWin() {
        val empty = picky.copy(allowedTags = emptySet())
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, empty))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, empty, emptyList()))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, empty, listOf("travel")))
        val blocked = picky.copy(blockedTags = setOf("travel"))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, blocked, listOf(" TRAVEL ", "科幻")))
        assertEquals(ComicVisibility.UNKNOWN, comicVisibility(comic, blocked))
        val category = comic.copy(categories = listOf("hidden"))
        val rules = picky.copy(blockedCategories = setOf("hidden"))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(category, rules))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(category, rules, listOf("travel")))
    }

    @Test
    fun disabledPickyModePreservesExistingRulesAndIgnoresAllowlist() {
        val disabled = picky.copy(pickyModeEnabled = false)
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, disabled))
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, disabled, emptyList()))
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, disabled, listOf("other")))
        val blocked = disabled.copy(blockedTags = setOf("blocked"))
        assertEquals(ComicVisibility.UNKNOWN, comicVisibility(comic, blocked))
        assertEquals(ComicVisibility.BLOCKED, comicVisibility(comic, blocked, listOf(" BLOCKED ")))
        assertEquals(ComicVisibility.VISIBLE, comicVisibility(comic, blocked, listOf("other")))
    }

    @Test
    fun tagVerificationRequirementIsSharedForBothRuleTypes() {
        assertFalse(AppSettings().requiresTagVerification)
        assertFalse(picky.copy(pickyModeEnabled = false).requiresTagVerification)
        assertFalse(picky.copy(allowedTags = emptySet()).requiresTagVerification)
        assertFalse(picky.copy(allowedTags = emptySet(), blockedTags = setOf("blocked")).requiresTagVerification)
        assertTrue(picky.requiresTagVerification)
        assertTrue(AppSettings(blockedTags = setOf("blocked")).requiresTagVerification)
        assertFalse(AppSettings(blockedCategories = setOf("category")).requiresTagVerification)
    }

    @Test
    fun atomicPickyUpdatesPreserveOtherSettingsAndConcurrentEdits() = runTest {
        val library = InMemoryLibraryRepository()
        val existing = AppSettings(
            theme = ThemePreference.DARK,
            titleTranslationEnabled = true,
            network = NetworkSettings(proxyHost = "localhost", proxyPort = 8123),
            blockedCategories = setOf("category"),
            blockedTags = setOf("blocked"),
            aiOperationEnabled = true,
        )
        library.updateSettings(existing)
        // Even a transform returning a fresh/stale snapshot cannot change unrelated settings.
        library.updatePickyMode { AppSettings(pickyModeEnabled = true, allowedTags = setOf("first")) }
        assertEquals(existing.copy(pickyModeEnabled = true, allowedTags = setOf("first")), library.settings().first())
        coroutineScope {
            repeat(50) { index ->
                launch(Dispatchers.Default) { library.updatePickyMode { it.copy(allowedTags = it.allowedTags + "$index") } }
            }
            repeat(50) {
                launch(Dispatchers.Default) {
                    library.updateSettings { it.copy(desktopDownloadConcurrency = it.desktopDownloadConcurrency + 1) }
                }
            }
            launch(Dispatchers.Default) { library.updateSettings { it.copy(blockedCategories = it.blockedCategories + "second-category") } }
            launch(Dispatchers.Default) { library.updateBlockedTags { it + "second" } }
        }
        val allowed = setOf("first") + (0 until 50).map(Int::toString)
        assertEquals(existing.copy(pickyModeEnabled = true, allowedTags = allowed,
            desktopDownloadConcurrency = existing.desktopDownloadConcurrency + 50,
            blockedCategories = setOf("category", "second-category"),
            blockedTags = setOf("blocked", "second")), library.settings().first())
        library.clearCache()
        library.updatePickyMode { it.copy(pickyModeEnabled = false) }
        assertEquals(allowed, library.settings().first().allowedTags)
        assertFalse(library.settings().first().pickyModeEnabled)
    }
}
