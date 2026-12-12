package top.ntutn.kica.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import com.arkivanov.decompose.DecomposeSettings
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.ntutn.kica.data.InMemoryLibraryRepository
import top.ntutn.kica.data.PicaRepository
import top.ntutn.kica.data.TitleTranslationService
import top.ntutn.kica.data.TitleTranslationState
import top.ntutn.kica.model.*
import top.ntutn.kica.ui.navigation.AppServices
import top.ntutn.kica.ui.navigation.RootComponent
import top.ntutn.kica.ui.navigation.SectionId
import top.ntutn.kica.ui.navigation.SessionProgressCoordinator
import top.ntutn.kica.ui.screen.ReaderStore
import top.ntutn.kica.ui.screen.ReaderStoreScreen
import top.ntutn.kica.ui.state.LocalTitleTranslationService
import top.ntutn.kica.ui.theme.KicaFluentTheme

@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class, ExperimentalDecomposeApi::class)
class ReaderWindowTitleCompositionTest {
    @Test
    fun kicaAppUpdatesWindowTitleInReaderAndResetsWhenLockedSwitchedOrExited() = runTest {
        val previousDecompose = DecomposeSettings.settings
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        DecomposeSettings.settings = previousDecompose.copy(mainThreadCheckEnabled = false)

        val credentials = NavigationCredentials()
        val pica = ReaderTitleRepository(
            comic = ComicDetail("c1", "星海奇谭"),
            episodes = listOf(
                Episode("e1", "c1", 1, "第一话 启程", 2),
                Episode("e2", "c1", 2, "第二话 迷航", 2),
            ),
        ).apply {
            session.value = UserSession("token", "user@example.com")
        }
        val library = InMemoryLibraryRepository()
        val translation = FakeTitleTranslationService()
        val services = AppServices(pica, library, NavigationDownloads(), NavigationPlatform(credentials), translation)
        val lifecycle = LifecycleRegistry().apply { resume() }
        val instances = InstanceKeeperDispatcher()
        val root = RootComponent(DefaultComponentContext(lifecycle, StateKeeperDispatcher(), instances), services)
        val reportedTitles = mutableListOf<String>()
        val scene = ImageComposeScene(600, 400, coroutineContext = backgroundScope.coroutineContext) {
            KicaApp(root, onWindowTitleChange = { reportedTitles += it })
        }
        fun settle() {
            repeat(4) {
                Snapshot.sendApplyNotifications()
                scene.render().close()
                runCurrent()
            }
        }

        try {
            settle()
            assertEquals(DEFAULT_WINDOW_TITLE, reportedTitles.last())

            val main = root.main.value.child!!.instance
            main.navigate(AppRoute.Reader("c1", "e1"))
            settle()
            assertEquals("星海奇谭 - 第一话 启程 - Kica", reportedTitles.last())

            // Switching to another section hides the reader and resets the title.
            main.selectSection(SectionId.FAVORITES)
            settle()
            assertEquals(DEFAULT_WINDOW_TITLE, reportedTitles.last())

            // Returning to the section with the active reader restores its title.
            main.selectSection(SectionId.HOME)
            settle()
            assertEquals("星海奇谭 - 第一话 启程 - Kica", reportedTitles.last())

            // Enabling lock screen hides the reader title until unlocked.
            library.updateSettings { it.copy(lockEnabled = true, lockPasswordHash = "hash") }
            root.onHostBackground()
            root.onHostForeground()
            settle()
            assertEquals(DEFAULT_WINDOW_TITLE, reportedTitles.last())

            root.unlock()
            settle()
            assertEquals("星海奇谭 - 第一话 启程 - Kica", reportedTitles.last())

            // Leaving the reader restores the default title.
            main.back()
            settle()
            assertEquals(DEFAULT_WINDOW_TITLE, reportedTitles.last())
        } finally {
            scene.close()
            root.close()
            lifecycle.destroy()
            instances.destroy()
            runCurrent()
            DecomposeSettings.settings = previousDecompose
            Dispatchers.resetMain()
        }
    }

