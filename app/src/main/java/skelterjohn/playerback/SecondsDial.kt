package skelterjohn.playerback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

val CircleDisplaySize = 200.dp

const val SecondsDialMin = 5
const val SecondsDialMax = 60

const val DialStartAngle = 120f
const val DialSweepAngle = 300f

const val DialMinLabelAngle = 120f
const val DialMaxLabelAngle = 60f

const val DialLabelScale = 1.1f
const val DialRangeTickStartScale = 0.9f
const val DialRangeTickEndScale = 1f
const val CircleBottomHalfLabelAngle = 90f
const val CircleBottomHalfLabelRadialScale = 0.45f

private val DialLineEndInset = 2.dp
private val DialRangeTickStroke = 3.dp
private val DialIdleFillColor = Color(0x99000000)
private val DialActiveFillColor = Color.White
private val DialDraggingFillColor = Color(0xCC404040)
private val RecordingProgressColor = Color(0xFF8B0000)
private val DialMirrorEdgeColor = Color(0xFFFF0000)

enum class MirrorDialProgress {
    None,
    Recording,
    Playing,
}

fun secondsToDialAngle(seconds: Int): Float {
    val clamped = seconds.coerceIn(SecondsDialMin, SecondsDialMax)
    val ratio = (clamped - SecondsDialMin).toFloat() / (SecondsDialMax - SecondsDialMin).toFloat()
    return DialStartAngle + ratio * DialSweepAngle
}

fun secondsChangeForAngleDelta(angleDeltaDegrees: Float): Float {
    return angleDeltaDegrees / DialSweepAngle * (SecondsDialMax - SecondsDialMin)
}

fun angularDragDeltaDegrees(
    center: Offset,
    position: Offset,
    dragDelta: Offset,
    minRadiusPx: Float,
): Float {
    val rx = position.x - center.x
    val ry = position.y - center.y
    var r2 = rx * rx + ry * ry
    val minR2 = minRadiusPx * minRadiusPx
    if (r2 < minR2) r2 = minR2
    val cross = rx * dragDelta.y - ry * dragDelta.x
    return Math.toDegrees((cross / r2).toDouble()).toFloat()
}

private fun dialRangeLabelOffsetPx(
    circleSizePx: Float,
    angleDegrees: Float,
    lineEndGapPx: Float,
): Offset {
    val centerPx = circleSizePx / 2f
    val lineLengthPx = centerPx + lineEndGapPx
    val labelRadiusPx = DialLabelScale * lineLengthPx
    val rad = Math.toRadians(angleDegrees.toDouble())
    return Offset(
        centerPx + labelRadiusPx * cos(rad).toFloat(),
        centerPx + labelRadiusPx * sin(rad).toFloat(),
    )
}

private fun circleBottomHalfLabelOffsetPx(circleSizePx: Float): Offset {
    val centerPx = circleSizePx / 2f
    val labelRadiusPx = CircleBottomHalfLabelRadialScale * centerPx
    val rad = Math.toRadians(CircleBottomHalfLabelAngle.toDouble())
    return Offset(
        centerPx + labelRadiusPx * cos(rad).toFloat(),
        centerPx + labelRadiusPx * sin(rad).toFloat(),
    )
}

private fun DrawScope.drawDialRangeTick(
    angleDegrees: Float,
    lineLengthPx: Float,
    strokeWidthPx: Float,
) {
    val rad = Math.toRadians(angleDegrees.toDouble())
    val dirX = cos(rad).toFloat()
    val dirY = sin(rad).toFloat()
    val startR = DialRangeTickStartScale * lineLengthPx
    val endR = DialRangeTickEndScale * lineLengthPx
    drawLine(
        color = Color.White,
        start = Offset(center.x + startR * dirX, center.y + startR * dirY),
        end = Offset(center.x + endR * dirX, center.y + endR * dirY),
        strokeWidth = strokeWidthPx,
    )
}

private fun Modifier.centeredAt(positionPx: Offset): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(0, 0) {
        placeable.place(
            (positionPx.x - placeable.width / 2f).roundToInt(),
            (positionPx.y - placeable.height / 2f).roundToInt(),
        )
    }
}

@Composable
private fun DialOverlayLabel(
    text: String,
    positionPx: Offset,
) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 11.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.centeredAt(positionPx),
    )
}

