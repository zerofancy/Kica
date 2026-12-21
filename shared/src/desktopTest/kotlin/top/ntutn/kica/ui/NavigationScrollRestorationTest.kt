package top.ntutn.kica.ui

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import com.arkivanov.decompose.DecomposeSettings
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.essenty.instancekeeper.InstanceKeeperDispatcher
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.destroy
import com.arkivanov.essenty.lifecycle.resume
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.ntutn.kica.data.InMemoryLibraryRepository
import top.ntutn.kica.data.LibraryRepository
import top.ntutn.kica.data.PicaRepository
import top.ntutn.kica.model.*
import top.ntutn.kica.ui.navigation.AppServices
import top.ntutn.kica.ui.navigation.MainComponent
import top.ntutn.kica.ui.navigation.RootComponent
import top.ntutn.kica.ui.navigation.SectionId

@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class, ExperimentalDecomposeApi::class)
class NavigationScrollRestorationTest {
    @Test
    fun favoritesScrollPositionSurvivesDetailAndReaderRoundTrip() = withHarness(asyncSettings = true) { main, scene, settle ->
        main.selectSection(SectionId.FAVORITES)
        settle()

        scrollGridToIndex(scene, 18)
        settle()
        scrollGridToIndex(scene, 35)
        settle()
        val expected = visibleComicTitles(scene)
        assertTrue(expected.isNotEmpty() && "Comic 0" !in expected, "Expected scrolled favorites, got $expected")

        main.navigate(AppRoute.Detail("c30"))
        settle()
        main.navigate(AppRoute.Reader("c30", "e1"))
        settle()
        main.back()
        settle()
        main.back()
        settle()

        assertEquals(expected, visibleComicTitles(scene))
    }

    @Test
    fun detailScrollPositionSurvivesReaderRoundTrip() = withHarness(asyncSettings = false) { main, scene, settle ->
        main.selectSection(SectionId.FAVORITES)
        settle()
        main.navigate(AppRoute.Detail("c30"))
        settle()

        val initialOffset = contentVerticalScrollOffset(scene)
        scrollContentBy(scene, 600f)
        repeat(4) { settle() }
        val scrolledOffset = contentVerticalScrollOffset(scene)
        assertTrue(scrolledOffset > initialOffset, "Expected detail scroll offset to advance, got $scrolledOffset")

        main.navigate(AppRoute.Reader("c30", "e1"))
        settle()
        main.back()
        settle()

        assertEquals(scrolledOffset, contentVerticalScrollOffset(scene))
    }

    @Test
    fun favoritesScrollPositionSurvivesSwitchingToSectionInReader() = withHarness(asyncSettings = false) { main, scene, settle ->
        main.selectSection(SectionId.FAVORITES)
        settle()

        scrollGridToIndex(scene, 18)
        settle()
        scrollGridToIndex(scene, 35)
        settle()
        val expected = visibleComicTitles(scene)
        assertTrue(expected.isNotEmpty() && "Comic 0" !in expected, "Expected scrolled favorites, got $expected")

        main.selectSection(SectionId.HOME)
        settle()
        main.navigate(AppRoute.Reader("c30", "e1"))
        settle()
        main.selectSection(SectionId.FAVORITES)
        settle()

        assertEquals(expected, visibleComicTitles(scene))
    }

