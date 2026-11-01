package com.example.dosagecalculator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

data class SyringeSegment(val volumeMl: Double, val color: Color)

/** The syringe to scale, with the needle on the left and each compound in its own colour. */
@Composable
fun SyringeGraphic(
    syringe: SyringeOption,
    segments: List<SyringeSegment>,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val overflow = MaterialTheme.colorScheme.error
    val labelStyle = TextStyle(color = outline, fontSize = 10.sp)
    val totalMl = segments.sumOf { it.volumeMl }
    val isOver = totalMl > syringe.capacityMl + EPSILON
    val description = "Syringe filled to ${formatVolume(totalMl, syringe)} of ${syringe.label}" +
        if (isOver) ", over capacity" else ""

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .semantics { contentDescription = description }
    ) {
        val strokeWidth = 1.5.dp.toPx()
        val needleWidth = 18.dp.toPx()
        val plungerWidth = 24.dp.toPx()
        val barrelTop = 2.dp.toPx()
        val barrelHeight = 18.dp.toPx()
        val barrelMiddle = barrelTop + barrelHeight / 2
        val barrelEnd = size.width - plungerWidth
        val pixelsPerMl = (barrelEnd - needleWidth) / syringe.capacityMl.toFloat()

        var fillX = needleWidth
        var spaceLeftMl = syringe.capacityMl
        segments.forEach { segment ->
            val shownMl = min(segment.volumeMl, spaceLeftMl)
            val width = shownMl.toFloat() * pixelsPerMl
            drawRect(segment.color, Offset(fillX, barrelTop), Size(width, barrelHeight))
            fillX += width
            spaceLeftMl -= shownMl
        }

        val edgeColor = if (isOver) overflow else outline
        drawLine(
            edgeColor,
            Offset(0f, barrelMiddle),
            Offset(needleWidth, barrelMiddle),
            strokeWidth
        )
        drawLine(
            edgeColor,
            Offset(fillX, barrelMiddle),
            Offset(size.width, barrelMiddle),
            strokeWidth * 2
        )
        drawLine(
            edgeColor,
            Offset(fillX, barrelTop),
            Offset(fillX, barrelTop + barrelHeight),
            strokeWidth * 2.5f
        )
        drawRoundRect(
            color = edgeColor,
            topLeft = Offset(needleWidth, barrelTop),
            size = Size(barrelEnd - needleWidth, barrelHeight),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(strokeWidth)
        )

        val tickCount = floor(syringe.capacityMl / syringe.majorMarkMl + EPSILON).toInt()
        val tickTop = barrelTop + barrelHeight
        for (tick in 0..tickCount) {
            val tickMl = tick * syringe.majorMarkMl
            val tickX = needleWidth + tickMl.toFloat() * pixelsPerMl
            drawLine(
                outline,
                Offset(tickX, tickTop),
                Offset(tickX, tickTop + 4.dp.toPx()),
                strokeWidth
            )
            val text = if (syringe.isU100) {
                String.format(Locale.US, "%.0f", tickMl * 100.0)
            } else {
                String.format(Locale.US, "%.1f", tickMl)
            }
            val layout = measurer.measure(text, labelStyle)
            drawText(
                layout,
                topLeft = Offset(tickX - layout.size.width / 2f, tickTop + 5.dp.toPx())
            )
        }
    }
}
