package com.xiaomi15u.irremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrButtonPostProcessorTest {

    @Test
    fun speakerRemote_preservesOriginalLabels_sortsPhysically_andNeverHallucinatesDpad() {
        // 故意乱序输入音箱遥控器真实英文印字，模拟 ML Kit 块级乱序返回
        val shuffledBoxes = listOf(
            OcrTokenBox("VOL-", left = 220, top = 420, right = 300, bottom = 460),
            OcrTokenBox("AUX", left = 320, top = 122, right = 390, bottom = 160),
            OcrTokenBox("TREBLE+", left = 60, top = 320, right = 180, bottom = 360),
            OcrTokenBox("OPT", left = 40, top = 120, right = 110, bottom = 160),
            OcrTokenBox("MUTE", left = 40, top = 422, right = 120, bottom = 462),
            OcrTokenBox("BASS-", left = 220, top = 220, right = 310, bottom = 260),
            OcrTokenBox("BT", left = 230, top = 118, right = 290, bottom = 158),
            OcrTokenBox("VOL+", left = 130, top = 418, right = 210, bottom = 458),
            OcrTokenBox("COAX", left = 130, top = 124, right = 210, bottom = 164),
            OcrTokenBox("TREBLE-", left = 220, top = 322, right = 340, bottom = 362),
            OcrTokenBox("BASS+", left = 60, top = 218, right = 150, bottom = 258)
        )

        val result = OcrButtonPostProcessor.extractButtons(shuffledBoxes)

        assertEquals(
            listOf(
                "OPT", "COAX", "BT", "AUX",
                "BASS+", "BASS-",
                "TREBLE+", "TREBLE-",
                "MUTE", "VOL+", "VOL-"
            ),
            result.buttons
        )
        assertEquals(DeviceType.SPEAKER, result.inferredType)

        val forbiddenDpad = listOf("方向上", "方向下", "方向左", "方向右", "确认")
        forbiddenDpad.forEach { dpad ->
            assertFalse("绝不能凭空编造 $dpad", dpad in result.buttons)
        }
    }

    @Test
    fun mixedChineseEnglish_filtersLongSloganAndPunctuationNoise_andDeduplicates() {
        val boxes = listOf(
            OcrTokenBox("EDIFIER STUDIO MONITOR WIRELESS REMOTE CONTROL", 10, 10, 480, 45),
            OcrTokenBox("...", 20, 60, 50, 80),
            OcrTokenBox("---", 60, 60, 120, 80),
            OcrTokenBox("电源", 30, 100, 100, 140),
            OcrTokenBox("  LINE   IN  ", 150, 102, 260, 142),
            OcrTokenBox("静音", 30, 200, 100, 240),
            OcrTokenBox("LINE IN", 150, 202, 260, 242), // 重复印字应去重
            OcrTokenBox("制冷", 280, 200, 350, 240),
            OcrTokenBox("温度+", 30, 300, 110, 340),
            OcrTokenBox("温度-", 150, 300, 230, 340)
        )

        val result = OcrButtonPostProcessor.extractButtons(boxes)

        assertEquals(
            listOf("电源", "LINE IN", "静音", "制冷", "温度+", "温度-"),
            result.buttons
        )
    }

    @Test
    fun emptyInput_returnsEmptyButtons_neverFallsBackToFakeTemplate() {
        val result = OcrButtonPostProcessor.extractButtons(emptyList())

        assertTrue(result.buttons.isEmpty())
        assertEquals(DeviceType.CUSTOM, result.inferredType)
    }

    @Test
    fun mergeLineElements_splitsWideRowButtons_andJoinsTightPhrase() {
        val rowElements = listOf(
            OcrTokenBox("LINE", left = 20, top = 100, right = 90, bottom = 136),
            OcrTokenBox("IN", left = 100, top = 100, right = 136, bottom = 136),
            OcrTokenBox("OPT", left = 240, top = 100, right = 300, bottom = 136),
            OcrTokenBox("BASS", left = 400, top = 100, right = 475, bottom = 136),
            OcrTokenBox("+", left = 482, top = 100, right = 502, bottom = 136)
        )

        val merged = OcrButtonPostProcessor.mergeLineElements(rowElements)
        assertEquals(listOf("LINE IN", "OPT", "BASS+"), merged.map { it.text })
    }

    @Test
    fun mergeLineElements_joinsCjkCharactersWithoutSpaces_andInfersAcType() {
        val row1 = OcrButtonPostProcessor.mergeLineElements(
            listOf(
                OcrTokenBox("电", left = 20, top = 40, right = 50, bottom = 76),
                OcrTokenBox("源", left = 54, top = 40, right = 84, bottom = 76),
                OcrTokenBox("音", left = 220, top = 40, right = 250, bottom = 76),
                OcrTokenBox("量", left = 254, top = 40, right = 284, bottom = 76),
                OcrTokenBox("+", left = 288, top = 42, right = 308, bottom = 74)
            )
        )
        val row2 = OcrButtonPostProcessor.mergeLineElements(
            listOf(
                OcrTokenBox("制", left = 20, top = 140, right = 50, bottom = 176),
                OcrTokenBox("冷", left = 54, top = 140, right = 84, bottom = 176),
                OcrTokenBox("风", left = 220, top = 140, right = 250, bottom = 176),
                OcrTokenBox("速", left = 254, top = 140, right = 284, bottom = 176)
            )
        )

        assertEquals(listOf("电源", "音量+"), row1.map { it.text })
        assertEquals(listOf("制冷", "风速"), row2.map { it.text })

        val extracted = OcrButtonPostProcessor.extractButtons(row2 + row1)
        assertEquals(listOf("电源", "音量+", "制冷", "风速"), extracted.buttons)
        assertEquals(DeviceType.AC, extracted.inferredType)
    }
}
