package com.example.dosagecalculator

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

object GearMotion {
    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    val PlungerSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 220f
    )

    val VialSpring = spring<Float>(
        dampingRatio = 0.66f,
        stiffness = 160f
    )

    val TactileSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 650f
    )

    fun directionalSlide(direction: Int): ContentTransform {
        val dir = if (direction == 0) 1 else direction
        return (fadeIn(tween(220, easing = EaseOut)) +
            slideInHorizontally(tween(260, easing = EaseOut)) { (it * 0.08f * dir).toInt() }) togetherWith
            (fadeOut(tween(150, easing = EaseOut)) +
                slideOutHorizontally(tween(170, easing = EaseOut)) { (-it * 0.06f * dir).toInt() })
    }
}

/**
 * Pure GPU-layer tactile scale-on-press (0.97) with subtle haptic confirmation.
 * Never alters layout bounds or shifts sibling views.
 */
fun Modifier.tactilePress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    haptic: Boolean = true
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = GearMotion.TactileSpring,
        label = "tactileScale"
    )
    if (haptic) {
        val feedback = LocalHapticFeedback.current
        LaunchedEffect(pressed) {
            if (pressed) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
