package com.uruj.storagexray.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role

/**
 * Motion rules shared by every screen, written to be copied into other apps as is.
 *
 * - Animations only run in answer to something: a tap, a list changing, a screen opening, a scan.
 *   Nothing loops while the screen sits still, so an idle screen draws no frames and costs no battery.
 * - When the phone's "Remove animations" setting is on (animator duration scale 0), everything snaps.
 */
object Motion {
    const val FAST = 140
    const val MEDIUM = 240

    /** True when the user turned animations off in Android's settings. */
    fun reducedIn(ctx: Context): Boolean =
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
}

/** Provided once at the root from [Motion.reducedIn]. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** A tween, or a snap when animations are off. */
@Composable
fun <T> motion(ms: Int = Motion.MEDIUM): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current) snap() else tween(ms, easing = FastOutSlowInEasing)

/**
 * A tap target that shows it was pressed: the ripple, plus a slight shrink while the finger is down.
 * The shrink only animates during the press.
 */
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val scale by animateFloatAsState(if (pressed && enabled && !reduce) 0.97f else 1f, tween(Motion.FAST), label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), enabled = enabled, role = role, onClick = onClick)
}

/**
 * A value that loops, for things that are working right now (a scan, a loading list). Call it only
 * while that work runs, so the loop stops with it. With animations off it returns [still].
 */
@Composable
fun loopingFloat(from: Float, to: Float, ms: Int, reverse: Boolean = false, still: Float = to): Float {
    if (LocalReduceMotion.current) return still
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "loop")
    val v by t.animateFloat(from, to, androidx.compose.animation.core.infiniteRepeatable(
        tween(ms, easing = androidx.compose.animation.core.LinearEasing),
        if (reverse) androidx.compose.animation.core.RepeatMode.Reverse else androidx.compose.animation.core.RepeatMode.Restart), label = "v")
    return v
}
