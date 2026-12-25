package top.mccampfire.app.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.navigation.PageTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.nav.core.NavController
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.runtime.NavProgrammaticEasing
import kotlin.math.roundToInt

/** Moves a page in over a picture of the page that it replaces in the back stack. */
class PageSwap internal constructor(
    private val controller: NavController,
    private val scope: CoroutineScope,
    internal val picture: GraphicsLayer,
) {
    internal val progress = Animatable(1f)

    /** True for the frame in which the current page is drawn into [picture]. */
    internal var capturing by mutableStateOf(false)
        private set

    /** True while the new page is on its way in. */
    internal var moving by mutableStateOf(false)
        private set

    /** Puts [route] in the place of the top page, or goes back to it when it is already open. */
    fun replaceTop(route: NavKey) {
        if (capturing || moving) return
        if (route in controller.backStack) {
            while (controller.backStack.lastOrNull() != route) controller.pop()
            return
        }
        val leaving = controller.backStack.lastOrNull()
        scope.launch {
            try {
                capturing = true
                repeat(2) { withFrameNanos { } }
                capturing = false
                if (controller.backStack.lastOrNull() != leaving) return@launch
                progress.snapTo(0f)
                moving = true
                controller.replace(route)
                progress.animateTo(1f, tween(DURATION, easing = NavProgrammaticEasing))
            } finally {
                capturing = false
                moving = false
            }
        }
    }

    private companion object {
        const val DURATION = 500
    }
}

@Composable
fun rememberPageSwap(controller: NavController): PageSwap {
    val scope = rememberCoroutineScope()
    val picture = rememberGraphicsLayer()
    return remember(controller, scope, picture) { PageSwap(controller, scope, picture) }
}

/** Plays the motion of [swap] on the navigation host with the look of [transition]. */
@Composable
fun Modifier.pageSwap(swap: PageSwap, transition: PageTransition): Modifier {
    val reduced = LocalReducedMotion.current
    val fades = transition == PageTransition.SlideFade
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val corner = rememberNavSystemCornerRadius()
    return this
        .drawBehind {
            if (!swap.moving) return@drawBehind
            val covered = swap.progress.value.coerceIn(0f, 1f)
            swap.picture.translationX = if (reduced) 0f else -direction * covered * size.width * (if (fades) 0.06f else 0.25f)
            swap.picture.alpha = if (reduced || fades) 1f else 1f - 0.1f * covered
            drawLayer(swap.picture)
            if (!reduced) drawRect(Color.Black, alpha = 0.5f * covered)
        }
        .graphicsLayer {
            if (!swap.moving) return@graphicsLayer
            val left = (1f - swap.progress.value).coerceIn(0f, 1f)
            if (reduced) {
                alpha = 1f - left
                return@graphicsLayer
            }
            if (fades) alpha = ((1f - left) / 0.7f).coerceIn(0f, 1f)
            translationX = (direction * left * size.width * (if (fades) 0.18f else 1f)).roundToInt().toFloat()
            shape = RoundedCornerShape(corner)
            clip = left > 0f
        }
        .drawWithContent {
            if (swap.capturing) swap.picture.record { this@drawWithContent.drawContent() }
            drawContent()
        }
}
