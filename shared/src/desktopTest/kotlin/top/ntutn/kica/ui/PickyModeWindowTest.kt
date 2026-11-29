package top.ntutn.kica.ui

import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposeWindow
import java.awt.Robot
import java.awt.event.KeyEvent
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import top.ntutn.kica.data.InMemoryLibraryRepository
import top.ntutn.kica.ui.screen.PickyModeDialog
import top.ntutn.kica.ui.store.LocalTagActions
import top.ntutn.kica.ui.store.TagActionStore
import top.ntutn.kica.ui.theme.KicaFluentTheme
import kotlin.test.Test
import kotlin.test.assertEquals

class PickyModeWindowTest {
    @Test
    fun escapeDismissesPickyDialogBeforeTheUnderlyingPage() {
        assumeTrue(System.getenv("KICA_TAG_WINDOW_TEST") == "1")
        val library = InMemoryLibraryRepository()
        runBlocking { library.updatePickyMode { it.copy(pickyModeEnabled = true, allowedTags = setOf("Alpha")) } }
        val closed = AtomicInteger()
        val backs = AtomicInteger()
        val openDialog = java.util.concurrent.atomic.AtomicReference<() -> Unit>()
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                setSize(720, 720)
                setContent {
                    val actions = remember { TagActionStore(library) }
                    DisposableEffect(actions) { onDispose { actions.onDestroy() } }
                    var open by remember { mutableStateOf(false) }
                    SideEffect { openDialog.set { open = true } }
                    KicaFluentTheme {
                        CompositionLocalProvider(LocalTagActions provides actions) {
                            PlatformBackHandler(true) { backs.incrementAndGet() }
                            if (open) PickyModeDialog(library) { open = false; closed.incrementAndGet() }
                        }
                    }
                }
                isVisible = true
                toFront()
                requestFocus()
            }
        }
        val robot = Robot().apply { autoDelay = 80 }
        val repaint = javax.swing.Timer(30) { window.repaint() }
        SwingUtilities.invokeAndWait { repaint.start() }
        fun escape() {
            val active = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            assumeTrue("The test window must own keyboard focus", generateSequence(active) { it.owner }.any { it === window })
            robot.keyPress(KeyEvent.VK_ESCAPE)
            robot.keyRelease(KeyEvent.VK_ESCAPE)
            robot.delay(400)
            SwingUtilities.invokeAndWait { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
            robot.delay(400)
        }
        try {
            robot.delay(1200)
            SwingUtilities.invokeAndWait { openDialog.get().invoke(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
            robot.delay(1200)
            escape()
            assertEquals(1, closed.get(), "backs=${backs.get()}, focused=${window.isFocused}, owned=" +
                window.ownedWindows.joinToString { "${it.javaClass.simpleName}:${it.isVisible}:${it.isFocused}:${it.size}" })
            assertEquals(0, backs.get())
            escape()
            assertEquals(1, backs.get())
        } finally {
            SwingUtilities.invokeAndWait { repaint.stop(); window.dispose() }
        }
    }
}
