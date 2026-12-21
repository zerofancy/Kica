package top.ntutn.kica.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.ntutn.kica.ui.theme.KicaFluentTheme
import top.ntutn.kica.ui.update.CompletedDownloadContent
import top.ntutn.kica.ui.update.UpdateDialogSurface
import top.ntutn.kica.ui.update.UpdateHost
import io.github.composefluent.component.Text
import top.ntutn.kica.update.FakeUpdateFile
import top.ntutn.kica.update.FakeUpdateRuntime
import top.ntutn.kica.update.UpdateDirectInstallResult
import top.ntutn.kica.update.UpdateHostActions
import top.ntutn.kica.update.UpdateStore
import top.ntutn.kica.update.UpdateRuntime
import top.ntutn.kica.update.UpdateInstallResult
import top.ntutn.kica.update.UpdateInstallSessionState
import top.ntutn.kica.update.UpdateInstallSessionStatus
import top.ntutn.updater.DownloadResult
import top.ntutn.updater.DownloadedFile

/** Headless Compose scenes: no real desktop focus, browser, installer or shutdown is used. */
@OptIn(ExperimentalComposeUiApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UpdateDownloadUiTest {
    @Test
    fun laterDoesNotExitAndExplicitConfirmationExitsOnce() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = UpdateStore(FakeUpdateRuntime(), parentScope = backgroundScope)
        var exits = 0
        val file = FakeUpdateFile()
        val scene = ImageComposeScene(600, 500, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme { Column { CompletedDownloadContent(store, file, UpdateHostActions(exitForManualInstall = { exits++ })) } }
        }
        try {
            scene.render()
            click(scene, "稍后安装")
            runCurrent()
            advanceUntilIdle()
            assertEquals(0, exits)
            click(scene, "退出并手动安装")
            runCurrent()
            advanceUntilIdle()
            assertEquals(1, exits)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun missingFileDoesNotExitAndOffersRedownload() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime()
        val store = UpdateStore(runtime, parentScope = backgroundScope)
        var exits = 0
        val file = object : DownloadedFile by FakeUpdateFile() { override suspend fun exists() = false }
        runtime.downloadBlock = { DownloadResult.Completed(file) }
        store.check()
        runCurrent()
        store.download()
        runCurrent()
        assertEquals(1, runtime.downloads)
        val scene = ImageComposeScene(400, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme { Column { CompletedDownloadContent(store, file, UpdateHostActions(exitForManualInstall = { exits++ })) } }
        }
        try {
            scene.render()
            click(scene, "退出并手动安装")
            runCurrent()
            advanceUntilIdle()
            Snapshot.sendApplyNotifications()
            scene.render()
            assertEquals(0, exits)
            assertTrue(nodes(scene).any { node -> node.text().contains("重新下载安装包") })
            runtime.downloadBlock = { DownloadResult.Completed(FakeUpdateFile()) }
            click(scene, "重新下载安装包")
            runCurrent()
            assertEquals(2, runtime.downloads)
            assertEquals(0, runtime.deletes)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun androidPermissionSettingsNeverAutoInstalls() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime()
        val android = object : UpdateRuntime by runtime { override val info = runtime.info.copy(android = true) }
        val store = UpdateStore(android, parentScope = backgroundScope)
        val file = FakeUpdateFile()
        var installs = 0
        var settings = 0
        val actions = UpdateHostActions(
            install = { installs++; if (installs == 1) UpdateInstallResult.PermissionRequired else UpdateInstallResult.Dispatched },
            openInstallSettings = { settings++; true },
        )
        val scene = ImageComposeScene(500, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme { Column { CompletedDownloadContent(store, file, actions) } }
        }
        try {
            scene.render()
            click(scene, "安装更新")
            runCurrent()
            Snapshot.sendApplyNotifications()
            scene.render()
            assertEquals(1, installs)
            click(scene, "前往设置")
            runCurrent()
            assertEquals(1, settings)
            assertEquals(1, installs, "Opening settings cannot automatically retry installation")
            click(scene, "安装更新")
            runCurrent()
            Snapshot.sendApplyNotifications()
            scene.render()
            assertEquals(2, installs)
            assertTrue(nodes(scene).any { it.text().contains("已交给系统安装器") })
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun removingForegroundUiCancelsPendingInstallPreparation() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime()
        val android = object : UpdateRuntime by runtime { override val info = runtime.info.copy(android = true) }
        val store = UpdateStore(android, parentScope = backgroundScope)
        val file = FakeUpdateFile()
        val preparation = CompletableDeferred<Unit>()
        var cancelled = false
        var dispatched = false
        val scene = ImageComposeScene(500, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme { Column {
                CompletedDownloadContent(store, file, UpdateHostActions(install = {
                    try { preparation.await(); dispatched = true; UpdateInstallResult.Dispatched }
                    catch (failure: CancellationException) { cancelled = true; throw failure }
                }))
            } }
        }
        try {
            scene.render()
            click(scene, "安装更新")
            runCurrent()
            scene.setContent { } // Same disposal as foreground/lock gate unmounting UpdateHost.
            scene.render()
            runCurrent()
            preparation.complete(Unit)
            runCurrent()
            assertTrue(cancelled)
            assertEquals(false, dispatched)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun longReleaseNotesRemainScrollableInSmallWindow() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val scene = ImageComposeScene(360, 300, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme { UpdateDialogSurface {
                Text("更新说明\n" + (1..100).joinToString("\n") { "第 $it 项更新：这里是长文本说明。" })
                Text("底部操作仍可通过滚动访问")
            } }
        }
        try {
            scene.render(0L)
            val node = nodes(scene).first { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            val range = node.config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(range.maxValue() > 0f)
            assertEquals(0f, range.value())
            assertTrue(node.config[SemanticsActions.ScrollBy].action?.invoke(0f, 200f) == true)
            // ScrollBy animates; drive virtual Compose frames instead of waiting on wall time.
            repeat(60) { frame ->
                runCurrent()
                scene.render((frame + 1) * 16_666_667L)
            }
            assertTrue(range.value() > 0f)
        } finally {
            scene.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun androidInstallSessionSupportsContinueCancelHideReopenAndAcknowledge() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime()
        val android = object : UpdateRuntime by runtime { override val info = runtime.info.copy(android = true) }
        val store = UpdateStore(android, parentScope = backgroundScope)
        store.check()
        runCurrent()
        store.download()
        runCurrent()

        val session = mutableStateOf<UpdateInstallSessionStatus?>(
            UpdateInstallSessionStatus(sessionId = 42, versionCode = 10L, state = UpdateInstallSessionState.UserActionRequired),
        )
        var continued = 0
        var cancelledId: Int? = null
        val acknowledged = mutableListOf<UpdateInstallSessionStatus>()
        val scene = ImageComposeScene(600, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme {
                UpdateHost(
                    store = store,
                    actions = UpdateHostActions(
                        installSession = session.value,
                        continueInstall = { continued++; UpdateInstallResult.Dispatched },
                        cancelInstall = { id -> cancelledId = id; UpdateInstallResult.Dispatched },
                        acknowledgeInstall = { status ->
                            acknowledged += status
                            session.value = status.copy(acknowledged = true)
                            true
                        },
                    ),
                    foreground = true,
                    presentationAllowed = true,
                )
            }
        }
        fun pump() {
            Snapshot.sendApplyNotifications()
            scene.render()
            runCurrent()
            Snapshot.sendApplyNotifications()
            scene.render()
        }
        try {
            pump()
            click(scene, "继续安装")
            pump()
            assertEquals(1, continued)

            click(scene, "取消安装")
            pump()
            assertEquals(42, cancelledId)

            click(scene, "隐藏")
            pump()
            assertTrue(acknowledged.isEmpty(), "Hiding a pending session must not acknowledge it")
            assertTrue(nodes(scene).any { it.text().contains("查看安装状态") })

            click(scene, "查看安装状态")
            pump()
            assertTrue(nodes(scene).any { it.text().contains("继续安装") })

            session.value = UpdateInstallSessionStatus(sessionId = 42, versionCode = 10L, state = UpdateInstallSessionState.Succeeded)
            pump()
            assertTrue(nodes(scene).any { it.text().contains("更新已安装完成") })

            click(scene, "关闭")
            pump()
            assertEquals(1, acknowledged.size)
            assertEquals(UpdateInstallSessionState.Succeeded, acknowledged.single().state)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun linuxDebInstallSurvivesPolkitFocusLossAndOffersExit() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime(directDesktopInstall = true)
        val installGate = CompletableDeferred<UpdateDirectInstallResult>()
        runtime.installBlock = { installGate.await() }
        val store = UpdateStore(runtime, parentScope = backgroundScope)
        store.check(); runCurrent()
        store.download(); runCurrent()

        val foreground = mutableStateOf(true)
        var exits = 0
        val scene = ImageComposeScene(600, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme {
                UpdateHost(
                    store = store,
                    actions = UpdateHostActions(exitForManualInstall = { exits++ }),
                    foreground = foreground.value,
                    presentationAllowed = true,
                )
            }
        }
        fun pump() {
            Snapshot.sendApplyNotifications()
            scene.render()
            runCurrent()
            Snapshot.sendApplyNotifications()
            scene.render()
        }
        try {
            pump()
            click(scene, "安装更新")
            pump()
            assertTrue(nodes(scene).any { it.text().contains("正在安装更新") })

            // Polkit authentication dialog temporarily takes focus; installation must keep running.
            foreground.value = false
            pump()
            installGate.complete(UpdateDirectInstallResult.Installed("kica", "0.1.7"))
            runCurrent()
            foreground.value = true
            pump()
            assertTrue(nodes(scene).any { it.text().contains("更新已安装") })
            click(scene, "退出应用")
            pump()
            assertEquals(1, exits)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun linuxDebFallbackOpensSavedDownloadsDirectory() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeUpdateRuntime(directDesktopInstall = true)
        runtime.installBlock = {
            UpdateDirectInstallResult.SavedToDownloads(
                "/home/test/Downloads/Kica-0.1.7.deb", "Kica-0.1.7.deb", "当前环境缺少图形提权认证代理，已自动保存到下载目录。",
            )
        }
        val store = UpdateStore(runtime, parentScope = backgroundScope)
        store.check(); runCurrent()
        store.download(); runCurrent()

        val opened = mutableListOf<String>()
        val scene = ImageComposeScene(600, 600, coroutineContext = backgroundScope.coroutineContext) {
            KicaFluentTheme {
                UpdateHost(
                    store = store,
                    actions = UpdateHostActions(openDirectory = { opened += it; true }),
                    foreground = true,
                    presentationAllowed = true,
                )
            }
        }
        fun pump() {
            Snapshot.sendApplyNotifications()
            scene.render()
            runCurrent()
            Snapshot.sendApplyNotifications()
            scene.render()
        }
        try {
            pump()
            click(scene, "安装更新")
            pump()
            assertTrue(nodes(scene).any { it.text().contains("/home/test/Downloads/Kica-0.1.7.deb") })
            click(scene, "打开下载目录")
            pump()
            assertEquals(listOf("/home/test/Downloads"), opened)
        } finally {
            scene.close()
            store.close()
            Dispatchers.resetMain()
        }
    }

    private fun click(scene: ImageComposeScene, label: String) {
        val target = nodes(scene).firstOrNull {
            it.config.getOrNull(SemanticsActions.OnClick) != null && it.text().contains(label)
        } ?: error("Missing button: $label")
        assertTrue(target.config[SemanticsActions.OnClick].action?.invoke() == true)
    }

    private fun SemanticsNode.text(): String =
        (config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + children.map { it.text() }).joinToString(" ")

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun visit(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::visit)
        return scene.semanticsOwners.flatMap { visit(it.rootSemanticsNode) }
    }
}
