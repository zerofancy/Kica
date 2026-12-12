package top.ntutn.kica.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

const val DEFAULT_WINDOW_TITLE = "Kica"

internal fun formatReaderWindowTitle(
    comicTitle: String?,
    chapterTitle: String?,
    appName: String = DEFAULT_WINDOW_TITLE,
): String {
    val comic = comicTitle.normalizeTitlePart()
    val chapter = chapterTitle.normalizeTitlePart()
    return buildList {
        if (comic != null) add(comic)
        if (chapter != null) add(chapter)
        add(appName)
    }.joinToString(" - ")
}

private fun String?.normalizeTitlePart(): String? =
    this?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }

internal class WindowTitleController {
    private var activeOwner: Any? = null
    var title by mutableStateOf(DEFAULT_WINDOW_TITLE)
        private set

    fun set(owner: Any, value: String) {
        if (activeOwner === owner && title == value) return
        activeOwner = owner
        title = value
    }

    fun clear(owner: Any) {
        if (activeOwner === owner) {
            activeOwner = null
            title = DEFAULT_WINDOW_TITLE
        }
    }
}

internal val LocalWindowTitleController = staticCompositionLocalOf<WindowTitleController?> { null }

@Composable
internal fun WindowTitleEffect(title: String) {
    val controller = LocalWindowTitleController.current ?: return
    val owner = remember { Any() }
    DisposableEffect(controller, owner) {
        onDispose { controller.clear(owner) }
    }
    SideEffect {
        controller.set(owner, title)
    }
}
