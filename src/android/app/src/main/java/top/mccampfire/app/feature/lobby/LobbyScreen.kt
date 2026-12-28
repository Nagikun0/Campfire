package top.mccampfire.app.feature.lobby

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeroui.kit.components.ManagedBottomSheet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.PullToRefresh
import com.zeroui.kit.components.Scaffold
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TopAppBar
import com.zeroui.kit.components.rememberPullRefreshState
import com.zeroui.kit.components.rememberTopBarScrollBehavior
import com.zeroui.kit.glass.BlurredTopBar
import com.zeroui.kit.glass.rememberTopBarBackdrop
import com.zeroui.kit.glass.topBarBlurSource
import com.zeroui.kit.glass.topBarColor
import com.zeroui.kit.motion.delayedFadeIn
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.mccampfire.app.CampfireApp
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.LoadFailed
import top.mccampfire.app.feature.main.MainTab
import top.mccampfire.app.feature.main.ScrollToTopEffect
import top.mccampfire.app.navigation.AppRoute
import top.mccampfire.app.ui.glass.FollowList
import top.mccampfire.app.ui.glass.GlassPage
import top.mccampfire.app.ui.glass.GlassTopBar
import top.mccampfire.app.ui.glass.PlainEmpty
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.PlainRow
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.isPlainStyle
import top.mccampfire.app.ui.glass.rememberGlassScroll
import top.mccampfire.app.ui.glass.showsLargeTitle
import top.mccampfire.app.ui.motion.Arrivals
import top.mccampfire.app.ui.motion.FadingText
import top.mccampfire.app.ui.motion.LocalPageVisible
import top.mccampfire.app.ui.motion.RevealBanner
import top.mccampfire.app.ui.motion.RollingText
import top.mccampfire.app.ui.motion.arriving
import top.mccampfire.app.ui.motion.fadingIn
import top.mccampfire.app.ui.motion.movingRow
import top.mccampfire.core.lobby.BedrockVersion
import top.mccampfire.core.lobby.LobbyError
import top.mccampfire.core.lobby.LobbyRoom

/** Margins of a banner between plain rows. */
private val PlainNote = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/** Space between the cards of the list. */
private val CardGap = 10.dp

