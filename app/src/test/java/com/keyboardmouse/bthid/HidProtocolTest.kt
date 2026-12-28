package com.keyboardmouse.bthid

import android.view.KeyEvent
import com.keyboardmouse.bthid.hid.HidConstants
import com.keyboardmouse.bthid.hid.HidKeyMap
import com.keyboardmouse.bthid.hid.TextDiff
import com.keyboardmouse.bthid.hid.TextDiffUtil
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HidProtocolTest {

    @Test
    fun reportDescriptor_containsMouseKeyboardAndConsumerControl() {
        val desc = HidConstants.REPORT_DESCRIPTOR
        var collectionDepth = 0
        val reportIds = mutableListOf<Int>()
        var currentReportId = -1
        var reportSize = 0
        var reportCount = 0
        val inputBits = mutableMapOf<Int, Int>()
        val outputBits = mutableMapOf<Int, Int>()
        var usesConsumerPage = false

        var i = 0
        while (i < desc.size) {
            val prefix = desc[i].toInt() and 0xFF
            val sizeCode = prefix and 0x03
            val dataLen = if (sizeCode == 3) 4 else sizeCode
            val value = if (dataLen == 1) desc[i + 1].toInt() and 0xFF else 0

            when (prefix) {
                0x05 -> if (value == 0x0C) usesConsumerPage = true
                0xA1 -> collectionDepth++
                0xC0 -> collectionDepth--
                0x85 -> {
                    currentReportId = value
                    reportIds.add(value)
                    inputBits[value] = 0
                    outputBits[value] = 0
                }
                0x75 -> reportSize = value
                0x95 -> reportCount = value
                0x81 -> inputBits[currentReportId] = (inputBits[currentReportId] ?: 0) + reportSize * reportCount
                0x91 -> outputBits[currentReportId] = (outputBits[currentReportId] ?: 0) + reportSize * reportCount
            }

            assertTrue("Collection depth went negative at byte $i", collectionDepth >= 0)
            i += 1 + dataLen
        }

        assertEquals("Collections must be balanced", 0, collectionDepth)
        assertEquals("Descriptor parser must end cleanly", desc.size, i)
        assertTrue("Consumer Control usage page (0x0C) must be present", usesConsumerPage)
        assertEquals(listOf(1, 2, 3), reportIds)
        assertEquals(32, inputBits[1])   // 4 bytes mouse input
        assertEquals(0, outputBits[1])
        assertEquals(64, inputBits[2])   // 8 bytes keyboard input
        assertEquals(8, outputBits[2])   // 1 byte LED output
        assertEquals(16, inputBits[3])   // 2 bytes consumer control input
        assertEquals(0, outputBits[3])
        assertEquals("Haier TV Remote v3", HidConstants.SDP_NAME)
    }

    @Test
    fun mouseReport_isAlways4BytesAndClamped() {
        val report = HidConstants.buildMouseReport(
            buttons = HidConstants.MOUSE_BUTTON_LEFT,
            dx = 250,
            dy = -300,
            wheel = 200
        )
        assertEquals(4, report.size)
        assertArrayEquals(byteArrayOf(0x01, 127, (-127).toByte(), 127), report)

        val rightClick = HidConstants.buildMouseReport(
            buttons = HidConstants.MOUSE_BUTTON_RIGHT,
            dx = 0,
            dy = 0,
            wheel = 0
        )
        assertArrayEquals(byteArrayOf(0x02, 0, 0, 0), rightClick)
    }

    @Test
    fun consumerReport_encodes16BitLittleEndianUsages() {
        assertArrayEquals(
            byteArrayOf(0x23, 0x02),
            HidConstants.buildConsumerReport(HidConstants.CONSUMER_AC_HOME)
        )
        assertArrayEquals(
            byteArrayOf(0x24, 0x02),
            HidConstants.buildConsumerReport(HidConstants.CONSUMER_AC_BACK)
        )
        assertArrayEquals(byteArrayOf(0x00, 0x00), HidConstants.EMPTY_CONSUMER_REPORT)
    }

    @Test
    fun chunkRelativeDeltas_splitsLargeMovementsWithoutLoss() {
        val chunks = HidConstants.chunkRelativeDeltas(dx = 300, dy = -260, wheel = 0)
        assertEquals(3, chunks.size)
        assertEquals(300, chunks.sumOf { it.first })
        assertEquals(-260, chunks.sumOf { it.second })
        assertTrue(chunks.all { it.first in -127..127 && it.second in -127..127 && it.third in -127..127 })
    }

    @Test
    fun keyboardReport_isAlways8BytesWithZeroReleaseReport() {
        val press = HidConstants.buildKeyboardReport(
            modifier = HidKeyMap.MOD_LEFT_SHIFT,
            keyCode = 0x04 // 'A'
        )
        assertEquals(8, press.size)
        assertArrayEquals(byteArrayOf(0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00), press)
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
            HidConstants.EMPTY_KEYBOARD_REPORT
        )
    }

    @Test
    fun emptyReportForId_supportsReportIds1To3() {
        assertEquals(4, HidConstants.emptyReportForId(1)?.size)
        assertEquals(8, HidConstants.emptyReportForId(2)?.size)
        assertEquals(2, HidConstants.emptyReportForId(3)?.size)
        assertNull(HidConstants.emptyReportForId(99))
    }

    @Test
    fun keyMap_mapsExpectedUsageIds() {
        val lowerA = HidKeyMap.fromChar('a')
        assertNotNull(lowerA)
        assertEquals(0x04.toByte(), lowerA!!.keyCode)
        assertEquals(0x00.toByte(), lowerA.modifier)

        val upperA = HidKeyMap.fromChar('A')
        assertNotNull(upperA)
        assertEquals(0x04.toByte(), upperA!!.keyCode)
        assertEquals(0x02.toByte(), upperA.modifier)

        assertEquals(0x1D.toByte(), HidKeyMap.fromChar('z')?.keyCode)
        assertEquals(0x1E.toByte(), HidKeyMap.fromChar('1')?.keyCode)
        assertEquals(0x27.toByte(), HidKeyMap.fromChar('0')?.keyCode)
        assertEquals(0x28.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_ENTER)?.keyCode)
        assertEquals(0x2A.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_DEL)?.keyCode)
        assertEquals(0x2C.toByte(), HidKeyMap.fromChar(' ')?.keyCode)
        assertEquals(0x4F.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)?.keyCode)
        assertEquals(0x50.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_DPAD_LEFT)?.keyCode)
        assertEquals(0x51.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)?.keyCode)
        assertEquals(0x52.toByte(), HidKeyMap.fromAndroidKeyCode(KeyEvent.KEYCODE_DPAD_UP)?.keyCode)
    }

    @Test
    fun textDiffUtil_handlesInsertDeleteAndReplace() {
        assertEquals(TextDiff(0, ""), TextDiffUtil.computeDiff("abc", "abc"))
        assertEquals(TextDiff(0, "d"), TextDiffUtil.computeDiff("abc", "abcd"))
        assertEquals(TextDiff(0, " world"), TextDiffUtil.computeDiff("hello", "hello world"))
        assertEquals(TextDiff(1, ""), TextDiffUtil.computeDiff("abcd", "abc"))
        assertEquals(TextDiff(3, ""), TextDiffUtil.computeDiff("abc", ""))
        assertEquals(TextDiff(2, "og"), TextDiffUtil.computeDiff("cat", "cog"))
    }
}
