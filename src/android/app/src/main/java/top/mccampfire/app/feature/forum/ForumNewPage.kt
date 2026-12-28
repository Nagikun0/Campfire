package top.mccampfire.app.feature.forum

import androidx.activity.compose.BackHandler
import com.zeroui.kit.components.ConfirmDialog
import kotlinx.coroutines.flow.update
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.zeroui.kit.components.AccentBanner
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.ReadableContentWidth
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.LocalPageBackground
import com.zeroui.kit.glass.panelSource
import com.zeroui.kit.glass.rememberPanelBackdrop
import com.zeroui.kit.motion.Reveal
import com.zeroui.kit.motion.rememberLastNonNull
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.mccampfire.app.R
import top.mccampfire.app.core.vector
import top.mccampfire.app.feature.friends.GroupAvatar
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.friends.BlockedWords
import top.mccampfire.app.friends.writable
import top.mccampfire.app.friends.isForumStaff
import top.mccampfire.app.friends.ForumFeed
import top.mccampfire.app.friends.ForumDraft
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.friends.Group
import top.mccampfire.app.friends.RichText
import top.mccampfire.app.friends.limited
import top.mccampfire.app.ui.glass.BarAction
import top.mccampfire.app.ui.glass.PageFrame
import top.mccampfire.app.ui.glass.PlainMargin
import top.mccampfire.app.ui.glass.glassColors
import top.mccampfire.app.ui.glass.isGlassStyle
import top.mccampfire.app.ui.glass.plainSeparator
import top.mccampfire.app.ui.glass.rememberPageBackdrop
import top.mccampfire.app.ui.motion.Swap
import top.mccampfire.app.ui.motion.animatedColor
import top.mccampfire.app.ui.motion.popping
import top.mccampfire.app.ui.motion.sinking
import top.mccampfire.app.ui.wavyUnderline
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok

/** Share of a length limit from which the number of characters is shown. */
private const val CountedShare = 0.8f

/** Characters a title shows as a space. */
private val LineBreaks = Regex("[\\n\\r\\t]")

/** Time until the page has moved in and the title takes the cursor. */
private const val OpenMillis = 420L