/** Rooms listed by other players; the list stays current while the page is [active]. */
@Composable
fun LobbyScreen(
    bottomPadding: Dp,
    active: Boolean,
    onNavigate: (AppRoute) -> Unit,
    switcher: @Composable () -> Unit,
    bodyModifier: Modifier = Modifier,
) {
    val repository = (LocalContext.current.applicationContext as CampfireApp).container.lobby
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var managing by remember { mutableStateOf(false) }
    if (managing) ManagedBottomSheet(onDismiss = { managing = false }, title = stringResource(R.string.lobby_blocked_hosts)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(bottom = 18.dp)) {
            items(state.hidden.keys.toList(), key = { it }) { creator ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(state.hidden.getValue(creator), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.lobby_unblock_rooms), Modifier.clickable {
                        if (state.hidden.size == 1) managing = false
                        repository.setHidden(creator, null)
                    }.padding(12.dp), color = ZeroTheme.colors.accent)
                }
            }
        }
    }
    val scrollBehavior = rememberTopBarScrollBehavior()
    val backdrop = rememberTopBarBackdrop()
    val pullState = rememberPullRefreshState()
    val listState = rememberLazyListState()
    val arrivals = remember(listState) { Arrivals(listState, first = state.list?.rooms.orEmpty().map { it.id }) }
    val scrollToTop: suspend () -> Unit = {
        scrollBehavior.expand()
        listState.animateScrollToItem(0)
    }
    ScrollToTopEffect(MainTab.Home, scrollToTop)

    LaunchedEffect(Unit) { repository.refresh(quiet = repository.state.value.list != null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, lifecycle) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { repository.watch() }
    }

    val glass = isGlassStyle()
    val plain = isPlainStyle()
    val body: @Composable (PaddingValues) -> Unit = { padding ->
        PullToRefresh(
            modifier = if (glass) Modifier else Modifier.topBarBlurSource(backdrop),
            isRefreshing = state.loading && state.list != null,
            onRefresh = { scope.launch { repository.refresh(force = true) } },
            state = pullState,
            contentPadding = padding,
            topBarScroll = scrollBehavior.takeUnless { glass },
            refreshTexts = listOf(
                stringResource(R.string.pull_to_refresh),
                stringResource(R.string.release_to_refresh),
                stringResource(R.string.refreshing),
                stringResource(R.string.refresh_success),
            ),
        ) {
            LazyColumn(
                modifier = bodyModifier
                    .fillMaxSize()
                    .padding(horizontal = if (plain) 0.dp else 12.dp),
                state = listState,
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 6.dp,
                    bottom = padding.calculateBottomPadding() + bottomPadding + 10.dp,
                ),
            ) {
                val list = state.list
                if (state.hidden.isNotEmpty()) item(key = "hidden") {
                    Text(stringResource(R.string.lobby_blocked_hosts) + " (" + state.hidden.size + ")",
                        Modifier.clickable { managing = true }.padding(12.dp), color = ZeroTheme.colors.accent)
                }
                item(key = "notice") {
                    RevealBanner(list?.notice?.takeIf { it.isNotBlank() }, Modifier.padding(if (plain) PlainNote else PaddingValues(bottom = CardGap)), danger = false)
                }
                when {
                    list == null && state.loading -> item(key = "loading") { Centered(movingRow().delayedFadeIn()) { if (LocalPageVisible.current) LoadingIndicator() } }
                    list == null && state.error != null -> item(key = "error") {
                        val code = if (state.error == LobbyError.Network) "network" else ""
                        LoadFailed(code, movingRow().fadingIn(true), listErrorText(state.error)) { scope.launch { repository.refresh(force = true) } }
                    }
                    list != null && !list.enabled -> item(key = "closed") { Message(stringResource(R.string.lobby_closed), plain, movingRow().fadingIn(true)) }
                    list != null && list.rooms.isEmpty() -> item(key = "empty") { Message(stringResource(R.string.lobby_empty), plain, movingRow().fadingIn(true)) }
                    list != null -> lobbyRooms(list.rooms, plain, arrivals, onNavigate)
                }
            }
        }
    }

    if (glass) {
        val scroll = rememberGlassScroll()
        FollowList(scroll, listState, snaps = showsLargeTitle())
        GlassPage(
            scroll = scroll,
            plain = plain,
            bar = { layer ->
                GlassTopBar(
                    title = stringResource(R.string.lobby_title),
                    scroll = scroll,
                    backdrop = layer,
                    plain = plain,
                    large = showsLargeTitle(),
                    bottom = switcher,
                    onTap = { scope.launch { scrollToTop() } },
                )
            },
            content = body,
        )
        return
    }

    Scaffold(
        topBar = {
            BlurredTopBar(backdrop, scrollBehavior) {
                TopAppBar(
                    title = stringResource(R.string.lobby_title),
                    color = topBarColor(backdrop),
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    bottomContent = switcher,
                    onTap = { scope.launch { scrollToTop() } },
                )
            }
        },
        content = body,
    )
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Message(text: String, plain: Boolean, modifier: Modifier) {
    if (plain) PlainEmpty(R.drawable.ic_tab_lobby, text, modifier) else AccentBanner(text = text, modifier = modifier.fillMaxWidth())
}

internal fun LazyListScope.lobbyRooms(
    rooms: List<LobbyRoom>,
    plain: Boolean,
    arrivals: Arrivals,
    onNavigate: (AppRoute) -> Unit,
) {
    items(rooms, key = { it.id }) { room ->
        val open = { onNavigate(AppRoute.LobbyRoom(room.id)) }
        val place = movingRow().arriving(arrivals, room.id)
        if (plain) {
            PlainRow(place, separated = room !== rooms.last(), lineStart = PlainMargin + 64.dp, onClick = open) {
                Column(Modifier.padding(horizontal = PlainMargin, vertical = 13.dp)) { LobbyRoomContent(room) }
            }
        } else {
            LobbyRoomCard(room = room, onClick = open, modifier = place.padding(bottom = CardGap))
        }
    }
}

/** One room of the lobby list. */
@Composable
private fun LobbyRoomCard(room: LobbyRoom, onClick: () -> Unit, modifier: Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
        pressFeedbackType = PressFeedback.Sink,
        showIndication = true,
        onClick = onClick,
    ) { LobbyRoomContent(room) }
}

@Composable
private fun LobbyRoomContent(room: LobbyRoom) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoomIcon(room, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOf(room.host, room.map).filter { it.isNotBlank() }.joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            RoomBadges(room)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            RollingText(playersText(room), alignment = Alignment.CenterEnd) { Text(text = it, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            FadingText(ageText(room.createdAtMillis), alignment = Alignment.CenterEnd) { Text(text = it, fontSize = 12.sp, color = ZeroTheme.colors.contentMuted) }
        }
    }
}

/** The listed version of a room; Bedrock Edition versions carry the name of the edition. */
@Composable
internal fun versionText(room: LobbyRoom): String {
    val bedrock = BedrockVersion.of(room.version) ?: return room.version
    return if (bedrock.isEmpty()) stringResource(R.string.link_edition_bedrock) else stringResource(R.string.link_bedrock_version, bedrock)
}