@Composable
fun SecondsCircleDisplay(
    seconds: Int,
    isDialDragging: Boolean,
    mirrorModeActive: Boolean = false,
    dialProgress: MirrorDialProgress = MirrorDialProgress.None,
    dialProgressFraction: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val currentAngle = secondsToDialAngle(seconds)
    val density = LocalDensity.current
    val lineEndGapPx = with(density) { DialLineEndInset.toPx() }
    val activeProgress = if (mirrorModeActive) dialProgress else MirrorDialProgress.None
    val activeProgressFraction = if (mirrorModeActive) dialProgressFraction else 0f

    BoxWithConstraints(modifier = modifier) {
        val side: Dp = minOf(CircleDisplaySize, maxWidth, maxHeight)
        val circleSizePx = with(density) { side.toPx() }
        val outerEdgeColor = if (mirrorModeActive) DialMirrorEdgeColor else Color.White

        Box(modifier = Modifier.size(side)) {
            DialOverlayLabel(
                text = SecondsDialMin.toString(),
                positionPx = dialRangeLabelOffsetPx(circleSizePx, DialMinLabelAngle, lineEndGapPx),
            )
            DialOverlayLabel(
                text = SecondsDialMax.toString(),
                positionPx = dialRangeLabelOffsetPx(circleSizePx, DialMaxLabelAngle, lineEndGapPx),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(width = 2.dp, color = outerEdgeColor, shape = CircleShape)
                        .padding(2.dp)
                        .border(width = 8.dp, color = Color.Black, shape = CircleShape),
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val diameter = minOf(size.width, size.height)
                    val innerRadius = diameter / 2f - 12.dp.toPx()
                    val lineEndY = with(density) { -DialLineEndInset.toPx() }

                    drawCircle(
                        color = when {
                            activeProgress != MirrorDialProgress.None -> DialIdleFillColor
                            mirrorModeActive -> DialActiveFillColor
                            isDialDragging -> DialDraggingFillColor
                            else -> DialIdleFillColor
                        },
                        radius = innerRadius,
                        center = center,
                    )

                    if (activeProgress != MirrorDialProgress.None && activeProgressFraction > 0f) {
                        val sweepColor = when (activeProgress) {
                            MirrorDialProgress.Recording -> RecordingProgressColor
                            MirrorDialProgress.Playing -> Color.White
                            MirrorDialProgress.None -> Color.Transparent
                        }
                        drawArc(
                            color = sweepColor,
                            startAngle = currentAngle,
                            sweepAngle = 360f * activeProgressFraction.coerceIn(0f, 1f),
                            useCenter = true,
                            topLeft = Offset(center.x - innerRadius, center.y - innerRadius),
                            size = androidx.compose.ui.geometry.Size(innerRadius * 2, innerRadius * 2),
                        )
                    }

                    drawArc(
                        color = Color.White.copy(alpha = 0.25f),
                        startAngle = DialStartAngle,
                        sweepAngle = DialSweepAngle,
                        useCenter = false,
                        style = Stroke(width = 2.dp.toPx()),
                        topLeft = Offset(
                            (size.width - diameter) / 2f + 12.dp.toPx(),
                            (size.height - diameter) / 2f + 12.dp.toPx(),
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            diameter - 24.dp.toPx(),
                            diameter - 24.dp.toPx(),
                        ),
                    )
                    if (!mirrorModeActive) {
                        rotate(degrees = currentAngle - 270f) {
                            drawLine(
                                color = Color.White,
                                start = center,
                                end = Offset(x = center.x, y = lineEndY),
                                strokeWidth = 8.dp.toPx(),
                            )
                        }
                    }
                    val lineLengthPx = center.x + DialLineEndInset.toPx()
                    val tickStrokePx = DialRangeTickStroke.toPx()
                    drawDialRangeTick(DialMinLabelAngle, lineLengthPx, tickStrokePx)
                    drawDialRangeTick(DialMaxLabelAngle, lineLengthPx, tickStrokePx)
                }
            }
            DialOverlayLabel(
                text = "${seconds}s",
                positionPx = circleBottomHalfLabelOffsetPx(circleSizePx),
            )
        }
    }
}

@Composable
fun SecondsDial(
    seconds: Int,
    onSecondsChange: (Int) -> Unit,
    mirrorModeActive: Boolean,
    onMirrorToggle: () -> Unit,
    dialProgress: MirrorDialProgress = MirrorDialProgress.None,
    dialProgressFraction: Float = 0f,
    modifier: Modifier = Modifier,
) {
    var isDialDragging by remember { mutableStateOf(false) }
    var gestureSeconds by remember { mutableFloatStateOf(seconds.toFloat()) }

    Box(
        modifier = modifier
            .pointerInput(mirrorModeActive) {
                coroutineScope {
                    launch {
                        detectTapGestures(onTap = { onMirrorToggle() })
                    }
                    if (!mirrorModeActive) {
                        launch {
                            var lastDragPosition = Offset.Zero
                            detectDragGestures(
                                onDragStart = {
                                    isDialDragging = true
                                    gestureSeconds = seconds.toFloat()
                                    lastDragPosition = it
                                },
                                onDragEnd = {
                                    isDialDragging = false
                                    onSecondsChange(
                                        gestureSeconds.roundToInt().coerceIn(SecondsDialMin, SecondsDialMax),
                                    )
                                },
                                onDragCancel = {
                                    isDialDragging = false
                                    onSecondsChange(
                                        gestureSeconds.roundToInt().coerceIn(SecondsDialMin, SecondsDialMax),
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radiusPx = minOf(size.width, size.height) / 2f
                                    val dragDelta = change.position - lastDragPosition
                                    lastDragPosition = change.position
                                    val delta = angularDragDeltaDegrees(
                                        center,
                                        change.position,
                                        dragDelta,
                                        radiusPx,
                                    )
                                    if (abs(delta) > 0f) {
                                        gestureSeconds = (gestureSeconds + secondsChangeForAngleDelta(delta))
                                            .coerceIn(SecondsDialMin.toFloat(), SecondsDialMax.toFloat())
                                        onSecondsChange(gestureSeconds.roundToInt())
                                    }
                                },
                            )
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        SecondsCircleDisplay(
            seconds = seconds.coerceIn(SecondsDialMin, SecondsDialMax),
            isDialDragging = isDialDragging,
            mirrorModeActive = mirrorModeActive,
            dialProgress = dialProgress,
            dialProgressFraction = dialProgressFraction,
        )
    }
}
