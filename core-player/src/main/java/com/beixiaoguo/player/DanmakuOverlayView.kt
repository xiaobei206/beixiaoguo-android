package com.beixiaoguo.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.beixiaoguo.domain.DanmakuComment
import kotlin.math.abs
import kotlin.math.max

/**
 * Lightweight Canvas overlay for timed comments.
 *
 * The View deliberately owns one bounded lane layout and renders only comments whose
 * playback offsets are near the current playhead. It does not create one Android View
 * per comment and never writes comments or source URLs to disk.
 */
class DanmakuOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private data class PositionedComment(
        val comment: DanmakuComment,
        val lane: Int,
        val textWidth: Float,
        val durationMs: Long,
        val color: Int
    )

    private val density = resources.displayMetrics.density
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = (if (resources.configuration.smallestScreenWidthDp >= 600) 32f else 25f) * density
        color = Color.WHITE
        style = Paint.Style.FILL
        isSubpixelText = true
    }
    private val outlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textPaint.textSize
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 4.2f * density
        strokeJoin = Paint.Join.ROUND
        isSubpixelText = true
    }
    private val palette = intArrayOf(
        Color.WHITE, Color.YELLOW, Color.CYAN, Color.rgb(255, 211, 170),
        Color.rgb(205, 255, 154), Color.rgb(255, 178, 220)
    )
    private var sourceComments: List<DanmakuComment> = emptyList()
    private var positioned: List<PositionedComment> = emptyList()
    private var playheadBaseMs = 0L
    private var playheadUpdatedAtMs = SystemClock.elapsedRealtime()
    private var playbackSpeed = 1.0f
    private var playing = false
    private var overlayEnabled = true
    private var laneHeightPx = 0f
    private var topMarginPx = 0f
    private var frameScheduled = false

    private val frameTicker = Runnable {
        frameScheduled = false
        invalidate()
    }

    init {
        setWillNotDraw(false)
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 1f
    }

    fun setComments(value: List<DanmakuComment>) {
        if (sourceComments == value) return
        sourceComments = value
        rebuildLanes()
        invalidate()
    }

    fun updatePlayback(positionMs: Long, isPlaying: Boolean, enabled: Boolean, speed: Float = 1.0f) {
        val now = SystemClock.elapsedRealtime()
        val target = positionMs.coerceAtLeast(0L)
        val nextSpeed = speed.coerceIn(0.5f, 5.0f)
        val predicted = if (playing) {
            playheadBaseMs + ((now - playheadUpdatedAtMs).coerceAtLeast(0L) * playbackSpeed).toLong()
        } else {
            playheadBaseMs
        }
        val drift = target - predicted
        val modeChanged = playing != isPlaying
        val speedChanged = abs(nextSpeed - playbackSpeed) > 0.001f
        val visibilityChanged = overlayEnabled != enabled
        val hardResync = !playing || modeChanged || speedChanged || visibilityChanged || abs(drift) > 1_200L

        when {
            hardResync -> {
                playheadBaseMs = target
                playheadUpdatedAtMs = now
            }
            abs(drift) > 80L -> {
                // Apply only a small correction to the prediction. Replacing the clock anchor
                // with every sampled player position makes scrolling text visibly jump.
                playheadBaseMs = predicted + (drift * 0.14f).toLong()
                playheadUpdatedAtMs = now
            }
        }

        playbackSpeed = nextSpeed
        playing = isPlaying
        overlayEnabled = enabled
        if (playing && overlayEnabled && positioned.isNotEmpty()) {
            scheduleNextFrame()
        } else {
            removeCallbacks(frameTicker)
            frameScheduled = false
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (playing && overlayEnabled && positioned.isNotEmpty()) scheduleNextFrame()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLanes()
        if (playing && overlayEnabled && positioned.isNotEmpty()) scheduleNextFrame()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!overlayEnabled || positioned.isEmpty() || width <= 0 || height <= 0) return

        val position = if (playing) {
            playheadBaseMs + ((SystemClock.elapsedRealtime() - playheadUpdatedAtMs).coerceAtLeast(0L) * playbackSpeed).toLong()
        } else {
            playheadBaseMs
        }
        val currentWidth = width.toFloat()
        val startIndex = firstIndexAtOrAfter((position - MAX_DURATION_MS).coerceAtLeast(0L))
        for (index in startIndex until positioned.size) {
            val item = positioned[index]
            if (item.comment.offsetMs > position) break
            val ageMs = position - item.comment.offsetMs
            if (ageMs < 0L || ageMs >= item.durationMs) continue
            val progress = ageMs.toFloat() / item.durationMs.toFloat()
            val x = currentWidth - (currentWidth + item.textWidth) * progress
            val y = topMarginPx + item.lane * laneHeightPx + textPaint.textSize
            textPaint.color = item.color
            canvas.drawText(item.comment.text, x, y, outlinePaint)
            canvas.drawText(item.comment.text, x, y, textPaint)
        }
        if (playing && overlayEnabled) scheduleNextFrame()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameTicker)
        frameScheduled = false
        super.onDetachedFromWindow()
    }

    private fun scheduleNextFrame() {
        if (frameScheduled || !isAttachedToWindow) return
        frameScheduled = true
        postOnAnimation(frameTicker)
    }

    private fun firstIndexAtOrAfter(targetOffsetMs: Long): Int {
        var low = 0
        var high = positioned.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (positioned[mid].comment.offsetMs < targetOffsetMs) low = mid + 1 else high = mid
        }
        return low
    }

    private fun rebuildLanes() {
        if (width <= 0 || height <= 0 || sourceComments.isEmpty()) {
            positioned = emptyList()
            return
        }
        laneHeightPx = max(textPaint.textSize * 1.55f, 30f * density)
        topMarginPx = max(24f * density, height * 0.08f)
        val laneCount = ((height - topMarginPx - 110f * density) / laneHeightPx)
            .toInt().coerceIn(1, 12)
        val busyUntil = LongArray(laneCount) { Long.MIN_VALUE }
        val output = ArrayList<PositionedComment>(minOf(sourceComments.size, MAX_COMMENTS))

        sourceComments.asSequence()
            .filter { it.text.isNotBlank() && it.offsetMs >= 0L }
            .sortedBy { it.offsetMs }
            .take(MAX_COMMENTS)
            .forEach { comment ->
                val textWidth = textPaint.measureText(comment.text)
                val durationMs = (((width + textWidth) / (110f * density)) * 1000f)
                    .toLong().coerceIn(2_800L, MAX_DURATION_MS)
                var lane = busyUntil.indexOfFirst { it <= comment.offsetMs }
                if (lane < 0) {
                    // Avoid a wall of simultaneous comments when all lanes are occupied.
                    lane = busyUntil.indices.minByOrNull { busyUntil[it] } ?: return@forEach
                    if (busyUntil[lane] > comment.offsetMs) return@forEach
                }
                busyUntil[lane] = comment.offsetMs + durationMs
                val colorIndex = (comment.id.hashCode().toLong().and(Long.MAX_VALUE) % palette.size).toInt()
                output += PositionedComment(comment, lane, textWidth, durationMs, palette[colorIndex])
            }
        positioned = output
    }

    private companion object {
        const val MAX_COMMENTS = 2_000
        const val MAX_DURATION_MS = 18_000L
    }
}