    @Test
    fun readerUpdatesWindowTitleOnChapterChangeAndTranslationAndOfflineFallback() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val controller = WindowTitleController()
        val library = InMemoryLibraryRepository()
        val translation = FakeTitleTranslationService(mapOf("Original Title" to "翻译作品名"))
        val pica = ReaderTitleRepository(
            comic = ComicDetail("c1", "Original Title"),
            episodes = listOf(
                Episode("e1", "c1", 1, "Chapter 1", 2),
                Episode("e2", "c1", 2, "Chapter 2", 2),
            ),
        )
        val writer = SessionProgressCoordinator(backgroundScope, library)
        val storeScope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext[Job]))
        val store = ReaderStore("entry-1", "c1", "e1", pica, library, writer, ReaderTestFiles, scope = storeScope)
        val platform = NavigationPlatform(NavigationCredentials())
        val mounted = mutableStateOf(true)
        val scene = ImageComposeScene(600, 400, coroutineContext = backgroundScope.coroutineContext) {
            CompositionLocalProvider(
                LocalWindowTitleController provides controller,
                LocalTitleTranslationService provides translation,
            ) {
                KicaFluentTheme {
                    if (mounted.value) ReaderStoreScreen(store, platform) { }
                }
            }
        }
        fun settle() {
            repeat(4) {
                Snapshot.sendApplyNotifications()
                scene.render().close()
                runCurrent()
            }
        }

        try {
            settle()
            assertEquals("Original Title - Chapter 1 - Kica", controller.title)

            assertTrue(store.changeChapter(true))
            settle()
            assertEquals("Original Title - Chapter 2 - Kica", controller.title)

            translation.enable()
            settle()
            assertEquals("翻译作品名 - Chapter 2 - Kica", controller.title)

            mounted.value = false
            settle()
            assertEquals(DEFAULT_WINDOW_TITLE, controller.title)
        } finally {
            scene.close()
            store.onDestroy()
            runCurrent()
            Dispatchers.resetMain()
        }

        // Offline fallback when comic & episode network requests fail.
        val offlineLibrary = InMemoryLibraryRepository()
        offlineLibrary.upsertDownload(
            DownloadTask(
                id = "dl-1",
                comic = ComicSummary("c-off", "离线作品"),
                episode = Episode("e-off", "c-off", 1, "离线章节", 1),
                status = DownloadStatus.COMPLETED,
            ),
        )
        val failingPica = ReaderTitleRepository(failMetadata = true)
        val offlineScope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext[Job]))
        val offlineWriter = SessionProgressCoordinator(backgroundScope, offlineLibrary)
        val offlineStore = ReaderStore("entry-off", "c-off", "e-off", failingPica, offlineLibrary, offlineWriter, ReaderTestFiles, scope = offlineScope)
        offlineStore.ensureLoaded()
        runCurrent()
        assertEquals("离线作品", offlineStore.state.value.comicTitle)
        assertEquals("离线章节", offlineStore.state.value.episodeTitle)
        offlineStore.onDestroy()
    }

    private class ReaderTitleRepository(
        private val comic: ComicDetail = ComicDetail("c1", "Fixture"),
        private val episodes: List<Episode> = emptyList(),
        private val failMetadata: Boolean = false,
    ) : PicaRepository {
        override val session = MutableStateFlow<UserSession?>(null)
        override suspend fun restoreSession() = Unit
        override suspend fun updateNetworkSettings(settings: NetworkSettings) = Unit
        override suspend fun login(email: String, password: String): UserSession = error("Unused")
        override suspend fun logout() { session.value = null }
        override suspend fun recommendations(): List<ComicSummary> = emptyList()
        override suspend fun randomComics(): List<ComicSummary> = emptyList()
        override suspend fun categories(): List<ComicCategory> = emptyList()
        override suspend fun ranking(period: RankPeriod): List<ComicSummary> = emptyList()
        override suspend fun search(keyword: String, categories: List<String>, page: Int): ComicPage = ComicPage(emptyList(), page, 1)
        override suspend fun favorites(page: Int): ComicPage = ComicPage(emptyList(), page, 1)
        override suspend fun comic(id: String): ComicDetail = if (failMetadata) error("Offline") else comic
        override suspend fun episodes(comicId: String): List<Episode> = if (failMetadata) error("Offline") else episodes
        override suspend fun pages(comicId: String, episodeId: String): List<PageRef> = emptyList()
        override suspend fun toggleFavorite(comicId: String) = true
        override suspend fun like(comicId: String) = true
    }

    private class FakeTitleTranslationService(
        private val translations: Map<String, String> = emptyMap(),
    ) : TitleTranslationService {
        override val enabled = MutableStateFlow(false)
        override val state = MutableStateFlow<TitleTranslationState>(TitleTranslationState.Disabled)
        override suspend fun isModelAvailable() = true
        override suspend fun enable() {
            enabled.value = true
            state.value = TitleTranslationState.Ready
        }
        override suspend fun disable() {
            enabled.value = false
            state.value = TitleTranslationState.Disabled
        }
        override fun cancelPreparation() = Unit
        override suspend fun translate(originalTitle: String): String? = translations[originalTitle]
        override suspend fun clearCache() = Unit
        override fun updateNetworkSettings(settings: NetworkSettings) = Unit
        override fun close() = Unit
    }
}
