package top.mccampfire.app.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextField
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.R
import top.mccampfire.app.feature.forum.fieldStyle
import top.mccampfire.app.ui.motion.Pop

/** Recording of the page below the top bar around a field; null away from a glass bar. */
internal val LocalBarGlass = staticCompositionLocalOf<Backdrop?> { null }

private val FieldPadding = 15.dp
private val LabelRise = 8.dp
private const val LabelShrink = 0.28f

/**
 * Text field in the look of the active style. In the Liquid Glass layout it is a soft shape without a frame, and
 * real glass in a top bar.
 *
 * @param placeholder Keeps [label] inside an empty field only, instead of moving it above the text.
 */
@Suppress("DEPRECATION")
@Composable
internal fun InputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    if (!isGlassStyle()) {
        TextField(
            value = value, onValueChange = onValueChange, modifier = modifier, label = label, useLabelAsPlaceholder = placeholder,
            enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines, keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions, visualTransformation = visualTransformation, trailingIcon = trailingIcon,
            leadingIcon = leadingIcon?.let { icon -> { Box(Modifier.padding(start = 10.dp, end = 4.dp)) { icon() } } },
        )
        return
    }
    val source = remember { MutableInteractionSource() }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fieldLabel(label),
        enabled = enabled,
        textStyle = inputStyle(),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = visualTransformation,
        interactionSource = source,
        cursorBrush = SolidColor(ZeroTheme.colors.accent),
        decorationBox = { inner ->
            FieldFrame(label, value.isEmpty(), placeholder, enabled, singleLine, source, leadingIcon, trailingIcon, { onValueChange("") }, inner)
        },
    )
}

/** [InputField] with its text in a [state]. */
@Composable
internal fun InputField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: Boolean = false,
    enabled: Boolean = true,
    inputTransformation: InputTransformation? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    if (!isGlassStyle()) {
        TextField(
            state = state, modifier = modifier, label = label, useLabelAsPlaceholder = placeholder, enabled = enabled,
            inputTransformation = inputTransformation, lineLimits = lineLimits, keyboardOptions = keyboardOptions,
        )
        return
    }
    val source = remember { MutableInteractionSource() }
    val single = lineLimits == TextFieldLineLimits.SingleLine
    BasicTextField(
        state = state,
        modifier = modifier.fieldLabel(label),
        enabled = enabled,
        inputTransformation = inputTransformation,
        textStyle = inputStyle(),
        keyboardOptions = keyboardOptions,
        lineLimits = lineLimits,
        interactionSource = source,
        cursorBrush = SolidColor(ZeroTheme.colors.accent),
        decorator = TextFieldDecorator { inner ->
            FieldFrame(label, state.text.isEmpty(), placeholder, enabled, single, source, null, null, state::clearText, inner)
        },
    )
}

private fun Modifier.fieldLabel(label: String): Modifier = semantics { contentDescription = label }

@Composable
private fun inputStyle(): TextStyle = fieldStyle(16.sp, 22.sp, ZeroTheme.colors.content)

/** Shape, label and buttons around the text of a field. */
@Composable
private fun FieldFrame(
    label: String,
    empty: Boolean,
    placeholder: Boolean,
    enabled: Boolean,
    singleLine: Boolean,
    source: MutableInteractionSource,
    leadingIcon: @Composable (() -> Unit)?,
    trailingIcon: @Composable (() -> Unit)?,
    onClear: () -> Unit,
    inner: @Composable () -> Unit,
) {
    val colors = ZeroTheme.colors
    val still = LocalReducedMotion.current
    val focused by source.collectIsFocusedAsState()
    val shape: Shape = remember(placeholder, singleLine) { if (placeholder && singleLine) Capsule() else RoundedRectangle(18.dp) }
    val focus by animateFloatAsState(if (focused) 1f else 0f, if (still) snap() else tween(180), label = "focus")
    val rise by animateFloatAsState(if (empty || placeholder) 0f else 1f, if (still) snap() else tween(180), label = "label")
    val glass = LocalBarGlass.current
    val surface = if (glass != null) {
        Modifier.glassSurface(glass, shape, glassColors(), LocalLiquidIntensity.current, blurRadius = 6.dp, depth = 8.dp)
    } else {
        Modifier.background(colors.content.copy(alpha = if (ZeroTheme.isDark) 0.12f else 0.055f), shape)
    }
    Row(
        modifier = surface
            .border(1.2.dp, colors.accent.copy(alpha = 0.6f * focus), shape)
            .defaultMinSize(minHeight = 46.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (leadingIcon != null) Box(Modifier.padding(start = 14.dp)) { leadingIcon() }
        val sides = if (placeholder) 12.dp else FieldPadding
        Box(Modifier.weight(1f).padding(start = if (leadingIcon == null) 16.dp else 8.dp, top = sides, end = 12.dp, bottom = sides)) {
            if (empty || !placeholder) Text(
                text = label,
                style = fieldStyle(16.sp, 22.sp, colors.contentMuted),
                color = colors.contentMuted,
                maxLines = if (singleLine) 1 else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    val scale = 1f - LabelShrink * rise
                    scaleX = scale
                    scaleY = scale
                    translationY = -LabelRise.toPx() * rise
                },
            )
            Box(Modifier.offset { IntOffset(0, (LabelRise.toPx() * rise).toInt()) }) { inner() }
        }
        if (trailingIcon != null) trailingIcon() else if (singleLine) Pop(focused && !empty && enabled) { ClearButton(onClear) }
    }
}

@Composable
private fun ClearButton(onClick: () -> Unit) {
    val label = stringResource(R.string.search_clear)
    Box(
        modifier = Modifier
            .padding(end = 5.dp)
            .size(36.dp)
            .clip(CircleShape)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(18.dp).background(ZeroTheme.colors.contentMuted.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_cross), contentDescription = null, tint = ZeroTheme.colors.card, modifier = Modifier.size(11.dp))
        }
    }
}
