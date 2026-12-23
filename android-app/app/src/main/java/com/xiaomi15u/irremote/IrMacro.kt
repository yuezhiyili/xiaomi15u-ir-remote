package com.xiaomi15u.irremote

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 跨设备场景宏的单步动作定义。
 * [delayAfterMs] 有效范围为 0..10000 毫秒；[deviceName] 与 [buttonName] 作为设备/按键被删后的展示回退快照。
 */
data class MacroStep(
    val id: String,
    val deviceId: String,
    val buttonId: String,
    val delayAfterMs: Int = 500,
    val deviceName: String = "",
    val buttonName: String = ""
) {
    val clampedDelayAfterMs: Int
        get() = clampDelayMs(delayAfterMs)

    companion object {
        const val MIN_DELAY_MS: Int = 0
        const val MAX_DELAY_MS: Int = 10_000

        fun clampDelayMs(ms: Int): Int = ms.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
    }
}

/**
 * 跨设备一键场景宏定义。
 */
data class IrMacro(
    val id: String,
    val name: String,
    val iconBadge: String = "⚡",
    val steps: List<MacroStep> = emptyList()
)

/**
 * 场景宏独立持久化仓库：
 * - 独立落盘至 `ir_macros_v1.json`，绝对不触碰 `ir_devices_v2.json`；
 * - 使用临时文件 + `Files.move(..., REPLACE_EXISTING)` 保证原子覆盖写入（兼容 Android minSdk 29 与 Windows JVM）；
 * - 采用纯 Kotlin JSON 读写，避免纯 JVM 单测下 `org.json` 未 mock 问题。
 */
class IrMacroRepository(private val filesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val macrosFile: File = File(filesDir, FILE_NAME)

    fun loadMacros(): List<IrMacro> {
        if (!macrosFile.exists()) return emptyList()
        return runCatching {
            val raw = macrosFile.readText(Charsets.UTF_8)
            parseMacrosJson(raw)
        }.getOrDefault(emptyList())
    }

    fun saveMacros(macros: List<IrMacro>) {
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        val json = serializeMacrosJson(macros)
        val tmp = File(filesDir, "$FILE_NAME.part")
        tmp.writeText(json, Charsets.UTF_8)
        Files.move(tmp.toPath(), macrosFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        const val FILE_NAME: String = "ir_macros_v1.json"

        internal fun serializeMacrosJson(macros: List<IrMacro>): String = buildString {
            append("[\n")
            macros.forEachIndexed { mIdx, macro ->
                append("  {\n")
                append("    \"id\": ").append(jsonString(macro.id)).append(",\n")
                append("    \"name\": ").append(jsonString(macro.name)).append(",\n")
                append("    \"iconBadge\": ").append(jsonString(macro.iconBadge.ifBlank { "⚡" })).append(",\n")
                append("    \"steps\": [")
                if (macro.steps.isNotEmpty()) {
                    append('\n')
                    macro.steps.forEachIndexed { sIdx, step ->
                        append("      {\n")
                        append("        \"id\": ").append(jsonString(step.id)).append(",\n")
                        append("        \"deviceId\": ").append(jsonString(step.deviceId)).append(",\n")
                        append("        \"buttonId\": ").append(jsonString(step.buttonId)).append(",\n")
                        append("        \"delayAfterMs\": ").append(MacroStep.clampDelayMs(step.delayAfterMs)).append(",\n")
                        append("        \"deviceName\": ").append(jsonString(step.deviceName)).append(",\n")
                        append("        \"buttonName\": ").append(jsonString(step.buttonName)).append("\n")
                        append("      }")
                        if (sIdx < macro.steps.lastIndex) append(',')
                        append('\n')
                    }
                    append("    ")
                }
                append("]\n")
                append("  }")
                if (mIdx < macros.lastIndex) append(',')
                append('\n')
            }
            append("]\n")
        }

        internal fun parseMacrosJson(raw: String): List<IrMacro> {
            val root = MinimalJsonParser(raw).parseValue() as? List<*> ?: return emptyList()
            val result = ArrayList<IrMacro>(root.size)
            for (item in root) {
                val obj = item as? Map<*, *> ?: continue
                val id = obj["id"] as? String ?: continue
                val name = obj["name"] as? String ?: continue
                val iconBadge = (obj["iconBadge"] as? String)?.ifBlank { "⚡" } ?: "⚡"
                val stepsRaw = obj["steps"] as? List<*> ?: emptyList<Any?>()
                val steps = ArrayList<MacroStep>(stepsRaw.size)
                for (stepItem in stepsRaw) {
                    val sObj = stepItem as? Map<*, *> ?: continue
                    val stepId = sObj["id"] as? String ?: continue
                    val deviceId = sObj["deviceId"] as? String ?: continue
                    val buttonId = sObj["buttonId"] as? String ?: continue
                    val delayNum = (sObj["delayAfterMs"] as? Number)?.toInt() ?: 500
                    val deviceName = sObj["deviceName"] as? String ?: ""
                    val buttonName = sObj["buttonName"] as? String ?: ""
                    steps.add(
                        MacroStep(
                            id = stepId,
                            deviceId = deviceId,
                            buttonId = buttonId,
                            delayAfterMs = MacroStep.clampDelayMs(delayNum),
                            deviceName = deviceName,
                            buttonName = buttonName
                        )
                    )
                }
                result.add(
                    IrMacro(
                        id = id,
                        name = name,
                        iconBadge = iconBadge,
                        steps = steps
                    )
                )
            }
            return result
        }

        internal fun jsonString(value: String): String = buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            append("\\u")
                            append(ch.code.toString(16).padStart(4, '0'))
                        } else {
                            append(ch)
                        }
                    }
                }
            }
            append('"')
        }
    }
}

/**
 * 极简 RFC 8259 JSON 解析器（仅依赖 Kotlin 标准库，用于场景宏本地落盘读取）。
 */
internal class MinimalJsonParser(private val text: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= text.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (text[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expectLiteral("true"); true }
            'f' -> { expectLiteral("false"); false }
            'n' -> { expectLiteral("null"); null }
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected char '${text[pos]}' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        skipWhitespace()
        val map = LinkedHashMap<String, Any?>()
        if (pos < text.length && text[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (pos >= text.length || text[pos] != ':') {
                throw IllegalArgumentException("Expected ':' at $pos")
            }
            pos++
            map[key] = parseValue()
            skipWhitespace()
            if (pos >= text.length) throw IllegalArgumentException("Unterminated object")
            when (text[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        skipWhitespace()
        val list = ArrayList<Any?>()
        if (pos < text.length && text[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            if (pos >= text.length) throw IllegalArgumentException("Unterminated array")
            when (text[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        if (pos >= text.length || text[pos] != '"') {
            throw IllegalArgumentException("Expected '\"' at $pos")
        }
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= text.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = text[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) throw IllegalArgumentException("Invalid unicode escape")
                            val hex = text.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = pos
        if (text[pos] == '-') pos++
        while (pos < text.length && text[pos] in '0'..'9') pos++
        var isFloat = false
        if (pos < text.length && text[pos] == '.') {
            isFloat = true
            pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        val numStr = text.substring(start, pos)
        return if (isFloat) numStr.toDouble() else numStr.toLong()
    }

    private fun expectLiteral(literal: String) {
        if (!text.startsWith(literal, pos)) {
            throw IllegalArgumentException("Expected '$literal' at $pos")
        }
        pos += literal.length
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
            pos++
        }
    }
}
