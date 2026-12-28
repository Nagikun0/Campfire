package top.mccampfire.app.feature.friends

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.FloatingPanel
import com.zeroui.kit.glass.PanelBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.friends.ChatMessage
import top.mccampfire.app.friends.Person
import top.mccampfire.app.friends.Reaction
import top.mccampfire.app.friends.Stickers
import top.mccampfire.app.ui.motion.RevealChips
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.change
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.app.ui.motion.poppingIn
import top.mccampfire.app.ui.motion.sinking

/** Reaction added by a double tap. */
internal const val DefaultReaction = "赞"

/** Reactions offered first. */
private val QuickReactions = listOf(DefaultReaction, "比心", "爱心", "笑哭", "震惊", "流泪")
private val CellSize = 44.dp
private val PickerWidth = 324.dp
private val PanelGap = 8.dp
private val EdgeGap = 12.dp

/** A message with its place on the screen, chosen by a long press. */
internal class MessageTarget(val message: ChatMessage, val bounds: Rect)

/** The reactions below a message; a tap adds or removes the own one. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReactionRow(reactions: List<Reaction>, myId: String, mine: Boolean, onReact: (String) -> Unit, onMenu: () -> Unit) {
    val colors = ZeroTheme.colors
    FlowRow(
        modifier = Modifier.widthIn(max = 280.dp).padding(top = 4.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        RevealChips(reactions, keyOf = { it.name }) { reaction ->
            val own = myId in reaction.users
            Row(
                modifier = Modifier
                    .padding(start = if (mine) 5.dp else 0.dp, end = if (mine) 0.dp else 5.dp)
                    .popping(own)
                    .clip(CircleShape)
                    .background(animatedColor(if (own) colors.accent.copy(alpha = 0.18f) else colors.content.copy(alpha = 0.07f)).value)
                    .combinedClickable(role = Role.Button, onLongClick = onMenu) { onReact(reaction.name) }
                    .padding(start = 7.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StickerImage(reaction.name, Modifier.size(20.dp))
                Spacer(Modifier.width(5.dp))
                val ink by animatedColor(if (own) colors.accent else colors.contentMuted)
                RollingText(reaction.users.size.toString()) { Text(text = it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ink) }
            }
        }
    }
}

/** Covers the chat and shows the reactions and actions of one message next to it. */
@Composable
internal fun MessageMenu(
    target: MessageTarget,
    backdrop: PanelBackdrop,
    stickers: Stickers,
    myId: String,
    canReact: Boolean,
    personOf: (String) -> Person?,
    onReact: (String) -> Unit,
    onCopy: (() -> Unit)?,
    onReply: (() -> Unit)?,
    onReport: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val still = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    var leaving by remember { mutableStateOf(false) }
    val veil = remember { Animatable(0f) }
    val grown = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { veil.animateTo(1f, tween(180)) }
        grown.animateTo(1f, spring(0.72f, 420f))
    }
    fun leave() {
        if (leaving) return
        leaving = true
        scope.launch {
            if (!still) launch { grown.animateTo(0f, tween(150, easing = FastOutLinearInEasing)) }
            veil.animateTo(0f, tween(150))
            dismiss()
        }
    }
    BackHandler { leave() }

    val message = target.message
    val own = message.reactions.firstOrNull { myId in it.users }?.name
    val choose: (String) -> Unit = { name ->
        if (!leaving) onReact(name)
        leave()
    }
    val density = LocalDensity.current
    val top = WindowInsets.systemBars.getTop(density)
    val bottom = WindowInsets.systemBars.union(WindowInsets.ime).getBottom(density)
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .drawBehind {
                val round = CornerRadius(18.dp.toPx())
                val tail = if (message.isRoom) round else CornerRadius(4.dp.toPx())
                val shape = RoundRect(
                    rect = target.bounds.translate(-origin),
                    topLeft = if (message.mine) round else tail,
                    topRight = if (message.mine) tail else round,
                    bottomRight = round,
                    bottomLeft = round,
                )
                val hole = Path().apply { addRoundRect(shape) }
                clipPath(hole, ClipOp.Difference) { drawRect(Color.Black, alpha = 0.3f * veil.value) }
            }
            .pointerInput(Unit) { detectTapGestures { leave() } },
    ) {
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                    if (canReact) ReactionPicker(backdrop, stickers, own, expanded, onExpand = { expanded = true }, onPick = choose)
                }
                Box(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                    Reveal(!expanded) {
                        MessageActions(backdrop, message.reactions, personOf, onReport = onReport?.let { report -> { report(); leave() } }, onReply = onReply?.let { reply -> { reply(); leave() } }, onCopy = onCopy?.let { copy -> { copy(); leave() } })
                    }
                }
            },
        ) { (picker, actions), constraints ->
            val edge = EdgeGap.roundToPx()
            val gap = PanelGap.roundToPx()
            val loose = Constraints(maxWidth = constraints.maxWidth - edge * 2, maxHeight = constraints.maxHeight)
            val above = picker.measure(loose)
            val below = actions.measure(loose)
            val bounds = target.bounds.translate(-origin)
            val first = top + edge
            val last = constraints.maxHeight - bottom - edge
            val aboveGap = if (above.height > 0) gap else 0
            val belowGap = if (below.height > 0) gap else 0
            // Without room below the message, the actions go above the reactions.
            val stacked = bounds.top.toInt() - aboveGap - above.height - belowGap - below.height
            val fitsBelow = bounds.bottom.toInt() + belowGap + below.height <= last
            val aboveY: Int
            val belowY: Int
            if (!fitsBelow && stacked >= first) {
                belowY = stacked
                aboveY = stacked + below.height + belowGap
            } else {
                val aboveLimit = (last - above.height - below.height - belowGap).coerceAtLeast(first)
                aboveY = (bounds.top.toInt() - aboveGap - above.height).coerceIn(first, aboveLimit)
                val belowFirst = aboveY + above.height + belowGap
                belowY = (bounds.bottom.toInt() + belowGap).coerceIn(belowFirst, (last - below.height).coerceAtLeast(belowFirst))
            }
            fun x(width: Int): Int {
                val wanted = if (message.mine) bounds.right.toInt() - width else bounds.left.toInt()
                return wanted.coerceIn(edge, (constraints.maxWidth - edge - width).coerceAtLeast(edge))
            }
            fun Placeable.PlacementScope.grow(panel: Placeable, y: Int) {
                val left = x(panel.width)
                val from = TransformOrigin(
                    pivotFractionX = if (panel.width == 0) 0.5f else ((bounds.center.x - left) / panel.width).coerceIn(0f, 1f),
                    pivotFractionY = if (y < bounds.top) 1f else 0f,
                )
                panel.placeWithLayer(left, y) {
                    val scale = 0.4f + 0.6f * grown.value
                    scaleX = scale
                    scaleY = scale
                    alpha = veil.value
                    transformOrigin = from
                }
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                grow(above, aboveY)
                grow(below, belowY)
            }
        }
    }
}

