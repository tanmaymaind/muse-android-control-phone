// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.plan

/** A short script for the phone: each step is carried out and checked on the screen before the next one starts. */
data class PilotPlan(val steps: List<Step>) {
    enum class Direction { DOWN, UP }

    sealed class Step {
        data object Home : Step()
        /** Every name is an acceptable label of the result. */
        data class Open(val names: List<String>) : Step()
        data class Tap(val labels: List<String>) : Step()
        data class See(val labels: List<String>) : Step()
        data object Back : Step()
        data class Scroll(val direction: Direction) : Step()
        data class Wait(val seconds: Double) : Step()
        data class Type(val text: String) : Step()
        data object Enter : Step()
    }

    companion object {
        const val MAX_STEPS = 16
    }
}

/**
 * Text as the Swift original measures it: user-perceived characters (extended grapheme clusters, so a kana with
 * its voicing mark is one), and the Unicode White_Space property for spaces. Kotlin's `isWhitespace` differs
 * (it takes U+001C..U+001F and misses U+0085), so the set is spelled out.
 */
internal object PlanChars {
    fun isWhitespace(c: Char): Boolean = when (c.code) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    /**
     * Extended grapheme clusters, segmented here rather than with `java.text.BreakIterator`: the desktop JDK's
     * iterator splits a halfwidth kana from its voicing mark (U+FF9E/U+FF9F, category Lm) where Android's ICU
     * keeps them together, so the same label measured 40 on the phone and 80 in CI. This covers the joining
     * rules labels and typed text actually use: combining marks, ZWJ sequences, emoji modifiers, variation
     * selectors, keycaps, flag pairs, Hangul jamo, and CRLF.
     */
    fun graphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var clusterStart = 0
        var previous = -1
        var regionalIndicators = 0
        var i = 0
        while (i < text.length) {
            val codePoint = Character.codePointAt(text, i)
            if (i > clusterStart && !joinsPrevious(previous, codePoint, regionalIndicators)) {
                out += text.substring(clusterStart, i)
                clusterStart = i
                regionalIndicators = 0
            }
            if (codePoint in 0x1F1E6..0x1F1FF) regionalIndicators++
            previous = codePoint
            i += Character.charCount(codePoint)
        }
        out += text.substring(clusterStart)
        return out
    }

    private fun joinsPrevious(previous: Int, codePoint: Int, regionalIndicators: Int): Boolean {
        if (previous == 0x0D && codePoint == 0x0A) return true
        if (codePoint == 0x200D || previous == 0x200D) return true
        if (codePoint in 0xFF9E..0xFF9F) return true
        if (codePoint in 0x1F3FB..0x1F3FF) return true
        if (codePoint in 0x1F1E6..0x1F1FF) return previous in 0x1F1E6..0x1F1FF && regionalIndicators % 2 == 1
        when (Character.getType(codePoint).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> return true
        }
        val previousIsJamoL = previous in 0x1100..0x115F || previous in 0xA960..0xA97C
        val previousIsJamoVOrLv = previous in 0x1160..0x11A7 || previous in 0xD7B0..0xD7C6 ||
            (previous in 0xAC00..0xD7A3 && (previous - 0xAC00) % 28 == 0)
        val previousIsJamoTOrLvt = previous in 0x11A8..0x11FF || previous in 0xD7FB..0xD7FF ||
            (previous in 0xAC00..0xD7A3 && (previous - 0xAC00) % 28 != 0)
        if (previousIsJamoL && (codePoint in 0x1100..0x11FF || codePoint in 0xAC00..0xD7A3)) return true
        if (previousIsJamoVOrLv && (codePoint in 0x1160..0x11FF || codePoint in 0xD7B0..0xD7FF)) return true
        if (previousIsJamoTOrLvt && (codePoint in 0x11A8..0x11FF || codePoint in 0xD7FB..0xD7FF)) return true
        return false
    }

    fun length(text: String): Int = graphemes(text).size

    fun trimmed(text: String): String {
        val first = text.indexOfFirst { !isWhitespace(it) }
        if (first < 0) return ""
        val last = text.indexOfLast { !isWhitespace(it) }
        return text.substring(first, last + 1)
    }

    fun isAsciiDigit(c: Char) = c in '0'..'9'

    fun isAsciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
}
