package top.mccampfire.app.feature.forum

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.mccampfire.app.R
import top.mccampfire.app.feature.friends.appContainer
import top.mccampfire.app.feature.friends.observe
import top.mccampfire.app.friends.ForumPhoto
import top.mccampfire.app.friends.ForumPost
import top.mccampfire.app.friends.FriendsStage
import top.mccampfire.app.ui.motion.fadingIn
import top.mccampfire.core.ServiceHttp

@Composable
internal fun rememberPhotoPicker(onPick: (Uri) -> Unit): () -> Unit {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(onPick) }
    return { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}

/** 移除编码器生成的 JPEG 应用段和注释，保留图像编码数据。 */
internal fun stripPhotoMetadata(data: ByteArray): ByteArray {
    fun byte(i: Int) = data[i].toInt() and 255
    require(data.size >= 4 && byte(0) == 255 && byte(1) == 216)
    val output = ByteArrayOutputStream(data.size)
    output.write(data, 0, 2)
    var start = 2
    while (start <= data.size - 4) {
        require(byte(start) == 255)
        val marker = byte(start + 1)
        val length = (byte(start + 2) shl 8) + byte(start + 3)
        val end = start + 2 + length
        require(length >= 2 && end <= data.size)
        if (marker == 0xda) {
            output.write(data, start, data.size - start)
            return output.toByteArray()
        }
        if (marker !in 0xe0..0xef && marker != 0xfe) output.write(data, start, end - start)
        start = end
    }
    throw IllegalArgumentException("JPEG")
}

