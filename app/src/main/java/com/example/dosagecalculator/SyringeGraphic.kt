package com.example.dosagecalculator

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosagecalculator.ui.theme.LocalGearColors
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SyringeSegment(val volumeMl: Double, val color: Color)

/**
 * Scaled clinical syringe with spring-animated liquid/plunger fill, wet/dry adaptive tick marks,
 * glass shading, ribbed rubber stopper, and an animated nearest-mark pointer above the barrel.
 */
@Composable
fun SyringeGraphic(
    syringe: SyringeOption,
    segments: List<SyringeSegment>,
    modifier: Modifier = Modifier,
    markMl: Double? = null,
    compact: Boolean = false
) {
    val gear = LocalGearColors.current
    val measurer = rememberTextMeasurer()
    val onSurface = MaterialTheme.colorScheme.onSurface
    val mutedText = MaterialTheme.colorScheme.onSurfaceVariant
    val overflow = MaterialTheme.colorScheme.error
    val labelStyle = TextStyle(
        color = mutedText,
        fontSize = if (compact) 9.sp else 10.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )

    val totalMl = segments.sumOf { it.volumeMl }
    val isOver = totalMl > syringe.capacityMl + EPSILON
    val description = "Syringe filled to ${formatVolume(totalMl, syringe)} of ${syringe.label}" +
        if (isOver) ", over capacity" else ""

    // Spring-animate total fill fraction & nearest-mark position for smooth GPU-driven plunger motion.
    val targetFillRatio = (min(totalMl, syringe.capacityMl) / syringe.capacityMl).toFloat().coerceIn(0f, 1f)
    val animatedFillRatio by animateFloatAsState(
        targetValue = targetFillRatio,
        animationSpec = GearMotion.PlungerSpring,
        label = "syringeFill"
    )
    val targetMarkRatio = if (markMl != null) {
        (min(markMl, syringe.capacityMl) / syringe.capacityMl).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedMarkRatio by animateFloatAsState(
        targetValue = targetMarkRatio,
        animationSpec = GearMotion.PlungerSpring,
        label = "syringeMark"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(if (compact) 46.dp else 56.dp)
            .semantics { contentDescription = description }
    ) {
        val w = size.width
        val needleEnd = 16.dp.toPx()
        val barrelStart = 26.dp.toPx()
        val plungerArea = 28.dp.toPx()
        val barrelEnd = max(barrelStart + 40f, w - plungerArea)
        val barrelWidth = barrelEnd - barrelStart
        val top = if (compact) 11.dp.toPx() else 13.dp.toPx()
        val h = if (compact) 17.dp.toPx() else 22.dp.toPx()
        val mid = top + h / 2f
        val corner = 5.dp.toPx()
        val strokePx = 1.25.dp.toPx()
        val edgeColor = if (isOver) overflow else gear.glassEdge
        val pxPerMl = barrelWidth / syringe.capacityMl.toFloat()

        // Scale each segment proportionally to the animated total fill so plunger & segments stay locked.
        val fillPx = animatedFillRatio * barrelWidth
        val fillX = barrelStart + fillPx
        val stopperWidth = 7.dp.toPx()
        val stopperX = min(fillX, barrelEnd - stopperWidth)

        val rodBrush = Brush.verticalGradient(
            colors = listOf(gear.rodHi, gear.rodLo),
            startY = mid - 3.dp.toPx(),
            endY = mid + 3.dp.toPx()
        )
        val glassBrush = Brush.verticalGradient(
            colors = listOf(gear.glass.copy(alpha = 0.92f), gear.glass.copy(alpha = 0.35f)),
            startY = top,
            endY = top + h
        )
        val liquidShade = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.42f),
                Color.White.copy(alpha = 0.05f),
                Color.Black.copy(alpha = 0.04f),
                Color.Black.copy(alpha = 0.34f)
            ),
            startY = top,
            endY = top + h
        )

        // Needle & tapered hub
        drawLine(
            color = gear.glassEdge,
            start = Offset(1.dp.toPx(), mid),
            end = Offset(needleEnd, mid),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round
        )
        val hubPath = Path().apply {
            moveTo(needleEnd, mid - 2.8.dp.toPx())
            lineTo(barrelStart, mid - h * 0.32f)
            lineTo(barrelStart, mid + h * 0.32f)
            lineTo(needleEnd, mid + 2.8.dp.toPx())
            close()
        }
        drawPath(hubPath, brush = rodBrush)

        // Plunger rod & thumb rest
        val rodStart = stopperX + stopperWidth - 1.dp.toPx()
        val thumbW = 4.5.dp.toPx()
        val rodEnd = w - thumbW
        if (rodEnd > rodStart) {
            drawRoundRect(
                brush = rodBrush,
                topLeft = Offset(rodStart, mid - 2.8.dp.toPx()),
                size = Size(rodEnd - rodStart, 5.6.dp.toPx()),
                cornerRadius = CornerRadius(1.5.dp.toPx())
            )
        }
        drawRoundRect(
            brush = rodBrush,
            topLeft = Offset(w - thumbW, top - 3.dp.toPx()),
            size = Size(thumbW, h + 6.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx())
        )

        // Glass barrel body
        val borePath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(barrelStart, top, barrelEnd, top + h),
                    cornerRadius = CornerRadius(corner)
                )
            )
        }
        drawPath(borePath, brush = glassBrush)

        // Clipped bore contents: liquid segments, cylindrical shading, adaptive ticks, rubber stopper
        clipPath(borePath) {
            if (fillPx > 0.5f && totalMl > EPSILON) {
                var segX = barrelStart
                val clampedTotal = min(totalMl, syringe.capacityMl)
                var remainingTarget = clampedTotal
                segments.forEach { segment ->
                    val segTarget = min(segment.volumeMl, remainingTarget)
                    if (segTarget > 0.0) {
                        val frac = (segTarget / clampedTotal).toFloat()
                        val segW = fillPx * frac
                        drawRect(
                            color = segment.color,
                            topLeft = Offset(segX, top),
                            size = Size(segW + 0.75f, h)
                        )
                        segX += segW
                        remainingTarget -= segTarget
                    }
                }
                drawRect(
                    brush = liquidShade,
                    topLeft = Offset(barrelStart, top),
                    size = Size(fillPx, h)
                )
            }

            val perMajor = max(1, (syringe.majorMarkMl / syringe.markMl).roundToInt())
            val tickCount = floor(syringe.capacityMl / syringe.markMl + EPSILON).toInt()
            val tickScale = if (compact) 0.76f else 1f

            fun drawTicks(tickColor: Color) {
                for (t in 0..tickCount) {
                    val ml = t * syringe.markMl
                    val x = barrelStart + ml.toFloat() * pxPerMl
                    val major = t % perMajor == 0
                    val half = !major && perMajor % 2 == 0 && t % (perMajor / 2) == 0
                    val len = when {
                        major -> 8.5.dp.toPx() * tickScale
                        half -> 6.dp.toPx() * tickScale
                        else -> 3.8.dp.toPx() * tickScale
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(x, top + h),
                        end = Offset(x, top + h - len),
                        strokeWidth = if (major) 1.1.dp.toPx() else 0.75.dp.toPx()
                    )
                }
            }

            // Wet zone ticks (dark for readability over bright liquid)
            if (fillPx > 0.5f) {
                clipRect(left = barrelStart, top = top, right = fillX, bottom = top + h) {
                    drawTicks(Color.Black.copy(alpha = 0.52f))
                }
            }
            // Dry zone ticks
            if (barrelEnd > fillX) {
                clipRect(left = fillX, top = top, right = barrelEnd, bottom = top + h) {
                    drawTicks(gear.glassTick.copy(alpha = 0.88f))
                }
            }

            // Rubber plunger stopper + two seal ribs
            drawRoundRect(
                color = gear.rubber,
                topLeft = Offset(stopperX, top),
                size = Size(stopperWidth, h),
                cornerRadius = CornerRadius(1.5.dp.toPx())
            )
            drawLine(
                color = Color.Black.copy(alpha = 0.42f),
                start = Offset(stopperX + stopperWidth * 0.33f, top),
                end = Offset(stopperX + stopperWidth * 0.33f, top + h),
                strokeWidth = 0.8.dp.toPx()
            )
            drawLine(
                color = Color.Black.copy(alpha = 0.42f),
                start = Offset(stopperX + stopperWidth * 0.67f, top),
                end = Offset(stopperX + stopperWidth * 0.67f, top + h),
                strokeWidth = 0.8.dp.toPx()
            )
        }

        // Specular top highlight on glass barrel
        drawLine(
            color = Color.White.copy(alpha = if (gear.isDark) 0.28f else 0.55f),
            start = Offset(barrelStart + 6.dp.toPx(), top + 2.4.dp.toPx()),
            end = Offset(barrelEnd - 6.dp.toPx(), top + 2.4.dp.toPx()),
            strokeWidth = 1.3.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Barrel outline & flange collar
        drawRoundRect(
            color = edgeColor,
            topLeft = Offset(barrelStart, top),
            size = Size(barrelWidth, h),
            cornerRadius = CornerRadius(corner),
            style = Stroke(strokePx)
        )
        drawRoundRect(
            color = edgeColor,
            topLeft = Offset(barrelEnd, top - (if (compact) 3.dp else 4.5.dp).toPx()),
            size = Size(3.5.dp.toPx(), h + (if (compact) 6.dp else 9.dp).toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx())
        )

        // Major graduation numeric labels below barrel
        val majorCount = floor(syringe.capacityMl / syringe.majorMarkMl + EPSILON).toInt()
        val labelTop = top + h + 3.dp.toPx()
        for (tick in 0..majorCount) {
            val tickMl = tick * syringe.majorMarkMl
            val tickX = barrelStart + tickMl.toFloat() * pxPerMl
            val text = if (syringe.isU100) {
                String.format(Locale.US, "%.0f", tickMl * 100.0)
            } else {
                String.format(Locale.US, "%.1f", tickMl)
            }
            val layout = measurer.measure(text, labelStyle)
            drawText(
                layout,
                topLeft = Offset(tickX - layout.size.width / 2f, labelTop)
            )
        }

        // Nearest printed mark pointer above barrel
        if (markMl != null && !isOver) {
            val markX = barrelStart + animatedMarkRatio * barrelWidth
            val triHalf = 4.2.dp.toPx()
            val triTop = top - 8.dp.toPx()
            val triTip = top - 2.dp.toPx()
            val markerPath = Path().apply {
                moveTo(markX - triHalf, triTop)
                lineTo(markX + triHalf, triTop)
                lineTo(markX, triTip)
                close()
            }
            drawPath(markerPath, color = onSurface)
        }
    }
}

