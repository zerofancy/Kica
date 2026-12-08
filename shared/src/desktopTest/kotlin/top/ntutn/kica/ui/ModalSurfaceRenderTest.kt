package top.ntutn.kica.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import org.jetbrains.skia.Bitmap
import top.ntutn.kica.model.ThemePreference
import top.ntutn.kica.ui.modal.AppDialogSurface
import top.ntutn.kica.ui.modal.AppOverlaySurface
import top.ntutn.kica.ui.theme.KicaFluentTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class ModalSurfaceRenderTest {
    @Test
    fun dialogAndOverlaySurfacesOpaqueOverBrightBackdropInBothThemes() {
        for (preference in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) {
            assertSurfaceBlocksBackdrop(preference, useDialogSurface = true)
            assertSurfaceBlocksBackdrop(preference, useDialogSurface = false)
        }
    }

    private fun assertSurfaceBlocksBackdrop(
        preference: ThemePreference,
        useDialogSurface: Boolean,
    ) {
        var expectedColor: Color? = null
        val image = renderComposeScene(200, 200) {
            KicaFluentTheme(preference = preference) {
                expectedColor = FluentTheme.colors.background.acrylic.default
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Magenta),
                    contentAlignment = Alignment.Center,
                ) {
                    if (useDialogSurface) {
                        AppDialogSurface(Modifier.size(120.dp)) {
                            Box(Modifier.fillMaxSize())
                        }
                    } else {
                        AppOverlaySurface(Modifier.size(120.dp)) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        try {
            val bitmap = Bitmap.makeFromImage(image)
            try {
                val expected = requireNotNull(expectedColor)
                assertEquals(1f, expected.alpha, "Overlay surface color must be opaque")
                val centerArgb = bitmap.getColor(100, 100)
                val backdropArgb = bitmap.getColor(10, 10)
                assertEquals(Color.Magenta.toArgb(), backdropArgb, "Backdrop sanity check")
                assertEquals(
                    expected.toArgb(),
                    centerArgb,
                    "Surface in $preference (dialog=$useDialogSurface) must not bleed through backdrop",
                )
            } finally {
                bitmap.close()
            }
        } finally {
            image.close()
        }
    }
}
