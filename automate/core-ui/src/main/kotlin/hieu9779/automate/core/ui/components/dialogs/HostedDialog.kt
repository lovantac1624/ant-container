package hieu9779.automate.core.ui.components.dialogs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Whether dialogs in this composition must render IN-COMPOSITION
 * (scrim + Surface inside the host's own view hierarchy) instead of as
 * platform windows.
 *
 * The host decides: compositions hosted by a real Activity leave this
 * at its default `false` and get untouched platform dialogs. A host
 * whose context is a WindowContext (e.g. TYPE_APPLICATION_OVERLAY,
 * 2038) MUST provide `true`: a platform Dialog shown from such a
 * context defaults to window type TYPE_APPLICATION (2), and Android
 * 13's WindowManagerImpl throws "Window type mismatch. Window
 * Context's window type is 2038, while LayoutParams' type is set to
 * 2" from Dialog.show() — a FATAL crash of the whole process (seen in
 * the field 2026-12-04 in the AutoMate Studio embedded inside a
 * Virtual Display window). In-composition rendering also keeps the
 * dialog visually inside the host window instead of escaping onto
 * the host display as a separate overlay window.
 *
 * Same reason the execution runtime dialogs use the Box+Surface
 * pattern ("overlay compatibility", see RuntimeDialogs).
 */
val LocalInCompositionDialogs = compositionLocalOf { false }

/**
 * Drop-in replacement for material3 [AlertDialog] with the same
 * parameter surface: delegates to the platform AlertDialog unless
 * [LocalInCompositionDialogs] is set, in which case it renders an
 * AlertDialog-shaped Surface over a scrim inside the composition.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostedAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties()
) {
    if (!LocalInCompositionDialogs.current) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            icon = icon,
            title = title,
            text = text,
            shape = shape,
            containerColor = containerColor,
            iconContentColor = iconContentColor,
            titleContentColor = titleContentColor,
            textContentColor = textContentColor,
            tonalElevation = tonalElevation,
            properties = properties
        )
        return
    }

    if (properties.dismissOnBackPress) {
        BackHandler { onDismissRequest() }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .then(
                if (properties.dismissOnClickOutside) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                }
            )
            .padding(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = modifier
                .widthIn(min = 280.dp, max = 560.dp)
                .heightIn(max = maxHeight)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // Consume clicks on the dialog surface
                ),
            shape = shape,
            color = containerColor,
            tonalElevation = tonalElevation
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 16.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides iconContentColor
                        ) {
                            icon()
                        }
                    }
                }
                if (title != null) {
                    Box(
                        modifier = Modifier
                            .align(
                                if (icon == null) Alignment.Start
                                else Alignment.CenterHorizontally
                            )
                            .padding(bottom = 16.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides titleContentColor,
                            LocalTextStyle provides MaterialTheme.typography.headlineSmall
                        ) {
                            title()
                        }
                    }
                }
                if (text != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides textContentColor,
                            LocalTextStyle provides MaterialTheme.typography.bodyMedium
                        ) {
                            text()
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                ) {
                    if (dismissButton != null) dismissButton()
                    confirmButton()
                }
            }
        }
    }
}

/**
 * Drop-in replacement for [androidx.compose.ui.window.Dialog]: when
 * [LocalInCompositionDialogs] is set, the content renders directly in
 * the composition — centered over a scrim for default-width dialogs,
 * full-size for `usePlatformDefaultWidth = false` dialogs (their
 * content draws its own backdrop, e.g. the template crop editor).
 */
@Composable
fun HostedDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit
) {
    if (!LocalInCompositionDialogs.current) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = properties,
            content = content
        )
        return
    }

    if (properties.dismissOnBackPress) {
        BackHandler { onDismissRequest() }
    }
    if (!properties.usePlatformDefaultWidth) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
        return
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .then(
                if (properties.dismissOnClickOutside) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                }
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {} // Consume clicks on the dialog content
            )
        ) {
            content()
        }
    }
}