/** Post editor for a local draft or an in-memory revision. */
@Composable
fun ForumNewPage(id: String, onBack: () -> Unit, onDone: (Long) -> Unit, editing: Long? = null) {
    val forum = appContainer().forum
    val revision = remember(editing) { forum.revision?.takeIf { it.post.id == editing } }
    if (editing != null && revision == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val opened by (revision?.content ?: forum.draft).collectAsStateWithLifecycle()
    val draft = opened.takeIf { it.id == id } ?: ForumDraft(id = id)
    fun change(transform: (ForumDraft) -> ForumDraft) {
        if (revision == null) forum.edit(transform) else revision.content.update(transform)
    }
    val drafts by forum.drafts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val keptText = stringResource(R.string.forum_draft_saved)
    val ui by appContainer().friends.state.collectAsStateWithLifecycle()
    val boards by forum.boards.collectAsStateWithLifecycle()
    val choices = boards.writable(ui.isForumStaff)
    val permitted = revision != null || choices.any { it.key == draft.board }
    var choosingBoard by remember { mutableStateOf(false) }
    if (choosingBoard) BoardPicker(choices, draft.board, false, onDismiss = { choosingBoard = false }) { key ->
        change { it.copy(board = key) }
    }
    val groups = ui.attachable
    val chosen = groups.firstOrNull { it.id == draft.group } ?: revision?.post?.group?.takeIf { it.id == draft.group }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val editor = remember { RichEditorState() }
    val title = remember { FocusRequester() }
    val glass = isGlassStyle()
    val pictured = LocalPageBackground.current != null
    val base = if (pictured || !glass) ZeroTheme.colors.page else glassColors().plain
    val layer = rememberPageBackdrop(base)
    val panel = rememberPanelBackdrop()
    var dockHeight by remember { mutableIntStateOf(0) }
    var attaching by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    var showPhoto by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(showPhoto, draft.photos) {
        if (showPhoto != null && showPhoto == draft.photos.lastOrNull()) {
            androidx.compose.runtime.withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
            showPhoto = null
        }
    }
    val photosEnabled by forum.photosEnabled.collectAsStateWithLifecycle()
    val busy = publishing || uploading || opened.id != id
    var error by remember { mutableStateOf<String?>(null) }
    val appFriends = appContainer().friends
    val pick = rememberPhotoPicker { uri ->
        if (draft.photos.size >= 4) { error = "photo_limit"; return@rememberPhotoPicker }
        uploading = true
        error = null
        scope.launch {
            try {
                val data = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { preparePhoto(context, uri) }
                val response = appFriends.request("forum.photoUpload", "full" to data.first, "thumb" to data.second)
                error = response.optString("error").ifEmpty { null }
                if (error == null && forum.draft.value.id == id) {
                    val photo = response.getString("photo")
                    change { it.copy(photos = it.photos + photo) }
                    showPhoto = photo
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = "photo_invalid"
            } finally { uploading = false }
        }
    }
    var blocked by remember(id) { mutableStateOf(emptyList<String>()) }
    val marked = remember(blocked, draft.title, draft.body.text) { BlockedWords.find(draft.title + "\n" + draft.body.text, blocked) }

    val modified = revision != null && draft != revision.original
    var discarding by remember { mutableStateOf(false) }
    fun leave() {
        if (publishing) return
        if (modified) discarding = true else onBack()
    }
    BackHandler(enabled = revision != null && !attaching) { leave() }
    if (discarding) ConfirmDialog(
        title = stringResource(R.string.forum_discard),
        message = stringResource(R.string.forum_discard_note),
        confirmText = stringResource(R.string.forum_discard),
        onDismiss = { discarding = false },
        onConfirm = { discarding = false; onBack() },
    )

    fun publish() {
        if (busy || revision != null && !modified) return
        if (ui.stage != FriendsStage.Online) {
            error = "network"
            return
        }
        draft.problem?.let {
            error = it
            return
        }
        publishing = true
        error = null
        blocked = emptyList()
        focus.clearFocus()
        scope.launch {
            val sent = if (revision == null) forum.publish() else forum.saveRevision(revision)
            publishing = false
            error = sent.error
            blocked = sent.blocked
            if (sent.error == null) {
                if (sent.held) Toast.makeText(context, R.string.forum_held_post, Toast.LENGTH_SHORT).show()
                onDone(sent.id)
            }
        }
    }

    fun write(body: RichText) {
        error = null
        change { it.copy(body = body) }
    }

    LaunchedEffect(id, drafts == null) { if (revision == null) forum.openDraft(id) }
    DisposableEffect(id) {
        onDispose {
            if (activity?.isChangingConfigurations != true) {
                if (revision == null) forum.closeDraft(id) { Toast.makeText(context, keptText, Toast.LENGTH_SHORT).show() }
                else if (forum.revision === revision) forum.revision = null
            }
        }
    }
    LaunchedEffect(ui.stage) { if (ui.stage == FriendsStage.SignedOut || ui.stage == FriendsStage.Banned) onBack() }

    LaunchedEffect(Unit) {
        delay(OpenMillis)
        if (draft.title.isEmpty()) title.requestFocus()
    }

    PageFrame(
        title = stringResource(if (revision == null) R.string.forum_new else R.string.forum_edit),
        onBack = ::leave,
        closes = true,
        plain = !pictured,
        actions = { BarAction(stringResource(if (revision == null) R.string.forum_publish else R.string.account_save), onClick = ::publish, ready = permitted && draft.problem == null && (revision == null || modified), busy = publishing) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
            val space = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (glass) Modifier.layerBackdrop(layer) else Modifier.panelSource(panel))
                    .background(base)
                    .verticalScroll(scroll)
                    .padding(top = padding.calculateTopPadding(), bottom = with(LocalDensity.current) { dockHeight.toDp() }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = ReadableContentWidth).fillMaxWidth()) {
                    val present = if (marked.isNotEmpty()) "text_marked" else error ?: if (!permitted) "board_denied" else null
                    val problem = rememberLastNonNull(present)
                    Reveal(present != null) { AccentBanner(problem?.let { stringResource(forumError(it)) }.orEmpty(), ForumBlock.fillMaxWidth(), danger = true) }
                    val grid = choices.size > 6
                    val keys = when {
                        revision != null -> listOf(draft.board)
                        grid -> listOf(if (permitted) draft.board else ForumFeed.All)
                        else -> choices.map { it.key }
                    }
                    if (keys.isNotEmpty()) BoardChips(keys, draft.board, enabled = !busy && revision == null) { board ->
                        if (grid) {
                            focus.clearFocus()
                            choosingBoard = true
                        } else change { it.copy(board = board) }
                    }
                    TitleField(
                        text = draft.title,
                        marked = remember(marked) { BlockedWords.within(marked, 0, draft.title.length) },
                        focus = title,
                        enabled = !busy,
                        onChange = { text ->
                            error = null
                            change { it.copy(title = text.replace(LineBreaks, " ").limited(ForumPost.TitleLimit)) }
                        },
                        onNext = { editor.focus.requestFocus() },
                    )
                    val attached = rememberLastNonNull(chosen)
                    Reveal(chosen != null) {
                        Swap(attached?.id, Modifier.padding(start = PlainMargin, end = PlainMargin, bottom = 14.dp)) { id ->
                            attached?.takeIf { it.id == id }?.let { group ->
                                GroupCard(group, 40.dp) { DetachButton(enabled = !busy) { change { it.copy(group = "") } } }
                            }
                        }
                    }
                    Spacer(Modifier.fillMaxWidth().height(1.dp).plainSeparator())
                    RichEditor(
                        state = editor,
                        body = draft.body,
                        limit = ForumPost.BodyLimit,
                        enabled = !busy,
                        hint = stringResource(R.string.forum_bodyhint),
                        covered = dockHeight,
                        onChange = ::write,
                        marked = remember(marked) { BlockedWords.within(marked, draft.title.length + 1, draft.body.text.length) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PlainMargin, vertical = 16.dp)
                            .heightIn(min = maxOf(160.dp, space - 340.dp - if (draft.photos.isEmpty()) 0.dp else 96.dp)),
                    )
                    DraftPhotos(draft.photos, !busy) { photo -> change { it.copy(photos = it.photos - photo) } }
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { dockHeight = it.height }
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RichDock(
                    panel = panel,
                    page = if (glass) layer else null,
                    state = editor,
                    body = draft.body,
                    enabled = !busy,
                    attached = chosen != null,
                    canAddPhoto = revision == null,
                    onPhoto = {
                        when {
                            ui.stage != FriendsStage.Online -> error = "network"
                            photosEnabled == false -> error = "photo_closed"
                            draft.photos.size >= 4 -> error = "photo_limit"
                            else -> { focus.clearFocus(); pick() }
                        }
                    },
                    onAttach = if (groups.isEmpty()) {
                        null
                    } else {
                        {
                            error = null
                            focus.clearFocus()
                            attaching = true
                        }
                    },
                    onChange = ::write,
                )
            }
        }
    }

    if (attaching) {
        GroupSheet(groups, chosen, onDismiss = { attaching = false }) { group -> change { it.copy(group = group?.id.orEmpty()) } }
    }
}

