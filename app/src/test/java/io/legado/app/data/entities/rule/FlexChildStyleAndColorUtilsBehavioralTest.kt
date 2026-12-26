package io.legado.app.data.entities.rule

import io.legado.app.utils.ColorUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FlexChildStyleAndColorUtilsBehavioralTest {

    @Test
    fun `FlexChildStyle alignSelf maps all flexbox tokens and defaults unknown to -1`() {
        assertEquals(-1, FlexChildStyle.defaultStyle.alignSelf())
        assertEquals(-1, FlexChildStyle(layout_alignSelf = "auto").alignSelf())
        assertEquals(0, FlexChildStyle(layout_alignSelf = "flex_start").alignSelf())
        assertEquals(1, FlexChildStyle(layout_alignSelf = "flex_end").alignSelf())
        assertEquals(2, FlexChildStyle(layout_alignSelf = "center").alignSelf())
        assertEquals(3, FlexChildStyle(layout_alignSelf = "baseline").alignSelf())
        assertEquals(4, FlexChildStyle(layout_alignSelf = "stretch").alignSelf())
        assertEquals(-1, FlexChildStyle(layout_alignSelf = "unknown").alignSelf())
    }

    @Test
    fun `ColorUtils pure JVM bit math and alpha clamping work accurately`() {
        assertEquals("#112233", ColorUtils.intToString(0x55112233))
        assertEquals(0xFF112233.toInt(), ColorUtils.stripAlpha(0x55112233))
        assertEquals(0x00112233, ColorUtils.withAlpha(0xFF112233.toInt(), -0.5f))
        assertEquals(0xFF112233.toInt(), ColorUtils.withAlpha(0x00112233, 2.0f))
        assertEquals(0x7F112233, ColorUtils.withAlpha(0xFF112233.toInt(), 0.5f))
        assertEquals(0x7F112233, ColorUtils.argb(0x11, 0x22, 0x33))
        assertEquals(0x33112233, ColorUtils.argb(0x33, 0x11, 0x22, 0x33))
        assertArrayEquals(intArrayOf(0x11, 0x22, 0x33), ColorUtils.rgb(0xFF112233.toInt()))
        assertEquals(
            0x33AABBCC,
            ColorUtils.byteArrToInt(byteArrayOf(0x33, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())),
        )
    }
}
