package top.ntutn.kica.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import top.ntutn.kica.db.KicaDatabase
import top.ntutn.kica.model.AppSettings
import top.ntutn.kica.model.NetworkSettings
import top.ntutn.kica.model.ReaderMode
import top.ntutn.kica.model.ThemePreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PickyModePersistenceTest {
    @Test
    fun legacyStoredSettingsDefaultToDisabledAndEmptyAllowlist() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            KicaDatabase.Schema.create(driver)
            KicaDatabase(driver).kicaQueries.upsertSetting("app", """{"blockedTags":["blocked"]}""")
            val library = SqlLibraryRepository(KicaDatabase(driver))
            val settings = library.settings().first()
            assertFalse(settings.pickyModeEnabled)
            assertEquals(emptySet(), settings.allowedTags)
            assertEquals(setOf("blocked"), settings.blockedTags)
            library.updatePickyMode { it.copy(pickyModeEnabled = true, allowedTags = setOf("travel")) }
            assertEquals(settings.copy(pickyModeEnabled = true, allowedTags = setOf("travel")), library.settings().first())
        } finally {
            driver.close()
        }
    }

    @Test
    fun generalSettingsTransformsAndPickyEditsPreserveEachOther() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            KicaDatabase.Schema.create(driver)
            val library = SqlLibraryRepository(KicaDatabase(driver))
            val existing = AppSettings(theme = ThemePreference.DARK, pickyModeEnabled = true,
                allowedTags = setOf("initial"), blockedTags = setOf("blocked"))
            library.updateSettings(existing)
            coroutineScope {
                repeat(20) { index ->
                    launch(Dispatchers.Default) {
                        library.updateSettings { it.copy(desktopDownloadConcurrency = it.desktopDownloadConcurrency + 1) }
                    }
                    launch(Dispatchers.Default) {
                        library.updatePickyMode { it.copy(allowedTags = it.allowedTags + "$index") }
                    }
                    launch(Dispatchers.Default) {
                        library.saveTagMetadata(TagMetadata("comic-$index", listOf("tag-$index"), index.toLong()))
                    }
                }
                launch(Dispatchers.Default) {
                    library.updateSettings { it.copy(blockedCategories = setOf("category")) }
                }
            }
            val expected = existing.copy(desktopDownloadConcurrency = existing.desktopDownloadConcurrency + 20,
                allowedTags = setOf("initial") + (0 until 20).map(Int::toString),
                blockedCategories = setOf("category"))
            assertEquals(expected, library.settings().first())
            repeat(20) { index ->
                assertEquals(listOf("tag-$index"), library.tagMetadata("comic-$index")?.tags)
            }
        } finally {
            driver.close()
        }
    }

    @Test
    fun pickyRulesSurviveDatabaseReopenWithoutOverwritingOtherSettings() = runTest {
        val file = Files.createTempFile("kica-picky-", ".db")
        val url = "jdbc:sqlite:${file.toAbsolutePath()}"
        val existing = AppSettings(
            theme = ThemePreference.DARK,
            readerMode = ReaderMode.PAGED_RIGHT_TO_LEFT,
            desktopDownloadConcurrency = 7,
            androidDownloadConcurrency = 2,
            preventScreenshots = false,
            titleTranslationEnabled = true,
            network = NetworkSettings(proxyHost = "localhost", proxyPort = 8123),
            lockEnabled = true,
            lockPasswordHash = "password-hash",
            lockPatternHash = "pattern-hash",
            blockedCategories = setOf("category"),
            blockedTags = setOf("blocked"),
            aiOperationEnabled = true,
        )
        try {
            val firstDriver = JdbcSqliteDriver(url)
            try {
                KicaDatabase.Schema.create(firstDriver)
                val library = SqlLibraryRepository(KicaDatabase(firstDriver))
                library.updateSettings(existing)
                library.updatePickyMode { AppSettings(pickyModeEnabled = true, allowedTags = setOf("travel")) }
                library.updateBlockedTags { it + "second" }
                library.updatePickyMode { it.copy(allowedTags = it.allowedTags + "科幻") }
                library.clearCache()
                assertEquals(existing.copy(pickyModeEnabled = true, allowedTags = setOf("travel", "科幻"),
                    blockedTags = setOf("blocked", "second")), library.settings().first())
            } finally {
                firstDriver.close()
            }
            val reopenedDriver = JdbcSqliteDriver(url)
            try {
                val library = SqlLibraryRepository(KicaDatabase(reopenedDriver))
                val expected = existing.copy(pickyModeEnabled = true, allowedTags = setOf("travel", "科幻"),
                    blockedTags = setOf("blocked", "second"))
                assertEquals(expected, library.settings().first())
                library.updatePickyMode { it.copy(pickyModeEnabled = false) }
                assertEquals(expected.copy(pickyModeEnabled = false), library.settings().first())
            } finally {
                reopenedDriver.close()
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
