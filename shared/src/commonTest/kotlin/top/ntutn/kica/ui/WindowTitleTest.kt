package top.ntutn.kica.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowTitleTest {
    @Test
    fun formatReaderWindowTitleIncludesAvailablePartsInOrder() {
        assertEquals("作品名 - 第一话 - Kica", formatReaderWindowTitle("作品名", "第一话"))
        assertEquals("作品名 - Kica", formatReaderWindowTitle("作品名", null))
        assertEquals("作品名 - Kica", formatReaderWindowTitle("作品名", "   "))
        assertEquals("第一话 - Kica", formatReaderWindowTitle(null, "第一话"))
        assertEquals("第一话 - Kica", formatReaderWindowTitle(" \n ", "第一话"))
        assertEquals("Kica", formatReaderWindowTitle(null, null))
        assertEquals("Kica", formatReaderWindowTitle("", "\t"))
    }

    @Test
    fun formatReaderWindowTitleNormalizesWhitespaceAndNewlines() {
        assertEquals(
            "Hello World - Chapter 1 Extra - Kica",
            formatReaderWindowTitle("  Hello\r\n  World  ", "Chapter\t1\nExtra "),
        )
    }

    @Test
    fun windowTitleControllerIgnoresStaleOwnerClear() {
        val controller = WindowTitleController()
        val first = Any()
        val second = Any()
        assertEquals(DEFAULT_WINDOW_TITLE, controller.title)

        controller.set(first, "作品A - 第1话 - Kica")
        assertEquals("作品A - 第1话 - Kica", controller.title)

        controller.set(second, "作品B - 第2话 - Kica")
        assertEquals("作品B - 第2话 - Kica", controller.title)

        controller.clear(first)
        assertEquals("作品B - 第2话 - Kica", controller.title)

        controller.clear(second)
        assertEquals(DEFAULT_WINDOW_TITLE, controller.title)
    }
}
