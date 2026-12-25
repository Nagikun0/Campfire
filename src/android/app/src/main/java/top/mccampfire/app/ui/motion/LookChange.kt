package top.mccampfire.app.ui.motion

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.zeroui.kit.motion.rememberSystemAnimationsOff
import com.zeroui.kit.theme.DarkMode
import com.zeroui.kit.theme.MotionMode
import com.zeroui.kit.theme.ThemeSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.hypot

/** Time for the control that was tapped to finish its own movement. */
private const val SettleTime = 220L
private const val SpreadTime = 680
private val SpreadEasing = CubicBezierEasing(0.3f, 0f, 0.12f, 1f)

/** Settings with the brightness that they lead to at the moment. */
private data class Look(val settings: ThemeSettings, val dark: Boolean) {
    /** True when [other] has the same colours and the same kind of components. */
    fun isLike(other: Look): Boolean = key == other.key

    val key: List<Any?>
        get() = with(settings) { listOf(style, dark, dynamicColor, seedColor, palette, colorSpec, pureBlack) }
}

/**
 * Passes [settings] on to [content]. With other colours the new look spreads in a circle from the upper right corner
 * over a picture of the old one.
 */
@Composable
fun LookChange(settings: ThemeSettings, content: @Composable (ThemeSettings) -> Unit) {
    val window = LocalActivity.current?.window
    val systemOff = rememberSystemAnimationsOff()
    val still = settings.motion == MotionMode.Reduced || (settings.motion == MotionMode.System && systemOff)
    val dark = settings.darkMode == DarkMode.Dark || (settings.darkMode == DarkMode.System && isSystemInDarkTheme())
    val wanted = Look(settings, dark)
    var shown by remember { mutableStateOf(wanted) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    val spread = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val running = remember { arrayOfNulls<Job>(1) }

    LaunchedEffect(wanted) {
        if (wanted.isLike(shown)) shown = wanted
    }
    LaunchedEffect(wanted.key) {
        if (wanted.isLike(shown)) return@LaunchedEffect
        val old = if (still || window == null) {
            null
        } else {
            delay(SettleTime)
            window.picture()
        }
        running[0]?.cancel()
        spread.snapTo(0f)
        picture = old
        shown = wanted
        if (old == null) return@LaunchedEffect
        running[0] = scope.launch {
            repeat(2) { withFrameNanos { } }
            spread.animateTo(1f, tween(SpreadTime, easing = SpreadEasing))
            picture = null
        }
    }

    val paint = remember { Paint() }
    Box(
        Modifier.drawWithContent {
            drawContent()
            picture?.let { drawOutside(it, spread.value, paint) }
        },
    ) {
        CompositionLocalProvider(LocalConfiguration provides configurationFor(shown.dark)) {
            content(if (wanted.isLike(shown)) settings else shown.settings)
        }
    }
}

/** The current configuration with the night mode [dark]. */
@Composable
private fun configurationFor(dark: Boolean): Configuration {
    val current = LocalConfiguration.current
    return remember(current, dark) {
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        if (current.uiMode and Configuration.UI_MODE_NIGHT_MASK == night) {
            current
        } else {
            Configuration(current).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night }
        }
    }
}

/** Draws [picture] except for a circle around the upper right corner that covers everything at [share] 1. */
private fun DrawScope.drawOutside(picture: ImageBitmap, share: Float, paint: Paint) {
    val corner = Offset(size.width, 0f)
    val edge = 56.dp.toPx()
    val radius = share * (hypot(size.width, size.height) + edge)
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), paint)
        drawImage(picture)
        if (radius > 0f) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.Black,
                    ((radius - edge) / radius).coerceIn(0f, 0.999f) to Color.Black,
                    1f to Color.Transparent,
                    center = corner,
                    radius = radius,
                ),
                radius = radius,
                center = corner,
                blendMode = BlendMode.DstOut,
            )
        }
        canvas.restore()
    }
}

/** What the window shows now, or null when it cannot be read. */
private suspend fun Window.picture(): ImageBitmap? {
    val view = decorView
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return null
    return suspendCancellableCoroutine { waiting ->
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val done = PixelCopy.OnPixelCopyFinishedListener { result ->
            waiting.resume(if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null)
        }
        runCatching { PixelCopy.request(this, bitmap, done, Handler(Looper.getMainLooper())) }.onFailure { waiting.resume(null) }
    }
}
