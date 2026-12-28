package com.keyboardmouse.bthid.hid

import android.view.KeyEvent

/**
 * Represents a single USB HID keyboard usage scan code paired with its modifier bitmask.
 */
data class HidKeyStroke(
    val keyCode: Byte,
    val modifier: Byte = 0x00
)

/**
 * Maps US QWERTY characters and Android KeyEvent codes into USB HID Keyboard/Keypad (page 0x07)
 * usage IDs and modifier bitmasks.
 */
object HidKeyMap {
    const val MOD_NONE: Byte = 0x00
    const val MOD_LEFT_CTRL: Byte = 0x01
    const val MOD_LEFT_SHIFT: Byte = 0x02
    const val MOD_LEFT_ALT: Byte = 0x04
    const val MOD_LEFT_GUI: Byte = 0x08

    const val KEY_ENTER: Byte = 0x28
    const val KEY_ESCAPE: Byte = 0x29
    const val KEY_BACKSPACE: Byte = 0x2A
    const val KEY_TAB: Byte = 0x2B
    const val KEY_SPACE: Byte = 0x2C
    const val KEY_MINUS: Byte = 0x2D
    const val KEY_EQUAL: Byte = 0x2E
    const val KEY_LEFT_BRACKET: Byte = 0x2F
    const val KEY_RIGHT_BRACKET: Byte = 0x30
    const val KEY_BACKSLASH: Byte = 0x31
    const val KEY_SEMICOLON: Byte = 0x33
    const val KEY_APOSTROPHE: Byte = 0x34
    const val KEY_GRAVE: Byte = 0x35
    const val KEY_COMMA: Byte = 0x36
    const val KEY_PERIOD: Byte = 0x37
    const val KEY_SLASH: Byte = 0x38
    const val KEY_HOME: Byte = 0x4A
    const val KEY_PAGE_UP: Byte = 0x4B
    const val KEY_DELETE: Byte = 0x4C
    const val KEY_END: Byte = 0x4D
    const val KEY_PAGE_DOWN: Byte = 0x4E
    const val KEY_RIGHT_ARROW: Byte = 0x4F
    const val KEY_LEFT_ARROW: Byte = 0x50
    const val KEY_DOWN_ARROW: Byte = 0x51
    const val KEY_UP_ARROW: Byte = 0x52

