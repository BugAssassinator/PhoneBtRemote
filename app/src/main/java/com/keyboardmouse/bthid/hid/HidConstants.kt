package com.keyboardmouse.bthid.hid

/**
 * Composite 3-report USB HID descriptor and report payload builders.
 *
 * - Report ID 1 (Mouse — strictly 4 bytes payload):
 *   [buttons (bit0=Left, bit1=Right, bit2=Middle), dx (-127..127), dy (-127..127), wheel (-127..127)]
 * - Report ID 2 (Keyboard — strictly 8 bytes payload):
 *   [modifier bitmask (0x02=Left Shift), reserved (0x00), key0..key5 (USB HID Usage IDs 0x00..0x65)]
 * - Report ID 3 (Consumer Control — strictly 2 bytes little-endian payload):
 *   16-bit Consumer Usage ID (e.g. 0x0223 AC Home, 0x0224 AC Back)
 */
object HidConstants {
    const val REPORT_ID_MOUSE = 1
    const val REPORT_ID_KEYBOARD = 2
    const val REPORT_ID_CONSUMER = 3

    const val MOUSE_REPORT_SIZE = 4
    const val KEYBOARD_REPORT_SIZE = 8
    const val CONSUMER_REPORT_SIZE = 2

    const val MOUSE_BUTTON_NONE: Byte = 0x00
    const val MOUSE_BUTTON_LEFT: Byte = 0x01
    const val MOUSE_BUTTON_RIGHT: Byte = 0x02
    const val MOUSE_BUTTON_MIDDLE: Byte = 0x04

    const val CONSUMER_AC_HOME = 0x0223
    const val CONSUMER_AC_BACK = 0x0224

    const val SDP_NAME = "Haier TV Remote v3"
    const val SDP_DESCRIPTION = "Wireless Mouse & Keyboard"
    const val SDP_PROVIDER = "PhoneBT"