/** The first reactions in one line, or every sticker once [expanded]. */
@Composable
private fun ReactionPicker(
    backdrop: PanelBackdrop,
    stickers: Stickers,
    own: String?,
    expanded: Boolean,
    onExpand: () -> Unit,
    onPick: (String) -> Unit,
) {
    val radius = 26.dp
    val veil = Modifier.clip(RoundedCornerShape(radius)).background(ZeroTheme.colors.card.copy(alpha = 0.6f))
    val transform = change(ZeroMotion::fadeThrough)
    FloatingPanel(backdrop, Modifier.frostedShadow(backdrop, radius), cornerRadius = radius) {
        AnimatedContent(expanded, veil, transitionSpec = { transform }, contentAlignment = Alignment.BottomStart, label = "picker") { all ->
            if (all) {
                val names = remember(stickers) { (stickers.used.value.filter(stickers::exists) + stickers.names).distinct() }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(CellSize),
                    modifier = Modifier.width(PickerWidth).height(280.dp),
                    contentPadding = PaddingValues(10.dp),
                ) {
                    items(names, key = { it }) { name -> ReactionCell(name, name == own, Modifier.aspectRatio(1f), onPick) }
                }
            } else {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val offered = QuickReactions.filter(stickers::exists)
                    (if (own == null || own in offered) offered else offered.dropLast(1) + own).forEachIndexed { index, name ->
                        ReactionCell(name, name == own, Modifier.size(CellSize).poppingIn(40L + index * 24L), onPick)
                    }
                    Box(
                        modifier = Modifier.size(CellSize).clip(CircleShape).clickable(role = Role.Button, onClick = onExpand),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_down),
                            contentDescription = stringResource(R.string.friends_more),
                            tint = ZeroTheme.colors.contentMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionCell(name: String, selected: Boolean, modifier: Modifier, onPick: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .sinking(source)
            .clip(CircleShape)
            .background(if (selected) ZeroTheme.colors.accent.copy(alpha = 0.2f) else Color.Transparent)
            .clickable(source, LocalIndication.current, role = Role.Button) { onPick(name) },
        contentAlignment = Alignment.Center,
    ) {
        StickerImage(name, Modifier.size(32.dp))
    }
}

/** Copying, and who reacted with what. */
@Composable
private fun MessageActions(backdrop: PanelBackdrop, reactions: List<Reaction>, personOf: (String) -> Person?, onCopy: (() -> Unit)?, onReply: (() -> Unit)?, onReport: (() -> Unit)?) {
    val rows = reactions.flatMap { reaction -> reaction.users.map { personOf(it) to reaction.name } }
    if (onReport == null && onReply == null && onCopy == null && rows.isEmpty()) return
    FloatingPanel(backdrop, Modifier.frostedShadow(backdrop, 18.dp), cornerRadius = 18.dp) {
        Column(
            Modifier.clip(RoundedCornerShape(18.dp)).background(ZeroTheme.colors.card.copy(alpha = 0.6f)).width(200.dp),
        ) {
            if (onReply != null) {
                Text(
                    text = stringResource(R.string.social_reply), fontSize = 16.sp, color = ZeroTheme.colors.content,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onReply).padding(horizontal = 18.dp, vertical = 14.dp),
                )
                if (onCopy != null || rows.isNotEmpty()) Box(Modifier.fillMaxWidth().height(0.5.dp).background(ZeroTheme.colors.content.copy(alpha = 0.12f)))
            }
            if (onCopy != null) {
                Text(
                    text = stringResource(R.string.friends_copy),
                    fontSize = 16.sp,
                    color = ZeroTheme.colors.content,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onCopy).padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
            if (onReport != null) {
                Text(
                    text = stringResource(R.string.groups_message_report), fontSize = 16.sp, color = ZeroTheme.colors.content,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onReport).padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
            if (onCopy != null && rows.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(ZeroTheme.colors.content.copy(alpha = 0.12f)))
            }
            if (rows.isNotEmpty()) {
                LazyColumn(Modifier.heightIn(max = 190.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(rows) { (person, name) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PersonAvatar(person ?: Person("", ""), 26.dp)
                            Text(
                                text = person?.nickname ?: stringResource(R.string.groups_formermember),
                                fontSize = 14.sp,
                                color = ZeroTheme.colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            )
                            StickerImage(name, Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}
