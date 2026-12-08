package top.ntutn.kica.ui.modal

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.composefluent.FluentTheme
import io.github.composefluent.background.BackgroundSizing
import io.github.composefluent.background.Layer

/** Registers for the entire window lifetime; keeps native dismissal and caller back handlers intact. */
@Composable
internal fun AppDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    owner: ModalOwner? = LocalModalOwner.current,
    content: @Composable () -> Unit,
) {
    ModalInteraction(owner) {
        Dialog(onDismissRequest = onDismissRequest, properties = properties, content = content)
    }
}

/** Focusable modal menus use the same registry as dialogs, including nested windows. */
@Composable
internal fun AppPopup(
    onDismissRequest: () -> Unit,
    alignment: Alignment = Alignment.TopStart,
    offset: IntOffset = IntOffset.Zero,
    properties: PopupProperties = PopupProperties(focusable = true),
    owner: ModalOwner? = LocalModalOwner.current,
    content: @Composable () -> Unit,
) {
    ModalInteraction(owner) {
        Popup(
            alignment = alignment,
            offset = offset,
            onDismissRequest = onDismissRequest,
            properties = properties,
            content = content,
        )
    }
}

/**
 * Opaque elevated Fluent surface for floating overlays (dialogs, popups, menus, toasts, banners).
 *
 * Uses Fluent's opaque overlay surface color instead of `Card`/`Layer`'s translucent default so
 * floating panels stay legible over busy backgrounds without relying on acrylic/Haze blur.
 */
@Composable
internal fun AppOverlaySurface(
    modifier: Modifier = Modifier,
    shape: Shape = FluentTheme.shapes.overlay,
    backgroundColor: Color = FluentTheme.colors.background.acrylic.default,
    borderColor: Color = FluentTheme.colors.stroke.surface.default,
    content: @Composable () -> Unit,
) {
    Layer(
        modifier = modifier,
        shape = shape,
        color = backgroundColor,
        contentColor = FluentTheme.colors.text.text.primary,
        border = BorderStroke(1.dp, borderColor),
        backgroundSizing = BackgroundSizing.OuterBorderEdge,
        clipContent = true,
        content = content,
    )
}

/** Standard opaque container for modal dialogs presented inside [AppDialog]. */
@Composable
internal fun AppDialogSurface(
    modifier: Modifier = Modifier,
    shape: Shape = FluentTheme.shapes.overlay,
    backgroundColor: Color = FluentTheme.colors.background.acrylic.default,
    borderColor: Color = FluentTheme.colors.stroke.surface.default,
    content: @Composable () -> Unit,
) {
    AppOverlaySurface(
        modifier = modifier,
        shape = shape,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        content = content,
    )
}
