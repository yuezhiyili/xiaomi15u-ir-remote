package com.xiaomi15u.irremote

object FlipperIrParser {
    data class Signal(
        val name: String,
        val freqHz: Int,
        val rawUs: IntArray,
        val code: NecProtocolDecoder.Code? = NecProtocolDecoder.decode(rawUs) as? NecProtocolDecoder.Code
    )

    data class ImportResult(val buttons: List<Signal>, val skippedUnsupported: Int, val invalid: Int)

    private val spaces = Regex("\\s+")
    private val hexByte = Regex("[0-9a-fA-F]{2}")

    fun parse(text: String): ImportResult {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() }.iterator()
        require(lines.nextOrNull() == "Filetype: IR signals file" && lines.nextOrNull() == "Version: 1") {
            "请选择 Version 1 的 Flipper 红外文件"
        }
        val buttons = mutableListOf<Signal>()
        var unsupported = 0
        var invalid = 0
        val fields = mutableMapOf<String, String>()
        fun finish() {
            if (fields.isEmpty()) return
            val protocol = fields["protocol"]
            if (fields["type"] == "parsed" && !protocol.isNullOrBlank() &&
                protocol != "NEC" && protocol != "NECext") {
                unsupported++
            } else {
                val signal = parseSignal(fields)
                if (signal == null) invalid++ else buttons.add(signal)
            }
            fields.clear()
        }
        for (line in lines) {
            if (line.startsWith('#')) {
                finish()
            } else {
                val key = line.substringBefore(':').trim()
                if (key == "name" && "name" in fields) finish()
                fields[key] = line.substringAfter(':', "").trim()
            }
        }
        finish()
        return ImportResult(buttons, unsupported, invalid)
    }

    private fun Iterator<String>.nextOrNull() = if (hasNext()) next() else null

    private fun parseSignal(fields: Map<String, String>): Signal? {
        val name = fields["name"]?.takeIf { it.isNotBlank() } ?: return null
        return when (fields["type"]) {
            "raw" -> {
                val freq = fields["frequency"]?.toIntOrNull() ?: return null
                if (freq <= 0) return null
                val data = fields["data"]?.split(spaces) ?: return null
                var total = 0L
                val raw = IntArray(data.size) { i ->
                    val us = data[i].toIntOrNull() ?: return null
                    total += us
                    if (us <= 0 || total >= 2_000_000L) return null
                    us
                }
                Signal(name, freq, raw)
            }
            "parsed" -> {
                val extended = when (fields["protocol"]) {
                    "NEC" -> false
                    "NECext" -> true
                    else -> return null
                }
                val addr = readWord(fields["address"], extended) ?: return null
                val command = fields["command"] ?: return null
                val cmd = readWord(command, extended) ?: return null
                val fullCommand = extended && command.length > 2
                val raw = NecProtocolDecoder.encodeNecToRaw(addr, cmd, extended, fullCommand)
                Signal(name, NecProtocolDecoder.FREQUENCY_HZ, raw, NecProtocolDecoder.Code(addr, cmd, extended))
            }
            else -> null
        }
    }

    private fun readWord(value: String?, extended: Boolean): Int? {
        val bytes = value?.split(spaces, limit = 5) ?: return null
        if (bytes.size > 4 || !bytes.all { hexByte.matches(it) }) return null
        if (bytes.drop(if (extended) 2 else 1).any { it != "00" }) return null
        return bytes.first().toInt(16) or ((bytes.getOrNull(1)?.toInt(16) ?: 0) shl 8)
    }
}
