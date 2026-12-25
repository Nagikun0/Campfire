package top.mccampfire.app.feature.friends

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.glass.PanelMaterial
import com.zeroui.kit.glass.panelSource
import com.zeroui.kit.glass.rememberPanelBackdrop
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.friends.StickerText
import top.mccampfire.app.friends.Stickers
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.sinking

/** Height of the sticker panel above the navigation bar. */
internal val StickerPanelHeight = 280.dp

private val ButtonHeight = 48.dp
private val ButtonMargin = 12.dp

/** Opacity of the accent color over glass. */
private const val GlassFill = 0.85f
private const val RepeatDelayMillis = 400L
private const val RepeatIntervalMillis = 70L

/** The text with the selection, or the sticker or character before the cursor, removed. */
internal fun TextFieldValue.backspaced(exists: (String) -> Boolean): TextFieldValue {
    if (!selection.collapsed) return TextFieldValue(text.removeRange(selection.min, selection.max), TextRange(selection.min))
    val cursor = selection.start
    if (cursor == 0) return this
    val start = StickerText.deleteStart(text, cursor, exists)
    return TextFieldValue(text.removeRange(start, cursor), TextRange(start))
}

/** Sticker grid that reaches the bottom of the screen, with delete and send buttons over it. */
@Composable
internal fun StickerPanel(
    stickers: Stickers,
    canDelete: Boolean,
    canSend: Boolean,
    onPick: (String) -> Unit,
    onDelete: () -> Unit,
    onSend: () -> Unit,
) {
    val used by stickers.used.collectAsState()
    val shownUsed = remember { used.filter(stickers::exists) }
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val backdrop = rememberPanelBackdrop()
    Box(Modifier.fillMaxWidth().height(StickerPanelHeight + navigation)) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(46.dp),
            modifier = Modifier.fillMaxSize().panelSource(backdrop).background(ZeroTheme.colors.page),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 4.dp,
                bottom = navigation + ButtonHeight + ButtonMargin * 2,
            ),
        ) {
            if (shownUsed.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "used") { PanelTitle(R.string.friends_stickersused) }
                items(shownUsed, key = { "used:$it" }) { StickerCell(it, onPick) }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "all") { PanelTitle(R.string.friends_stickersall) }
            items(stickers.names, key = { it }) { StickerCell(it, onPick) }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = ButtonMargin, bottom = navigation + ButtonMargin)
                .pointerInput(Unit) { detectTapGestures { } },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DeleteButton(backdrop, canDelete, onDelete)
            SendButton(backdrop, canSend, onSend)
        }
    }
}

/** Deletes once on a tap and repeatedly while held. */
@Composable
private fun DeleteButton(backdrop: PanelBackdrop, enabled: Boolean, onDelete: () -> Unit) {
    val delete by rememberUpdatedState(onDelete)
    val interactions = remember { MutableInteractionSource() }
    val colors = ZeroTheme.colors
    FloatingPanel(backdrop, Modifier.frostedShadow(backdrop, ButtonHeight / 2), cornerRadius = ButtonHeight / 2) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .indication(interactions, LocalIndication.current)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    if (enabled) {
                        onClick {
                            delete()
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onPress = { position ->
                            val press = PressInteraction.Press(position)
                            interactions.tryEmit(press)
                            try {
                                coroutineScope {
                                    delete()
                                    val repeat = launch {
                                        delay(RepeatDelayMillis)
                                        while (true) {
                                            delete()
                                            delay(RepeatIntervalMillis)
                                        }
                                    }
                                    tryAwaitRelease()
                                    repeat.cancel()
                                }
                            } finally {
                                interactions.tryEmit(PressInteraction.Release(press))
                            }
                        },
                    )
                }
                .size(76.dp, ButtonHeight),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_backspace),
                contentDescription = stringResource(R.string.friends_stickerdelete),
                tint = animatedColor(if (enabled) colors.content else colors.contentMuted.copy(alpha = 0.5f)).value,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun SendButton(backdrop: PanelBackdrop, enabled: Boolean, onSend: () -> Unit) {
    val colors = ZeroTheme.colors
    val fill = if (backdrop.material == PanelMaterial.Solid) 1f else GlassFill
    FloatingPanel(backdrop, Modifier.frostedShadow(backdrop, ButtonHeight / 2), cornerRadius = ButtonHeight / 2) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(animatedColor(colors.accent.copy(alpha = if (enabled) fill else 0.4f)).value)
                .clickable(enabled = enabled, role = Role.Button, onClick = onSend)
                .height(ButtonHeight)
                .widthIn(min = 76.dp)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.friends_send),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = animatedColor(if (enabled) colors.onAccent else colors.onAccent.copy(alpha = 0.7f)).value,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PanelTitle(label: Int) {
    Text(
        text = stringResource(label),
        fontSize = 13.sp,
        color = ZeroTheme.colors.contentMuted,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun StickerCell(name: String, onPick: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.aspectRatio(1f).sinking(source).clip(RoundedCornerShape(12.dp)).clickable(source, LocalIndication.current) { onPick(name) },
        contentAlignment = Alignment.Center,
    ) {
        StickerImage(name, Modifier.size(34.dp))
    }
}