/**
 * Clinical glass vial with spring-animated liquid level, specular glass streak, metallic crimp cap,
 * and rubber septum.
 */
@Composable
fun VialGraphic(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    empty: Boolean = false,
    width: Dp = 50.dp,
    height: Dp = 94.dp
) {
    val gear = LocalGearColors.current
    val clamped = if (empty) 0f else fraction.coerceIn(0f, 1f)
    val animatedLevel by animateFloatAsState(
        targetValue = clamped,
        animationSpec = GearMotion.VialSpring,
        label = "vialLevel"
    )

    Canvas(modifier = modifier.size(width = width, height = height)) {
        val sx = size.width / 44f
        val sy = size.height / 84f
        fun px(x: Float) = x * sx
        fun py(y: Float) = y * sy

        val bodyPath = Path().apply {
            moveTo(px(14f), py(11f))
            lineTo(px(14f), py(19f))
            cubicTo(px(14f), py(25f), px(4f), py(25f), px(4f), py(33f))
            lineTo(px(4f), py(75f))
            cubicTo(px(4f), py(78.3f), px(6.7f), py(81f), px(10f), py(81f))
            lineTo(px(34f), py(81f))
            cubicTo(px(37.3f), py(81f), px(40f), py(78.3f), px(40f), py(75f))
            lineTo(px(40f), py(33f))
            cubicTo(px(40f), py(25f), px(30f), py(25f), px(30f), py(19f))
            lineTo(px(30f), py(11f))
            close()
        }

        // Glass body tint
        drawPath(bodyPath, color = gear.glass.copy(alpha = 0.55f))

        // Liquid clipped inside vial
        val bottomY = py(81f)
        val fullY = py(33f)
        val liquidY = bottomY - animatedLevel.coerceIn(0f, 1.04f) * (bottomY - fullY)

        if (!empty && animatedLevel > 0.005f) {
            clipPath(bodyPath) {
                drawRect(
                    color = color,
                    topLeft = Offset(0f, liquidY),
                    size = Size(size.width, bottomY - liquidY + 2f)
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.28f)
                        ),
                        startX = px(4f),
                        endX = px(40f)
                    ),
                    topLeft = Offset(0f, liquidY),
                    size = Size(size.width, bottomY - liquidY + 2f)
                )
                // Liquid meniscus surface
                drawOval(
                    color = Color.White.copy(alpha = 0.36f),
                    topLeft = Offset(px(4f), liquidY - py(2.4f)),
                    size = Size(px(36f), py(4.8f))
                )
            }
        }

        // Glass outline
        drawPath(bodyPath, color = gear.glassEdge, style = Stroke(1.2.dp.toPx()))

        // Specular reflection line
        drawLine(
            color = Color.White.copy(alpha = if (gear.isDark) 0.28f else 0.6f),
            start = Offset(px(8.5f), py(38f)),
            end = Offset(px(8.5f), py(72f)),
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Metallic crimp cap & rubber septum
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(gear.rodLo, gear.rodHi, gear.rodLo),
                startX = px(11f),
                endX = px(33f)
            ),
            topLeft = Offset(px(11f), py(3f)),
            size = Size(px(22f), py(9f)),
            cornerRadius = CornerRadius(2.dp.toPx())
        )
        drawRoundRect(
            color = gear.rubber,
            topLeft = Offset(px(17f), py(3f)),
            size = Size(px(10f), py(2.6f)),
            cornerRadius = CornerRadius(1.dp.toPx())
        )
    }
}
