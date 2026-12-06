package com.madooroy.gregario.icu

import kotlin.math.roundToInt

/**
 * The rider's heart rate zones from intervals.icu (VirtualRide sport settings, else Ride), for the panel's zone
 * colors and zone bar. [tops] are each zone's top in bpm, lowest first, as intervals.icu stores `hr_zones`; a heart
 * rate above the last top counts in the last zone. [lthr], [max] and [resting] give the percentages; each may be
 * missing, and a percentage that needs a missing one is left out of the cycle.
 */
data class HeartZones(val tops: List<Int>, val lthr: Int? = null, val max: Int? = null, val resting: Int? = null) {
    /** 1-based zone of [bpm]. */
    fun zone(bpm: Int): Int = (tops.indexOfFirst { bpm <= it }.takeIf { it >= 0 } ?: tops.lastIndex) + 1

    /** Bottom of the bar: as far below zone 1's top as zone 2 is wide (zone 1 has no bottom of its own). */
    val barLow: Int get() = (tops[0] - (tops[1] - tops[0])).coerceAtLeast(30)
    val barHigh: Int get() = tops.last()

    /** The percentages this rider's settings allow, in cycle order. */
    val modes: List<Mode> get() = Mode.values().filter { percent(100, it) != null }

    /** [bpm] as a percentage of max, of heart rate reserve or of LTHR; null when the settings lack what it needs. */
    fun percent(bpm: Int, mode: Mode): Int? = when (mode) {
        Mode.MAX -> max?.let { (bpm * 100.0 / it).roundToInt() }
        Mode.HRR -> if (max != null && resting != null && max > resting) ((bpm - resting) * 100.0 / (max - resting)).roundToInt() else null
        Mode.LTHR -> lthr?.let { (bpm * 100.0 / it).roundToInt() }
    }

    /** "70% max", "61% HRR", "78% LTHR". */
    fun label(bpm: Int, mode: Mode): String? = percent(bpm, mode)?.let { "$it% ${mode.word}" }

    /** Saved as "118,140,155,167,185|167|185|42" (empty for a missing value). */
    fun encode(): String = tops.joinToString(",") + "|" + (lthr ?: "") + "|" + (max ?: "") + "|" + (resting ?: "")

    enum class Mode(val word: String) { MAX("max"), HRR("HRR"), LTHR("LTHR") }

    companion object {
        fun decode(s: String?): HeartZones? = runCatching {
            val p = s!!.split("|")
            fun n(i: Int) = p.getOrNull(i)?.toIntOrNull()
            of(p[0].split(",").mapNotNull { it.trim().toIntOrNull() }, n(1), n(2), n(3))
        }.getOrNull()

        /** Null unless at least two zones rise, in a believable heart rate range. */
        fun of(tops: List<Int>, lthr: Int?, max: Int?, resting: Int?): HeartZones? {
            val t = tops.filter { it in 40..250 }
            if (t.size < 2 || t.zipWithNext().any { (a, b) -> b <= a }) return null
            fun ok(v: Int?, r: IntRange) = v?.takeIf { it in r }
            return HeartZones(t, ok(lthr, 80..230), ok(max, 100..250), ok(resting, 25..120))
        }
    }
}