    private val charMap: Map<Char, HidKeyStroke> = buildMap {
        // Letters a-z and A-Z
        for (i in 0 until 26) {
            val code = (0x04 + i).toByte()
            put(('a' + i), HidKeyStroke(code, MOD_NONE))
            put(('A' + i), HidKeyStroke(code, MOD_LEFT_SHIFT))
        }

        // Digits 1-9 and 0
        for (i in 0 until 9) {
            val code = (0x1E + i).toByte()
            put(('1' + i), HidKeyStroke(code, MOD_NONE))
        }
        put('0', HidKeyStroke(0x27, MOD_NONE))

        // Shifted digit symbols (US QWERTY)
        put('!', HidKeyStroke(0x1E, MOD_LEFT_SHIFT))
        put('@', HidKeyStroke(0x1F, MOD_LEFT_SHIFT))
        put('#', HidKeyStroke(0x20, MOD_LEFT_SHIFT))
        put('$', HidKeyStroke(0x21, MOD_LEFT_SHIFT))
        put('%', HidKeyStroke(0x22, MOD_LEFT_SHIFT))
        put('^', HidKeyStroke(0x23, MOD_LEFT_SHIFT))
        put('&', HidKeyStroke(0x24, MOD_LEFT_SHIFT))
        put('*', HidKeyStroke(0x25, MOD_LEFT_SHIFT))
        put('(', HidKeyStroke(0x26, MOD_LEFT_SHIFT))
        put(')', HidKeyStroke(0x27, MOD_LEFT_SHIFT))

        // Whitespace and control characters
        put('\n', HidKeyStroke(KEY_ENTER))
        put('\r', HidKeyStroke(KEY_ENTER))
        put('\b', HidKeyStroke(KEY_BACKSPACE))
        put('\t', HidKeyStroke(KEY_TAB))
        put(' ', HidKeyStroke(KEY_SPACE))

        // Punctuation and symbols (US QWERTY)
        put('-', HidKeyStroke(KEY_MINUS))
        put('_', HidKeyStroke(KEY_MINUS, MOD_LEFT_SHIFT))
        put('=', HidKeyStroke(KEY_EQUAL))
        put('+', HidKeyStroke(KEY_EQUAL, MOD_LEFT_SHIFT))
        put('[', HidKeyStroke(KEY_LEFT_BRACKET))
        put('{', HidKeyStroke(KEY_LEFT_BRACKET, MOD_LEFT_SHIFT))
        put(']', HidKeyStroke(KEY_RIGHT_BRACKET))
        put('}', HidKeyStroke(KEY_RIGHT_BRACKET, MOD_LEFT_SHIFT))
        put('\\', HidKeyStroke(KEY_BACKSLASH))
        put('|', HidKeyStroke(KEY_BACKSLASH, MOD_LEFT_SHIFT))
        put(';', HidKeyStroke(KEY_SEMICOLON))
        put(':', HidKeyStroke(KEY_SEMICOLON, MOD_LEFT_SHIFT))
        put('\'', HidKeyStroke(KEY_APOSTROPHE))
        put('"', HidKeyStroke(KEY_APOSTROPHE, MOD_LEFT_SHIFT))
        put('`', HidKeyStroke(KEY_GRAVE))
        put('~', HidKeyStroke(KEY_GRAVE, MOD_LEFT_SHIFT))
        put(',', HidKeyStroke(KEY_COMMA))
        put('<', HidKeyStroke(KEY_COMMA, MOD_LEFT_SHIFT))
        put('.', HidKeyStroke(KEY_PERIOD))
        put('>', HidKeyStroke(KEY_PERIOD, MOD_LEFT_SHIFT))
        put('/', HidKeyStroke(KEY_SLASH))
        put('?', HidKeyStroke(KEY_SLASH, MOD_LEFT_SHIFT))
    }

    fun fromChar(ch: Char): HidKeyStroke? = charMap[ch]

    fun fromAndroidKeyCode(keyCode: Int): HidKeyStroke? = when (keyCode) {
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> HidKeyStroke(KEY_ENTER)
        KeyEvent.KEYCODE_DEL -> HidKeyStroke(KEY_BACKSPACE)
        KeyEvent.KEYCODE_FORWARD_DEL -> HidKeyStroke(KEY_DELETE)
        KeyEvent.KEYCODE_ESCAPE -> HidKeyStroke(KEY_ESCAPE)
        KeyEvent.KEYCODE_TAB -> HidKeyStroke(KEY_TAB)
        KeyEvent.KEYCODE_SPACE -> HidKeyStroke(KEY_SPACE)
        KeyEvent.KEYCODE_DPAD_RIGHT -> HidKeyStroke(KEY_RIGHT_ARROW)
        KeyEvent.KEYCODE_DPAD_LEFT -> HidKeyStroke(KEY_LEFT_ARROW)
        KeyEvent.KEYCODE_DPAD_DOWN -> HidKeyStroke(KEY_DOWN_ARROW)
        KeyEvent.KEYCODE_DPAD_UP -> HidKeyStroke(KEY_UP_ARROW)
        KeyEvent.KEYCODE_MOVE_HOME -> HidKeyStroke(KEY_HOME)
        KeyEvent.KEYCODE_MOVE_END -> HidKeyStroke(KEY_END)
        KeyEvent.KEYCODE_PAGE_UP -> HidKeyStroke(KEY_PAGE_UP)
        KeyEvent.KEYCODE_PAGE_DOWN -> HidKeyStroke(KEY_PAGE_DOWN)
        else -> null
    }
}
