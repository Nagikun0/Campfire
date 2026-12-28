package top.mccampfire.app.feature.settings

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogWindowProvider
import com.zeroui.kit.components.Button
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.ui.glass.InputField
import top.mccampfire.app.ui.glass.LocalSheetGlass
import top.mccampfire.app.ui.glass.PageSheet
import top.mccampfire.app.ui.motion.FadeOver
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Marks a window that shows a password as secure and restores the window flag on leaving. */
@Composable
internal fun ProtectAccountWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val activity = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
        val window = (view.parent as? DialogWindowProvider)?.window ?: activity?.window
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val apply = window != null && (window.attributes.flags and flag) == 0
        if (apply) window.addFlags(flag)
        onDispose { if (apply) window.clearFlags(flag) }
    }
}

@Composable
internal fun AccountWindow(
    show: Boolean,
    title: String,
    allowDismiss: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    content: @Composable () -> Unit,
) {
    PageSheet(show, title, allowDismiss, onDismissRequest, onDismissFinished) {
        ProtectAccountWindow()
        content()
    }
}

@Composable
internal fun AccountInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    InputField(
        value = value, onValueChange = onValueChange, label = label, modifier = modifier, placeholder = true, enabled = enabled,
        singleLine = singleLine, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        visualTransformation = visualTransformation, trailingIcon = trailingIcon,
    )
}

/** Button of the account panels; text and enabled changes fade, a change of digits alone shows at once. */
@Composable
internal fun AccountButton(text: String, modifier: Modifier, enabled: Boolean, primary: Boolean, onClick: () -> Unit) {
    FadeOver(text to enabled, modifier, keyOf = { (label, usable) -> label.filterNot(Char::isDigit) to usable }) { (label, usable) ->
        ButtonFace(label, Modifier, usable, primary, onClick)
    }
}

@Composable
private fun ButtonFace(text: String, modifier: Modifier, enabled: Boolean, primary: Boolean, onClick: () -> Unit) {
    val ink = ZeroTheme.colors.accent
    val fill = ink.copy(alpha = 0.12f)
    if (!LocalSheetGlass.current) {
        if (primary) {
            Button(onClick, modifier, enabled, variant = ButtonVariant.Primary) { Text(text) }
        } else {
            TextButton(text, onClick, modifier, enabled, containerColor = fill, contentColor = ink)
        }
        return
    }
    LiquidCapsuleButton(
        onClick = onClick, modifier = modifier, enabled = enabled, primary = primary,
        containerColor = if (primary) Color.Unspecified else fill,
        contentColor = if (primary) Color.Unspecified else ink,
        minWidth = ButtonDefaults.MinWidth,
        minHeight = ButtonDefaults.MinHeight,
        insideMargin = ButtonDefaults.InsideMargin,
    ) {
        if (primary) MiuixText(text)
        else MiuixText(text, style = MiuixTheme.textStyles.button, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
