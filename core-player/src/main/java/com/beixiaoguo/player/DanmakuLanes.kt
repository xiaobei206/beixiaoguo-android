package com.beixiaoguo.player

import com.beixiaoguo.domain.DanmakuComment

/** One scheduled danmaku flight across the top lanes of the video. */
data class DanmakuFlight(
    val comment: DanmakuComment,
    val lane: Int,
    val widthEms: Float,
    val enterMs: Long,
    val leaveMs: Long,
)

/**
 * Calm, deterministic lane scheduler aligned with Kaixinguo:
 * - Confined to 4 top lanes so comments never cover faces or subtitles.
 * - Fixed 7-second crossing time so comments in the same lane never overtake.
 * - Proportional edge fade-in and fade-out based on position, not wall clock.
 */
class DanmakuLanes(
    comments: List<DanmakuComment>,
    val screenEms: Float,
    laneCount: Int = DEFAULT_LANE_COUNT,
) {
    val flights: List<DanmakuFlight>

    init {
        val out = ArrayList<DanmakuFlight>()
        if (screenEms > 0f && laneCount > 0) {
            val clear = LongArray(laneCount) { Long.MIN_VALUE }
            val normalized = comments.asSequence()
                .mapNotNull { c ->
                    val clean = c.text.replace(Regex("\\s+"), " ").trim()
                    if (clean.isEmpty() || c.offsetMs < 0L) null else c.copy(text = clean)
                }
                .sortedBy { it.offsetMs }
                .take(MAX_COMMENTS)

            for (c in normalized) {
                var lane = 0
                for (l in 1 until laneCount) {
                    if (maxOf(clear[l], c.offsetMs) < maxOf(clear[lane], c.offsetMs)) lane = l
                }
                val enter = maxOf(clear[lane], c.offsetMs)
                if (enter - c.offsetMs > MAX_WAIT_MS) continue
                val w = estimateEms(c.text)
                clear[lane] = enter + crossingMs(screenEms + w + GAP_EMS)
                out += DanmakuFlight(
                    comment = c,
                    lane = lane,
                    widthEms = w,
                    enterMs = enter,
                    leaveMs = enter + crossingMs(screenEms + w + GAP_EMS),
                )
            }
        }
        flights = out
    }

    private fun crossingMs(ems: Float): Long = (ems * CROSSING_MS / screenEms).toLong()

    fun alpha(flight: DanmakuFlight, xEms: Float): Float {
        if (screenEms <= 0f) return 0f
        val fadeIn = maxOf(1f, screenEms * FADE_IN_RATIO)
        val fadeOut = maxOf(2.5f, screenEms * FADE_OUT_RATIO)
        val entering = (screenEms - xEms) / fadeIn
        val trailingEdge = xEms + flight.widthEms
        val leaving = trailingEdge / fadeOut
        return minOf(entering, leaving).coerceIn(0f, 1f)
    }

    inline fun at(ms: Long, each: (Int, Float) -> Unit) {
        if (ms < 0L || screenEms <= 0f) return
        for (i in flights.indices) {
            val f = flights[i]
            if (f.comment.offsetMs > ms) break
            if (ms < f.enterMs || ms >= f.leaveMs) continue
            each(i, screenEms - (ms - f.enterMs) * screenEms / CROSSING_MS)
        }
    }

    companion object {
        const val CROSSING_MS = 7_000L
        const val DEFAULT_LANE_COUNT = 4
        private const val GAP_EMS = 2f
        private const val FADE_IN_RATIO = 0.10f
        private const val FADE_OUT_RATIO = 0.16f
        private const val MAX_WAIT_MS = 1_500L
        private const val MAX_COMMENTS = 2_000

        fun estimateEms(text: String): Float {
            var w = 0f
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                w += when {
                    cp < 0x1100 -> 0.6f
                    cp > 0xFFFF -> 1.2f
                    else -> 1f
                }
                i += Character.charCount(cp)
            }
            return w
        }
    }
}