internal fun preparePhoto(context: Context, uri: Uri): Pair<String, String> {
    fun input() = requireNotNull(context.contentResolver.openInputStream(uri))
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    input().use { BitmapFactory.decodeStream(it, null, opts) }
    val side = maxOf(opts.outWidth, opts.outHeight)
    require(side in 1..65535)
    opts.inJustDecodeBounds = false
    if (android.os.Build.VERSION.SDK_INT >= 26) {
        opts.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
    }
    while (side / opts.inSampleSize > 2400) opts.inSampleSize = opts.inSampleSize * 2
    val direction = runCatching { input().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
    val raw = input().use { requireNotNull(BitmapFactory.decodeStream(it, null, opts)) }
    val correction = Matrix().apply {
        postRotate(when (direction) { 3, 4 -> 180f; 5, 6 -> 90f; 7, 8 -> -90f; else -> 0f })
        if (direction in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
    }
    val photo = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, correction, true)
    if (raw !== photo) raw.recycle()
    fun encode(longest: Int, bytes: Int): String {
        var scale = minOf(1.0, longest.toDouble() / maxOf(photo.width, photo.height))
        val out = ByteArrayOutputStream()
        while (true) {
            val image = Bitmap.createScaledBitmap(photo, maxOf(1, (photo.width * scale).toInt()), maxOf(1, (photo.height * scale).toInt()), true)
            try {
                for (quality in 88 downTo 48 step 10) {
                    out.reset()
                    check(image.compress(Bitmap.CompressFormat.JPEG, quality, out))
                    if (out.size() <= bytes) return Base64.encodeToString(stripPhotoMetadata(out.toByteArray()), Base64.NO_WRAP)
                }
            } finally { if (photo !== image) image.recycle() }
            scale *= 0.75
        }
    }
    return try { encode(1600, 409600) to encode(320, 49152) } finally { photo.recycle() }
}

private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

@Composable
private fun Picture(id: String, modifier: Modifier, full: Boolean = false, ready: (Int) -> Unit = {}) {
    val friends = appContainer().friends
    val me by friends.observe { it.myId }
    val key = "$me/$id/$full"
    var failed by remember(key) { mutableStateOf(false) }
    val known = remember(key) { cache.get(key) }
    var image by remember(key) { mutableStateOf(known) }
    val online by friends.observe { it.stage == FriendsStage.Online }
    LaunchedEffect(key, online) {
        if (image != null) return@LaunchedEffect
        failed = false
        val host = ServiceHttp.photoCacheHost
        suspend fun read(viaCache: Boolean) = friends.request("forum.photoRead", "photo" to id, "thumb" to !full, "cache" to viaCache)
        var response = read(host != null)
        val cached = if (host != null && response.has("ticket")) withContext(Dispatchers.IO) {
            ServiceHttp.cachedPhoto(host, id, !full, response.getString("ticket"))
        } else null
        if (cached == null && response.has("ticket")) response = read(false)
        if (response.has("state")) ready(response.optInt("state"))
        val data = response.optString("data")
        image = withContext(Dispatchers.Default) {
            if (cached == null && data.isBlank()) null else runCatching {
                val bytes = cached ?: Base64.decode(data, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { it.prepareToDraw() }
            }.getOrNull()
        }
        if (image == null) failed = true else image?.let { cache.put(key, it) }
    }
    val ground = if (image == null && !full) Modifier.background(ZeroTheme.colors.content.copy(alpha = 0.06f)) else Modifier
    Box(modifier.then(ground), contentAlignment = Alignment.Center) {
        image?.let {
            Image(remember(it) { it.asImageBitmap() }, stringResource(R.string.social_pictures), Modifier.fillMaxSize().fadingIn(known == null), contentScale = if (full) ContentScale.Fit else ContentScale.Crop)
        }
        if (failed && image == null) Text(stringResource(R.string.social_photo_failed), color = if (full) Color.White else ZeroTheme.colors.contentMuted)
    }
}

@Composable
private fun BoxScope.ReviewedPhoto(id: String, initial: Int) {
    val friends = appContainer().friends
    val me by friends.observe { it.myId }
    val online by friends.observe { it.stage == FriendsStage.Online }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(me, id, initial) { mutableIntStateOf(initial) }
    Picture(id, Modifier.fillMaxSize()) { if (state == 1 && it in 0..2) state = it }
    LaunchedEffect(me, id, online, lifecycle, state) {
        if (!online || state != 1) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            for (seconds in listOf(2L, 3L, 5L, 8L, 12L, 20L, 30L)) {
                delay(seconds * 1000)
                val reply = friends.request("forum.photoRead", "photo" to id, "thumb" to true, "statusOnly" to true)
                if (reply.optString("error") == "photo_gone") break
                val next = reply.optInt("state", -1)
                if (next == 0 || next == 2) {
                    state = next
                    break
                }
            }
        }
    }
    AnimatedVisibility(state != 0, Modifier.align(Alignment.BottomStart), enter = fadeIn(), exit = fadeOut()) {
        Badge(stringResource(if (state == 2) R.string.social_rejected else R.string.social_review))
    }
}

@Composable
internal fun DraftPhotos(ids: List<String>, enabled: Boolean, remove: (String) -> Unit) {
    if (ids.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ids.forEach { id ->
            Box(Modifier.size(72.dp).clip(AttachmentShape)) {
                ReviewedPhoto(id, 1)
                IconButton(onClick = { if (enabled) remove(id) }, modifier = Modifier.align(Alignment.TopEnd).size(32.dp)) {
                    Icon(painterResource(R.drawable.ic_cross), stringResource(R.string.social_remove_photo), Modifier.size(18.dp), tint = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun PhotoStrip(post: ForumPost, plain: Boolean) {
    if (post.photos.isEmpty()) return
    Row(if (plain) Modifier.padding(start = 8.dp) else Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        post.photos.take(if (plain) 1 else 3).forEach {
            Picture(it.id, Modifier.size(if (plain) 56.dp else 72.dp).clip(AttachmentShape))
        }
    }
}

@Composable
internal fun PostPhotos(post: ForumPost) {
    val photos = post.photos
    if (photos.isEmpty()) return
    val friends = appContainer().friends
    val me by friends.observe { it.myId }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var viewing by remember(post.id) { mutableIntStateOf(-1) }
    var report by remember(post.id) { mutableStateOf<String?>(null) }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        photos.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEachIndexed { index, photo ->
                    val size = if (photos.size == 1) Modifier.fillMaxWidth().heightIn(max = 240.dp).aspectRatio(1.6f) else Modifier.weight(1f).aspectRatio(1f)
                    Box(size.clip(AttachmentShape).combinedClickable(
                        onClick = { viewing = row * 2 + index },
                        onLongClickLabel = stringResource(R.string.social_report_photo),
                        onLongClick = if (post.author?.id != me) ({ report = photo.id }) else null,
                    )) {
                        ReviewedPhoto(photo.id, photo.state)
                    }
                }
                if (photos.size > 1 && pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (viewing in photos.indices) Dialog(onDismissRequest = { viewing = -1 }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val pager = rememberPagerState(viewing) { photos.size }
            HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                Picture(photos[index].id, Modifier.fillMaxSize(), full = true)
            }
            IconButton(onClick = { viewing = -1 }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) {
                Icon(painterResource(R.drawable.ic_cross), stringResource(R.string.close), Modifier.size(24.dp), tint = Color.White)
            }
        }
    }
    report?.let { id ->
        ManagedBottomSheet(onDismiss = { report = null }) {
            ArrowPreference(title = stringResource(R.string.social_report_photo), onClick = {
                report = null
                scope.launch {
                    val error = friends.request("forum.photoReport", "photo" to id).optString("error")
                    Toast.makeText(context, if (error.isEmpty()) R.string.groups_reported else forumError(error), Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
}
