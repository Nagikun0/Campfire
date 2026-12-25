package top.mccampfire.app.feature.settings

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.zeroui.kit.components.Button
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.HighRefreshRateEffect
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.components.WindowBottomSheet
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.ui.motion.FadeOver
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.LocalContentColor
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

private class AccountBackdrop(val layer: LiquidBackdrop) {
    var active by mutableStateOf(false)
}

private val LocalAccountBackdrop = staticCompositionLocalOf<AccountBackdrop?> { null }
private val LocalAccountGlass = staticCompositionLocalOf { false }

/** Draws the bottom panel above the page and captures the page behind it while open. */
@Composable
internal fun AccountOverlayHost(content: @Composable () -> Unit) {
    val layer = rememberLiquidBackdrop()
    val source = remember(layer) { layer?.let(::AccountBackdrop) }
    Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0)) {
        CompositionLocalProvider(LocalAccountBackdrop provides source) {
            Box(Modifier.fillMaxSize().liquidSource(source?.takeIf { it.active }?.layer)) { content() }
        }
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
    val source = LocalAccountBackdrop.current
    if (source == null) {
        WindowBottomSheet(
            show = show, title = title, allowDismiss = allowDismiss,
            onDismissRequest = onDismissRequest, onDismissFinished = onDismissFinished,
            content = { ProtectAccountWindow(); content() },
        )
        return
    }
    DisposableEffect(source) {
        source.active = true
        onDispose { source.active = false }
    }
    val locals = currentCompositionLocalContext
    val radius = BottomSheetDefaults.cornerRadius
    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
    val tint = ZeroTheme.colors.page.copy(alpha = 0.66f)
    OverlayBottomSheet(
        show = show,
        title = title,
        modifier = Modifier.imePadding().liquidGlass(
            backdrop = source.layer,
            shape = { shape },
            tint = tint,
            blurRadius = 20.dp,
            intensity = LocalLiquidIntensity.current,
        ),
        backgroundColor = Color.Transparent,
        defaultWindowInsetsPadding = false,
        allowDismiss = allowDismiss,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
    ) {
        ProtectAccountWindow()
        val color = LocalContentColor.current
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(LocalContentColor provides color, LocalAccountGlass provides true) {
                HighRefreshRateEffect()
                content()
            }
        }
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
    if (!LocalAccountGlass.current) {
        TextField(value, onValueChange, modifier = modifier, label = label, useLabelAsPlaceholder = true,
            singleLine = singleLine, enabled = enabled, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            visualTransformation = visualTransformation, trailingIcon = trailingIcon)
        return
    }
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    MiuixTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        useLabelAsPlaceholder = true,
        singleLine = singleLine,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        trailingIcon = trailingIcon,
        modifier = modifier,
        colors = TextFieldDefaults.textFieldColors(
            backgroundColor = scheme.onBackground.copy(alpha = if (dark) 26f / 255f else 24f / 255f),
            labelColor = scheme.onBackground.copy(alpha = if (dark) 0.5f else 0.45f),
        ),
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
    if (!LocalAccountGlass.current) {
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
