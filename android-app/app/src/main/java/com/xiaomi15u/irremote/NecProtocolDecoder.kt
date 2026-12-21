package com.xiaomi15u.irremote

object NecProtocolDecoder {
    const val FREQUENCY_HZ = 38_000

    sealed class Frame
    object Repeat : Frame()
    data class Code(val address: Int, val command: Int, val extended: Boolean) : Frame() {
        val protocol get() = if (extended) "NECext" else "NEC"
        val addressHex get() = "0x%04X".format(address)
        val commandHex get() = if (command <= 255) "0x%02X".format(command) else "0x%04X".format(command)
        val label get() = "$protocol · Addr $addressHex · Cmd $commandHex"
    }

    private fun Int.matchesUs(us: Int) = this in (us * 3 + 3) / 4..us * 5 / 4

    fun decode(rawUs: IntArray): Frame? {
        // 部分接收器会附带最后一段空闲时间。
        val size = if (rawUs.size % 2 == 0 && rawUs.lastOrNull()?.let { it > 0 } == true)
            rawUs.size - 1 else rawUs.size
        if (size != 3 && size != 67) return null
        if (!rawUs[0].matchesUs(9000) || !rawUs[size - 1].matchesUs(560)) return null
        if (size == 3) return if (rawUs[1].matchesUs(2250)) Repeat else null
        if (!rawUs[1].matchesUs(4500)) return null

        var bits = 0
        for (i in 0 until 32) {
            if (!rawUs[2 + i * 2].matchesUs(560)) return null
            val space = rawUs[3 + i * 2]
            if (space.matchesUs(1690)) bits = bits or (1 shl i)
            else if (!space.matchesUs(560)) return null
        }
        val command = (bits ushr 16) and 255
        if ((bits ushr 24) != (command xor 255)) return null
        val low = bits and 255
        val extended = ((bits ushr 8) and 255) != (low xor 255)
        return Code(if (extended) bits and 0xffff else low, command, extended)
    }

    fun encodeNecToRaw(address: Int, command: Int): IntArray {
        require(command in 0..255)
        return encodeNecToRaw(address, command, address > 255, false)
    }

    // Flipper 可显式指定低地址的 NECext，也可携带完整的 16 位命令字。
    internal fun encodeNecToRaw(
        address: Int, command: Int, extended: Boolean, fullCommand: Boolean
    ): IntArray {
        val max = if (extended) 0xffff else 255
        require(address in 0..max && command in 0..(if (fullCommand) max else 255))
        fun paired(byte: Int) = byte or ((byte xor 255) shl 8)
        val addr = if (extended) address else paired(address)
        val cmd = if (fullCommand) command else paired(command)
        val bits = addr or (cmd shl 16)
        return IntArray(67) { i ->
            when {
                i == 0 -> 9000
                i == 1 -> 4500
                i % 2 == 0 -> 560
                (bits ushr ((i - 3) / 2)) and 1 == 1 -> 1690
                else -> 560
            }
        }
    }
}
