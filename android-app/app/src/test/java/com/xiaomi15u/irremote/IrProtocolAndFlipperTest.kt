package com.xiaomi15u.irremote

import org.junit.Assert.*
import org.junit.Test

class IrProtocolAndFlipperTest {
    private val nec = NecProtocolDecoder
    private val header = "Filetype: IR signals file\nVersion: 1\n"

    @Test fun standardWireOrderAndRoundTrip() {
        // 0x01, 0xFE, 0x12, 0xED，逐字节低位在前
        val expected = mutableListOf(9000, 4500)
        for (bit in "10000000" + "01111111" + "01001000" + "10110111") {
            expected.add(560)
            expected.add(if (bit == '1') 1690 else 560)
        }
        expected.add(560)
        val raw = nec.encodeNecToRaw(1, 0x12)
        assertArrayEquals(expected.toIntArray(), raw)
        assertEquals(NecProtocolDecoder.Code(1, 0x12, false), nec.decode(raw))
        assertEquals("NEC · Addr 0x00FF · Cmd 0x12", (nec.decode(
            nec.encodeNecToRaw(255, 0x12)) as NecProtocolDecoder.Code).label)
    }

    @Test fun extendedRoundTrip() {
        for (addr in listOf(0x1234, 0xffff)) {
            for (cmd in listOf(0, 0x80, 255)) {
                assertEquals(NecProtocolDecoder.Code(addr, cmd, true),
                    nec.decode(nec.encodeNecToRaw(addr, cmd)))
            }
        }
    }

    @Test fun timingRepeatAndCorruptFrames() {
        assertSame(NecProtocolDecoder.Repeat, nec.decode(intArrayOf(9000, 2250, 560)))
        assertNull(nec.decode(intArrayOf(9000, 4500, 560)))
        val raw = nec.encodeNecToRaw(1, 0)
        assertNotNull(nec.decode(raw + 15000))
        assertNotNull(nec.decode(raw.clone().apply { this[0] = 6750; this[2] = 700 }))
        assertNull(nec.decode(raw.clone().apply { this[0] = 6749 }))
        assertNull(nec.decode(raw.clone().apply { this[2] = 701 }))
        assertNull(nec.decode(raw.clone().apply { this[51] = 560 }))
        assertNull(nec.decode(raw.copyOf(66)))
        assertNull(nec.decode(intArrayOf()))
    }

    @Test fun mixedLibrary() {
        val result = FlipperIrParser.parse(header + """
            #
            name: 风扇
            type: raw
            frequency: 40000
            duty_cycle: 0.33
            data: 800  400 800
            #
            name: Power
            type: parsed
            protocol: NEC
            address: FF 00 00 00
            command: 12 00 00 00
            #
            name: Next
            type: parsed
            protocol: RC5
            #
            name: bad
            type: raw
            frequency: 38000
            data: -1 x
            #
            name: Ext
            type: parsed
            protocol: NECext
            address: 34 12 00 00
            command: a5
        """.trimIndent())
        assertEquals(1, result.skippedUnsupported)
        assertEquals(1, result.invalid)
        val (fan, power, ext) = result.buttons
        assertEquals("风扇", fan.name)
        assertEquals(40000, fan.freqHz)
        assertArrayEquals(intArrayOf(800, 400, 800), fan.rawUs)
        assertEquals(38000, power.freqHz)
        assertArrayEquals(nec.encodeNecToRaw(255, 0x12), power.rawUs)
        assertEquals(NecProtocolDecoder.Code(0x1234, 0xa5, true), nec.decode(ext.rawUs))
    }

    @Test fun flipperExplicitZeroHighByteIsPreserved() {
        val signal = FlipperIrParser.parse(header +
            "#\nname: X\ntype: parsed\nprotocol: NECext\naddress: 34 12 00 00\ncommand: 12 00 00 00"
        ).buttons.single()
        assertEquals(listOf(17, 20), (16..31).filter { signal.rawUs[3 + 2 * it] == 1690 })
    }

    @Test fun flipperFullCommandAndLowExtendedAddress() {
        val signal = FlipperIrParser.parse(header +
            "#\nname: X\ntype: parsed\nprotocol: NECext\naddress: 02 00 00 00\ncommand: 01 80 00 00"
        ).buttons.single()
        assertEquals("0x8001", signal.code?.commandHex)
        val ones = (0..31).filter { signal.rawUs[3 + 2 * it] == 1690 }
        assertEquals(listOf(1, 16, 31), ones)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectUnknownVersion() {
        FlipperIrParser.parse(header.replace("1", "2"))
    }

    @Test
    fun remoteLayoutPreservesAllButtonsWithoutDuplicates() {
        for (type in DeviceType.entries) {
            val btns = type.presetButtons.mapIndexed { idx, name ->
                SavedIrButton(id = "${type.name}_$idx", name = name)
            }
            val spec = RemoteLayoutEngine.buildLayout(btns)
            val flattened = buildList {
                spec.powerButton?.let { add(it) }
                spec.topRightButton?.let { add(it) }
                addAll(spec.numpadButtons)
                spec.rockers.forEach {
                    add(it.plusButton)
                    add(it.minusButton)
                }
                spec.centerBetweenRockers?.let { add(it) }
                spec.dpad?.let {
                    add(it.up); add(it.down); add(it.left); add(it.right)
                    it.ok?.let { ok -> add(ok) }
                    it.topLeft?.let { b -> add(b) }
                    it.topRight?.let { b -> add(b) }
                    it.bottomLeft?.let { b -> add(b) }
                    it.bottomRight?.let { b -> add(b) }
                }
                addAll(spec.colorRow)
                addAll(spec.mediaRow)
                addAll(spec.gridButtons)
            }
            assertEquals("Button count mismatch for ${type.name}", btns.size, flattened.size)
            assertEquals("Button IDs mismatch for ${type.name}", btns.map { it.id }.toSet(), flattened.map { it.id }.toSet())
        }
    }

    @Test
    fun speakerLayoutGroupsPowerMuteVolumeAndMedia() {
        val btns = DeviceType.SPEAKER.presetButtons.mapIndexed { idx, name ->
            SavedIrButton(id = "s_$idx", name = name)
        }
        val spec = RemoteLayoutEngine.buildLayout(btns)
        assertEquals("电源", spec.powerButton?.name)
        assertEquals("静音", spec.topRightButton?.name)
        assertEquals(1, spec.rockers.size)
        assertEquals("音量", spec.rockers.single().label)
        assertEquals(3, spec.mediaRow.size)
        assertEquals(listOf("蓝牙", "光纤"), spec.gridButtons.map { it.name })
    }
}
