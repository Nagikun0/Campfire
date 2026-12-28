package top.mccampfire.app.feature.search

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.ZeroTheme
import top.mccampfire.app.ui.motion.LocalPageVisible

/** Shared sweep position of the skeleton shimmer, from -1 to 2. */
private val LocalShimmer = compositionLocalOf<State<Float>?> { null }

/** Provides one shimmer sweep to every [skeleton] block inside [content]. */
@Composable
internal fun SkeletonScope(content: @Composable () -> Unit) {
    val still = LocalReducedMotion.current || !LocalPageVisible.current
    val sweep = if (still) {
        remember { mutableFloatStateOf(0.5f) }
    } else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(
            initialValue = -1f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(tween(ShimmerMillis, easing = LinearEasing), RepeatMode.Restart),
            label = "skeletonSweep",
        )
    }
    CompositionLocalProvider(LocalShimmer provides sweep, content = content)
}

/** Placeholder block with a moving highlight. */
@Composable
internal fun Modifier.skeleton(shape: Shape = RoundedCornerShape(8.dp)): Modifier {
    val base = ZeroTheme.colors.content.copy(alpha = if (ZeroTheme.isDark) 0.08f else 0.06f)
    val shine = ZeroTheme.colors.content.copy(alpha = if (ZeroTheme.isDark) 0.14f else 0.11f)
    val sweep = LocalShimmer.current
    return this
        .clip(shape)
        .background(base)
        .drawWithCache {
            onDrawBehind {
                val position = sweep?.value ?: return@onDrawBehind
                val span = size.width.coerceAtLeast(1f)
                val center = span * position
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, shine, Color.Transparent),
                        start = Offset(center - span * 0.6f, 0f),
                        end = Offset(center + span * 0.6f, size.height),
                    ),
                )
            }
        }
}

/** Placeholder for title-only rows. */
@Composable
internal fun TitleListSkeleton(count: Int = 6) {
    SkeletonScope {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ZeroTheme.colors.card)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(count) {
                Box(Modifier.padding(vertical = 15.dp).fillMaxWidth(0.8f).height(14.dp).skeleton())
            }
        }
    }
}

private const val ShimmerMillis = 1_300