    val EMPTY_KEYBOARD_REPORT: ByteArray = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0)
    val EMPTY_CONSUMER_REPORT: ByteArray = byteArrayOf(0x00, 0x00)

    val REPORT_DESCRIPTOR: ByteArray = byteArrayOf(
        // =================================================================
        // Report ID 1: 3-Button Relative Mouse + Vertical Scroll Wheel
        // Payload (4 bytes): [buttons, dx, dy, wheel]
        // =================================================================
        0x05.toByte(), 0x01.toByte(),             // Usage Page (Generic Desktop)
        0x09.toByte(), 0x02.toByte(),             // Usage (Mouse)
        0xA1.toByte(), 0x01.toByte(),             // Collection (Application)
        0x85.toByte(), REPORT_ID_MOUSE.toByte(),  //   Report ID (1)
        0x09.toByte(), 0x01.toByte(),             //   Usage (Pointer)
        0xA1.toByte(), 0x00.toByte(),             //   Collection (Physical)
        // 3 buttons (Left=1, Right=2, Middle=4)
        0x05.toByte(), 0x09.toByte(),             //     Usage Page (Button)
        0x19.toByte(), 0x01.toByte(),             //     Usage Minimum (Button 1)
        0x29.toByte(), 0x03.toByte(),             //     Usage Maximum (Button 3)
        0x15.toByte(), 0x00.toByte(),             //     Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),             //     Logical Maximum (1)
        0x95.toByte(), 0x03.toByte(),             //     Report Count (3)
        0x75.toByte(), 0x01.toByte(),             //     Report Size (1)
        0x81.toByte(), 0x02.toByte(),             //     Input (Data, Variable, Absolute)
        // 5 padding bits
        0x95.toByte(), 0x01.toByte(),             //     Report Count (1)
        0x75.toByte(), 0x05.toByte(),             //     Report Size (5)
        0x81.toByte(), 0x03.toByte(),             //     Input (Constant, Variable, Absolute)
        // Signed relative X, Y, Wheel (-127..127)
        0x05.toByte(), 0x01.toByte(),             //     Usage Page (Generic Desktop)
        0x09.toByte(), 0x30.toByte(),             //     Usage (X)
        0x09.toByte(), 0x31.toByte(),             //     Usage (Y)
        0x09.toByte(), 0x38.toByte(),             //     Usage (Wheel)
        0x15.toByte(), 0x81.toByte(),             //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(),             //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(),             //     Report Size (8)
        0x95.toByte(), 0x03.toByte(),             //     Report Count (3)
        0x81.toByte(), 0x06.toByte(),             //     Input (Data, Variable, Relative)
        0xC0.toByte(),                            //   End Collection (Physical)
        0xC0.toByte(),                            // End Collection (Application)

        // =================================================================
        // Report ID 2: Standard US QWERTY Keyboard (6-Key Rollover)
        // Payload (8 bytes): [modifiers, 0x00, k0, k1, k2, k3, k4, k5]
        // =================================================================
        0x05.toByte(), 0x01.toByte(),             // Usage Page (Generic Desktop)
        0x09.toByte(), 0x06.toByte(),             // Usage (Keyboard)
        0xA1.toByte(), 0x01.toByte(),             // Collection (Application)
        0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (2)
        // Modifier keys byte (bit 0=LCtrl, bit 1=LShift [0x02], ..., bit 7=RGUI)
        0x05.toByte(), 0x07.toByte(),             //   Usage Page (Keyboard/Keypad)
        0x19.toByte(), 0xE0.toByte(),             //   Usage Minimum (Left Control)
        0x29.toByte(), 0xE7.toByte(),             //   Usage Maximum (Right GUI)
        0x15.toByte(), 0x00.toByte(),             //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),             //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),             //   Report Size (1)
        0x95.toByte(), 0x08.toByte(),             //   Report Count (8)
        0x81.toByte(), 0x02.toByte(),             //   Input (Data, Variable, Absolute)
        // Reserved byte (always 0x00)
        0x95.toByte(), 0x01.toByte(),             //   Report Count (1)
        0x75.toByte(), 0x08.toByte(),             //   Report Size (8)
        0x81.toByte(), 0x01.toByte(),             //   Input (Constant)
        // LED output report (Num, Caps, Scroll, Compose, Kana) + 3-bit padding
        0x95.toByte(), 0x05.toByte(),             //   Report Count (5)
        0x75.toByte(), 0x01.toByte(),             //   Report Size (1)
        0x05.toByte(), 0x08.toByte(),             //   Usage Page (LEDs)
        0x19.toByte(), 0x01.toByte(),             //   Usage Minimum (Num Lock)
        0x29.toByte(), 0x05.toByte(),             //   Usage Maximum (Kana)
        0x91.toByte(), 0x02.toByte(),             //   Output (Data, Variable, Absolute)
        0x95.toByte(), 0x01.toByte(),             //   Report Count (1)
        0x75.toByte(), 0x03.toByte(),             //   Report Size (3)
        0x91.toByte(), 0x01.toByte(),             //   Output (Constant)
        // 6-key rollover array (0x00..0x65; intentionally excludes 0x66 Power/Sleep)
        0x95.toByte(), 0x06.toByte(),             //   Report Count (6)
        0x75.toByte(), 0x08.toByte(),             //   Report Size (8)
        0x15.toByte(), 0x00.toByte(),             //   Logical Minimum (0)
        0x25.toByte(), 0x65.toByte(),             //   Logical Maximum (101)
        0x05.toByte(), 0x07.toByte(),             //   Usage Page (Keyboard/Keypad)
        0x19.toByte(), 0x00.toByte(),             //   Usage Minimum (0)
        0x29.toByte(), 0x65.toByte(),             //   Usage Maximum (101)
        0x81.toByte(), 0x00.toByte(),             //   Input (Data, Array, Absolute)
        0xC0.toByte(),                            // End Collection (Application)

        // --- CONSUMER CONTROL (Report ID 3) ---
        0x05.toByte(), 0x0C.toByte(),             // Usage Page (Consumer)
        0x09.toByte(), 0x01.toByte(),             // Usage (Consumer Control)
        0xA1.toByte(), 0x01.toByte(),             // Collection (Application)
        0x85.toByte(), REPORT_ID_CONSUMER.toByte(), //   Report ID (3)
        0x19.toByte(), 0x00.toByte(),             //   Usage Minimum (0x00)
        0x2A.toByte(), 0x9C.toByte(), 0x02.toByte(), // Usage Maximum (0x029C)
        0x15.toByte(), 0x00.toByte(),             //   Logical Minimum (0x00)
        0x26.toByte(), 0x9C.toByte(), 0x02.toByte(), // Logical Maximum (0x029C)
        0x95.toByte(), 0x01.toByte(),             //   Report Count (1)
        0x75.toByte(), 0x10.toByte(),             //   Report Size (16 bits)
        0x81.toByte(), 0x00.toByte(),             //   Input (Data, Array, Absolute)
        0xC0.toByte()                             // End Collection
    )

    fun buildMouseReport(
        buttons: Byte,
        dx: Int,
        dy: Int,
        wheel: Int = 0
    ): ByteArray = byteArrayOf(
        buttons,
        dx.coerceIn(-127, 127).toByte(),
        dy.coerceIn(-127, 127).toByte(),
        wheel.coerceIn(-127, 127).toByte()
    )

    fun buildKeyboardReport(
        modifier: Byte = 0x00,
        keyCode: Byte = 0x00
    ): ByteArray = byteArrayOf(
        modifier,
        0x00,
        keyCode,
        0x00,
        0x00,
        0x00,
        0x00,
        0x00
    )

    /**
     * Splits potentially large relative movement / scroll deltas into a sequence of
     * HID-legal packets where each component is strictly within -127..127.
     */
    fun chunkRelativeDeltas(
        dx: Int,
        dy: Int,
        wheel: Int = 0
    ): List<Triple<Int, Int, Int>> {
        if (dx == 0 && dy == 0 && wheel == 0) return emptyList()
        val packets = mutableListOf<Triple<Int, Int, Int>>()
        var rx = dx
        var ry = dy
        var rw = wheel
        while (rx != 0 || ry != 0 || rw != 0) {
            val sx = rx.coerceIn(-127, 127)
            val sy = ry.coerceIn(-127, 127)
            val sw = rw.coerceIn(-127, 127)
            packets.add(Triple(sx, sy, sw))
            rx -= sx
            ry -= sy
            rw -= sw
        }
        return packets
    }

    fun buildConsumerReport(usageId: Int): ByteArray = byteArrayOf(
        (usageId and 0xFF).toByte(),
        ((usageId shr 8) and 0xFF).toByte()
    )

    fun emptyReportForId(reportId: Int): ByteArray? = when (reportId) {
        REPORT_ID_MOUSE -> ByteArray(MOUSE_REPORT_SIZE)
        REPORT_ID_KEYBOARD -> ByteArray(KEYBOARD_REPORT_SIZE)
        REPORT_ID_CONSUMER -> ByteArray(CONSUMER_REPORT_SIZE)
        else -> null
    }
}
