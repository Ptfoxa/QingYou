package com.qingyou.swpu.ui.schedule

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

/** A continuous vacant interval stays the same while the selected part of it grows or shrinks. */
internal data class SelectionRun(val day: Int, val freeStart: Int)

internal data class SelectionBlock(
    val first: Int,
    val last: Int,
    val freeEnd: Int,
)

internal data class CommittedSelection(
    val progress: State<Float>,
    val color: Color,
)

internal const val SelectionCommitMillis = 190
private const val EdgeOvershootDp = 2.5f

internal fun selectionTargets(
    ranges: List<Pair<Int, List<Int>>>,
    occupied: Set<Pair<Int, Int>>,
    sectionCount: Int,
): Map<SelectionRun, SelectionBlock> = ranges.associate { (day, sections) ->
    val first = sections.first()
    val last = sections.last()
    var freeStart = first
    var freeEnd = last
    while (freeStart > 1 && (day to (freeStart - 1)) !in occupied) freeStart--
    while (freeEnd < sectionCount && (day to (freeEnd + 1)) !in occupied) freeEnd++
    SelectionRun(day, freeStart) to SelectionBlock(first, last, freeEnd)
}

@Composable
internal fun ScheduleSelectionPreview(
    targets: Map<SelectionRun, SelectionBlock>,
    committed: Map<SelectionRun, CommittedSelection>,
    timeColumnWidth: Float,
    dayWidth: Float,
    rowHeight: Float,
    compact: Boolean,
    tint: Color,
    modifier: Modifier,
) {
    val retained = remember { mutableStateMapOf<SelectionRun, SelectionBlock>() }
    val latestTargets = rememberUpdatedState(targets)
    SideEffect {
        targets.forEach { (run, block) ->
            if (retained[run] != block) retained[run] = block
        }
    }
    val measurer = rememberTextMeasurer()
    val label = remember(measurer, compact) {
        measurer.measure(
            text = "松手添加",
            style = TextStyle(fontSize = if (compact) 9.5.sp else 11.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }

    for ((run, block) in retained + targets) {
        key(run) {
            val shown = run in targets
            val visibility = remember { Animatable(0f) }
            val press = remember { Animatable(0.95f) }
            LaunchedEffect(shown) {
                visibility.animateTo(if (shown) 1f else 0f, tween(if (shown) 115 else 145))
                if (!shown && run !in latestTargets.value) retained.remove(run)
            }
            LaunchedEffect(Unit) {
                press.animateTo(1f, spring(dampingRatio = 0.67f, stiffness = 520f))
            }
            val top = (block.first - 1) * rowHeight + 1.5f
            val bottom = block.last * rowHeight - 1.5f
            val animatedTop = selectionEdge(top)
            val animatedBottom = selectionEdge(bottom)
            val lastCommit = remember { arrayOfNulls<CommittedSelection>(1) }
            val commit = committed[run] ?: lastCommit[0].takeUnless { shown }
            SideEffect { if (shown) lastCommit[0] = commit }
            val baseRadius = if (compact) 10f else 15f
            val corner = animateFloatAsState(
                baseRadius + if (block.first == block.last) 0f else 1.5f,
                spring(dampingRatio = 0.8f, stiffness = 620f),
                label = "Selection corners",
            )

            Canvas(modifier) {
                val passed = commit?.progress?.value ?: 0f
                val fade = visibility.value * (1f - passed)
                if (fade <= 0f || dayWidth <= 3f) return@Canvas
                val centerX = (timeColumnWidth + (run.day - 0.5f) * dayWidth).dp.toPx()
                val halfW = ((dayWidth - 3f) * press.value.coerceAtMost(1.02f) / 2f).dp.toPx()
                val topPx = animatedTop().dp.toPx()
                val bottomPx = animatedBottom().dp.toPx()
                val centerY = (topPx + bottomPx) / 2f
                val stretch = press.value * (0.93f + 0.07f * visibility.value)
                val halfH = (bottomPx - topPx) * stretch / 2f
                val clippedTop = max(centerY - halfH, ((run.freeStart - 1) * rowHeight).dp.toPx())
                val clippedBottom = min(centerY + halfH, (block.freeEnd * rowHeight).dp.toPx())
                val left = centerX - halfW
                val width = halfW * 2f
                val height = clippedBottom - clippedTop
                if (height <= 0f) return@Canvas

                val bounds = Size(width, height)
                val origin = Offset(left, clippedTop)
                val morphedRadius = corner.value + (baseRadius - corner.value) * passed
                val radius = CornerRadius(
                    min((morphedRadius * (0.85f + 0.15f * visibility.value)).dp.toPx(), min(width, height) / 2f),
                )
                val fill = lerp(tint, commit?.color ?: tint, passed)
                drawRoundRect(fill.copy(alpha = fade * (0.24f + 0.76f * passed)), origin, bounds, radius)
                drawRoundRect(tint.copy(alpha = fade), origin, bounds, radius, style = Stroke(1.8.dp.toPx()))
                clipRect(left, clippedTop, left + width, clippedBottom) {
                    drawText(
                        label,
                        color = tint.copy(alpha = fade * (1f - passed)),
                        topLeft = Offset(centerX - label.size.width / 2f, centerY - label.size.height / 2f),
                    )
                }
            }
        }
    }
}

/** Only the edges whose targets change move. A retargeted spring keeps its current momentum. */
@Composable
private fun selectionEdge(target: Float): () -> Float {
    val previousTarget = remember { floatArrayOf(target) }
    val limits = remember(target) {
        val previous = previousTarget[0]
        (min(previous, target) - EdgeOvershootDp)..(max(previous, target) + EdgeOvershootDp)
    }
    SideEffect { previousTarget[0] = target }
    val position = animateFloatAsState(
        target,
        spring(dampingRatio = 0.72f, stiffness = 620f, visibilityThreshold = 0.1f),
        label = "Selection edge",
    )
    return { position.value.coerceIn(limits.start, limits.endInclusive) }
}