/** Version, tags and flags of a room. */
@Composable
internal fun RoomBadges(room: LobbyRoom) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (room.version.isNotBlank()) Badge(versionText(room))
        room.tags.mapNotNull { tagName(it) }.forEach { Badge(it, accent = false) }
        if (room.locked) Badge(stringResource(R.string.lobby_locked), accent = false)
        if (room.voice) Badge(stringResource(R.string.lobby_voice), accent = false)
    }
}

/** Decoded pictures of rooms by their text form. */
private object RoomIcons {
    private val images = LruCache<String, ImageBitmap>(80)

    fun ready(text: String): ImageBitmap? = if (text.isEmpty()) DefaultRoomIcon else images.get(text)

    suspend fun load(text: String): ImageBitmap = ready(text) ?: withContext(Dispatchers.Default) {
        runCatching {
            val bytes = Base64.decode(text, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: DefaultRoomIcon
    }.also { images.put(text, it) }
}

@Composable
internal fun RoomIcon(room: LobbyRoom, size: Dp) {
    val shape = RoundedCornerShape(size / 4)
    val first = remember { RoomIcons.ready(room.icon) }
    val picture by produceState(first, room.icon) { value = RoomIcons.load(room.icon) }
    Box(Modifier.size(size).clip(shape).background(ZeroTheme.colors.content.copy(alpha = if (picture == null) 0.06f else 0f))) {
        picture?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().fadingIn(first == null),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.None,
            )
        }
    }
}

/** A 16 by 16 grass block, shown for rooms without a picture. */
private val DefaultRoomIcon: ImageBitmap by lazy {
    val n = 16
    val grass = intArrayOf(0xFF5EA332.toInt(), 0xFF6BB33A.toInt(), 0xFF52922A.toInt(), 0xFF78C045.toInt())
    val dirt = intArrayOf(0xFF866043.toInt(), 0xFF966C4B.toInt(), 0xFF735238.toInt(), 0xFF7D593D.toInt())
    val pixels = IntArray(n * n)
    for (y in 0 until n) {
        for (x in 0 until n) {
            val edge = 3 + if (iconHash(x, 99) % 3 == 0) 2 else if (iconHash(x, 98) % 2 == 0) 1 else 0
            val palette = if (y < edge) grass else dirt
            pixels[y * n + x] = palette[iconHash(x, y) % palette.size]
        }
    }
    Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** A fixed scatter of small numbers. */
private fun iconHash(x: Int, y: Int): Int {
    var h = (x * 73856093).toUInt() xor (y * 19349663).toUInt()
    h = h xor (h shr 13)
    h *= 0x5bd1e995u
    h = h xor (h shr 15)
    return (h % 1000u).toInt()
}

@Composable
internal fun playersText(room: LobbyRoom): String =
    if (room.maxPlayers > 0) stringResource(R.string.lobby_players, room.players, room.maxPlayers) else room.players.toString()

@Composable
internal fun ageText(createdAtMillis: Long): String {
    val minutes = ((System.currentTimeMillis() - createdAtMillis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.lobby_just_now)
        minutes < 60 -> stringResource(R.string.lobby_minutes_ago, minutes.toInt())
        else -> stringResource(R.string.lobby_hours_ago, (minutes / 60).toInt())
    }
}

/** Name of a tag in the current language, or null for a tag this version does not know. */
@Composable
internal fun tagName(id: String): String? = when (id) {
    "survival" -> stringResource(R.string.lobby_tag_survival)
    "creative" -> stringResource(R.string.lobby_tag_creative)
    "building" -> stringResource(R.string.lobby_tag_building)
    "redstone" -> stringResource(R.string.lobby_tag_redstone)
    "minigame" -> stringResource(R.string.lobby_tag_minigame)
    "modded" -> stringResource(R.string.lobby_tag_modded)
    "adventure" -> stringResource(R.string.lobby_tag_adventure)
    "pvp" -> stringResource(R.string.lobby_tag_pvp)
    "casual" -> stringResource(R.string.lobby_tag_casual)
    else -> null
}

/** Message for a room list that could not be loaded. */
internal fun listErrorText(error: LobbyError?): Int = when (error) {
    LobbyError.Closed -> R.string.lobby_closed
    LobbyError.Network -> R.string.lobby_error
    LobbyError.TooMany -> R.string.lobby_rate_limited
    LobbyError.DailyQuota -> R.string.service_daily_quota
    else -> R.string.lobby_unavailable
}