    private fun withHarness(
        asyncSettings: Boolean,
        block: TestScope.(MainComponent, ImageComposeScene, () -> Unit) -> Unit,
    ) = runTest {
        val previousDecompose = DecomposeSettings.settings
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        DecomposeSettings.settings = previousDecompose.copy(mainThreadCheckEnabled = false)

        val pica = ScrollFixtureRepository()
        val baseLibrary = InMemoryLibraryRepository()
        val library: LibraryRepository = if (asyncSettings) {
            object : LibraryRepository by baseLibrary {
                override fun settings(): Flow<AppSettings> = flow {
                    delay(10)
                    baseLibrary.settings().collect { emit(it) }
                }
            }
        } else baseLibrary
        val services = AppServices(
            pica = pica,
            library = library,
            downloads = NavigationDownloads(),
            platform = NavigationPlatform(NavigationCredentials()),
            translation = NavigationTranslation(),
        )
        val lifecycle = LifecycleRegistry().apply { resume() }
        val instances = InstanceKeeperDispatcher()
        val root = RootComponent(DefaultComponentContext(lifecycle, StateKeeperDispatcher(), instances), services)
        val scene = ImageComposeScene(1000, 700, coroutineContext = backgroundScope.coroutineContext) {
            KicaApp(root)
        }
        var frameTime = 0L
        val settle: () -> Unit = {
            repeat(12) {
                frameTime += 16_000_000L
                Snapshot.sendApplyNotifications()
                scene.render(frameTime).close()
                testScheduler.advanceTimeBy(50)
                runCurrent()
            }
        }
        try {
            settle()
            val main = root.main.value.child!!.instance
            block(main, scene, settle)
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

    private fun rootSemantics(scene: ImageComposeScene): SemanticsNode {
        val inner = scene.javaClass.getDeclaredField("scene").apply { isAccessible = true }.get(scene)
        val mainOwner = inner.javaClass.getDeclaredField("mainOwner").apply { isAccessible = true }.get(inner)
        val owner = mainOwner!!.javaClass.getMethod("getSemanticsOwner").invoke(mainOwner)
        return owner.javaClass.getMethod("getUnmergedRootSemanticsNode").invoke(owner) as SemanticsNode
    }

    private fun scrollGridToIndex(scene: ImageComposeScene, index: Int) {
        val targets = mutableListOf<SemanticsNode>()
        fun find(node: SemanticsNode) {
            if (SemanticsActions.ScrollToIndex in node.config) targets += node
            node.children.forEach(::find)
        }
        find(rootSemantics(scene))
        targets.last().config[SemanticsActions.ScrollToIndex].action?.invoke(index)
    }

    private fun contentVerticalScrollNode(scene: ImageComposeScene): SemanticsNode {
        val targets = mutableListOf<SemanticsNode>()
        fun find(node: SemanticsNode) {
            if (SemanticsProperties.VerticalScrollAxisRange in node.config && SemanticsActions.ScrollBy in node.config) {
                targets += node
            }
            node.children.forEach(::find)
        }
        find(rootSemantics(scene))
        return targets.last()
    }

    private fun contentVerticalScrollOffset(scene: ImageComposeScene): Float =
        contentVerticalScrollNode(scene).config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrollContentBy(scene: ImageComposeScene, dy: Float) {
        contentVerticalScrollNode(scene).config[SemanticsActions.ScrollBy].action?.invoke(0f, dy)
    }

    private fun visibleComicTitles(scene: ImageComposeScene): List<String> {
        val titles = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            if (SemanticsProperties.Text in node.config) {
                node.config[SemanticsProperties.Text].forEach { titles += it.text }
            }
            node.children.forEach(::walk)
        }
        walk(rootSemantics(scene))
        return titles.filter { it.startsWith("Comic ") }.take(4)
    }

    private class ScrollFixtureRepository : PicaRepository {
        private val comics = (0 until 80).map { ComicSummary("c$it", "Comic $it", author = "Author $it") }
        override val session = MutableStateFlow<UserSession?>(UserSession("token", "user@example.com"))
        override suspend fun restoreSession() = Unit
        override suspend fun updateNetworkSettings(settings: NetworkSettings) = Unit
        override suspend fun login(email: String, password: String) = session.value!!
        override suspend fun logout() = Unit
        override suspend fun recommendations() = comics.take(10)
        override suspend fun randomComics() = emptyList<ComicSummary>()
        override suspend fun categories() = emptyList<ComicCategory>()
        override suspend fun ranking(period: RankPeriod) = emptyList<ComicSummary>()
        override suspend fun search(keyword: String, categories: List<String>, page: Int) = ComicPage(emptyList(), 1, 1)
        override suspend fun favorites(page: Int) = ComicPage(comics.drop((page - 1) * 20).take(20), page, 4)
        override suspend fun comic(id: String) = ComicDetail(id, "Title $id", description = "Description", tags = listOf("safe"))
        override suspend fun episodes(comicId: String) = (1..30).map { Episode("e$it", comicId, it, "Episode $it", 2) }
        override suspend fun pages(comicId: String, episodeId: String) = listOf(PageRef(0, ""), PageRef(1, ""))
        override suspend fun toggleFavorite(comicId: String) = true
        override suspend fun like(comicId: String) = true
    }
}