/** Capsules with the boards; the chosen one is filled with its color. */
@Composable
private fun BoardChips(keys: List<String>, board: String, enabled: Boolean, onSelect: (String) -> Unit) {
    val colors = ZeroTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PlainMargin, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        keys.forEach { entry ->
            val chosen = entry == board
            val tone = boardColor(entry)
            val fill by animatedColor(if (chosen) tone.copy(alpha = 0.16f) else colors.content.copy(alpha = 0.05f))
            val ink by animatedColor(if (chosen) colors.content else colors.contentMuted)
            val source = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .sinking(source, 0.94f)
                    .clip(CircleShape)
                    .background(fill)
                    .clickable(source, null, enabled = enabled, role = Role.RadioButton) { onSelect(entry) }
                    .semantics { selected = chosen }
                    .height(36.dp)
                    .padding(start = 12.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BoardIcon(entry, 17.dp, tone, Modifier.popping(chosen))
                Spacer(Modifier.width(6.dp))
                Text(text = if (entry.isEmpty()) stringResource(R.string.forum_boards) else boardName(entry, compact = true), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
            }
        }
    }
}

/** Large field for the title without a frame; it grows with its text. */
@Composable
private fun TitleField(text: String, marked: List<IntRange>, focus: FocusRequester, enabled: Boolean, onChange: (String) -> Unit, onNext: () -> Unit) {
    val colors = ZeroTheme.colors
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = PlainMargin, top = 10.dp, end = PlainMargin, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
        BasicTextField(
            value = text,
            onValueChange = onChange,
            enabled = enabled,
            textStyle = fieldStyle(25.sp, 34.sp, colors.content, FontWeight.Bold),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { onNext() }),
            maxLines = 4,
            onTextLayout = { layout = it },
            modifier = Modifier.weight(1f).focusRequester(focus),
            decorationBox = { inner ->
                Box(Modifier.wavyUnderline(marked) { layout }) {
                    if (text.isEmpty()) {
                        BasicText(stringResource(R.string.forum_titlehint), style = fieldStyle(25.sp, 34.sp, colors.contentMuted.copy(alpha = 0.55f), FontWeight.Bold))
                    }
                    inner()
                }
            },
        )
        CountHint(text.length, ForumPost.TitleLimit, Modifier.padding(start = 10.dp, bottom = 7.dp))
    }
}

/** Number of characters once a text gets close to its limit. */
@Composable
internal fun CountHint(length: Int, limit: Int, modifier: Modifier = Modifier) {
    val colors = ZeroTheme.colors
    val color by animatedColor(if (length >= limit) colors.danger else colors.contentMuted)
    Swap(length >= limit * CountedShare, modifier) { shown ->
        if (shown) Text(text = "$length / $limit", fontSize = 12.sp, color = color, maxLines = 1)
    }
}

/** Button that takes the group off the post. */
@Composable
private fun DetachButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_cross), contentDescription = stringResource(R.string.forum_group_none), tint = ZeroTheme.colors.contentMuted, modifier = Modifier.size(18.dp))
    }
}

/** Sheet to choose the group of the post. */
@Composable
private fun GroupSheet(groups: List<Group>, chosen: Group?, onDismiss: () -> Unit, onChoose: (Group?) -> Unit) {
    ManagedBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.forum_group)) {
        Column(Modifier.navigationBarsPadding().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            (listOf<Group?>(null) + groups).forEach { group ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) {
                            close {
                                onChoose(group)
                                onDismiss()
                            }
                        }
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (group != null) {
                        GroupAvatar(group.id, group.avatarTag, 40.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = group?.let { "${it.name} (${it.size})" } ?: stringResource(R.string.forum_group_none),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = ZeroTheme.colors.content,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (group?.id == chosen?.id) {
                        Icon(MiuixIcons.Symbol.Ok.vector(), contentDescription = null, tint = ZeroTheme.colors.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}
