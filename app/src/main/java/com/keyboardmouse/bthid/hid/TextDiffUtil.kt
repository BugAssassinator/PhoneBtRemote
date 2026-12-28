package com.keyboardmouse.bthid.hid

/**
 * Diffs a previous text string against a new text string to emit the minimal sequence
 * of HID Backspaces and newly typed characters for a visible EditText + TextWatcher.
 */
data class TextDiff(
    val backspaces: Int,
    val addedText: String
)

object TextDiffUtil {
    fun computeDiff(previous: String, current: String): TextDiff {
        if (previous == current) return TextDiff(0, "")

        val minLen = minOf(previous.length, current.length)
        var commonPrefix = 0
        while (commonPrefix < minLen && previous[commonPrefix] == current[commonPrefix]) {
            commonPrefix++
        }

        val backspaces = previous.length - commonPrefix
        val addedText = current.substring(commonPrefix)
        return TextDiff(backspaces, addedText)
    }
}
