package com.xiaomi15u.irremote

import kotlin.math.abs

data class OcrTokenBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class OcrExtractionResult(
    val buttons: List<String>,
    val inferredType: DeviceType,
    val inferredName: String
)

/**
 * 端侧 OCR 识别结果纯 Kotlin 后处理器（零 Android 依赖，纯 JVM 单测可直接覆盖）：
 * - 彻底摒弃“看颜色猜模板”逻辑，绝不凭空编造照片中不存在的任何按键；
 * - 1:1 保留实体遥控器原始印字（大小写/英文缩写/数字/中文/符号组合）；
 * - 按真实物理排布（从上到下分行、同行内从左到右）还原按键顺序；
 * - 仅根据真实识别到的印字温和推断设备类型，绝不因此塞入额外按键。
 */
object OcrButtonPostProcessor {

    private val whitespaceRegex = Regex("\\s+")
    private val trimNoiseChars = charArrayOf('.', ',', ';', ':', '|', '_', '\'', '"', '`', '~', '•', '·', '。', '，', '；', '：')

    private val speakerKeywords = setOf(
        "BT", "BLUETOOTH", "OPT", "OPTICAL", "COAX", "COAXIAL", "AUX",
        "BASS", "TREBLE", "SUB", "LINE", "EQ", "PAIR", "DAC",
        "蓝牙", "光纤", "同轴", "低音", "高音", "重低音"
    )
    private val acKeywords = setOf(
        "制冷", "制热", "风速", "扫风", "除湿", "送风", "辅热",
        "TEMP", "COOL", "HEAT", "DRY", "SWING"
    )
    private val tvKeywords = setOf(
        "HDMI", "CH+", "CH-", "频道", "电视", "TV", "DTV", "ATV", "EPG", "NETFLIX", "YOUTUBE"
    )
    private val fanKeywords = setOf(
        "摇头", "自然风", "睡眠风", "强风", "弱风", "OSC", "OSCILLATE", "BREEZE"
    )
    private val lightKeywords = setOf(
        "色温", "夜灯", "暖光", "冷光", "亮度", "WARM", "COLD", "NIGHT", "DIM", "CCT"
    )
    private val projectorKeywords = setOf(
        "对焦", "梯形", "FOCUS", "KEYSTONE", "PROJ"
    )

    /**
     * 对同一 OCR 文本行内的 Element 做物理间距分析：
     * - 间距较大（如同一排三个独立实体键 "OPT   COAX   AUX"）保留为独立 token；
     * - 间距较小（如单键双词 "LINE IN" 或 "BASS +"）合并为单个按键印字。
     */
    fun mergeLineElements(elements: List<OcrTokenBox>): List<OcrTokenBox> {
        if (elements.size <= 1) return elements
        val sorted = elements.sortedWith(compareBy<OcrTokenBox> { it.left }.thenBy { it.top })
        val heights = sorted.map { (it.bottom - it.top).coerceAtLeast(1) }.sorted()
        val medianHeight = heights[heights.size / 2].toDouble()
        val mergeGapThreshold = (medianHeight * 0.75).coerceAtLeast(8.0)

        val merged = mutableListOf<OcrTokenBox>()
        var current = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val gap = (next.left - current.right).toDouble()
            val curText = current.text.trim()
            val nextText = next.text.trim()
            val isCompactSignSuffix = (nextText == "+" || nextText == "-") && gap <= medianHeight * 0.9
            val shouldMerge = gap <= mergeGapThreshold || isCompactSignSuffix

            if (shouldMerge && curText.isNotEmpty() && nextText.isNotEmpty()) {
                val isCjkBoundary = curText.last().isCjk() || nextText.first().isCjk()
                val joined = if (
                    isCjkBoundary ||
                    nextText == "+" ||
                    nextText == "-" ||
                    curText.endsWith("/") ||
                    nextText.startsWith("/")
                ) {
                    "$curText$nextText"
                } else {
                    "$curText $nextText"
                }
                current = OcrTokenBox(
                    text = joined,
                    left = minOf(current.left, next.left),
                    top = minOf(current.top, next.top),
                    right = maxOf(current.right, next.right),
                    bottom = maxOf(current.bottom, next.bottom)
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    fun extractButtons(boxes: List<OcrTokenBox>): OcrExtractionResult {
        val cleanedBoxes = boxes.mapNotNull { box ->
            val cleaned = cleanToken(box.text) ?: return@mapNotNull null
            box.copy(text = cleaned)
        }
        if (cleanedBoxes.isEmpty()) {
            return OcrExtractionResult(
                buttons = emptyList(),
                inferredType = DeviceType.CUSTOM,
                inferredName = "拍照识别遥控器"
            )
        }

        val heights = cleanedBoxes.map { (it.bottom - it.top).coerceAtLeast(1) }.sorted()
        val medianHeight = heights[heights.size / 2].toDouble()
        val rowTolerance = (medianHeight * 0.65).coerceAtLeast(8.0)

        val sortedByCenterY = cleanedBoxes.sortedWith(
            compareBy<OcrTokenBox> { (it.top + it.bottom) / 2.0 }.thenBy { it.left }
        )
        val rows = mutableListOf<MutableList<OcrTokenBox>>()
        val rowAnchorCenterYs = mutableListOf<Double>()

        for (box in sortedByCenterY) {
            val boxCenterY = (box.top + box.bottom) / 2.0
            var targetRowIndex = -1
            var bestDiff = Double.MAX_VALUE
            for (idx in rowAnchorCenterYs.indices) {
                val diff = abs(boxCenterY - rowAnchorCenterYs[idx])
                if (diff <= rowTolerance && diff < bestDiff) {
                    bestDiff = diff
                    targetRowIndex = idx
                }
            }
            if (targetRowIndex >= 0) {
                val row = rows[targetRowIndex]
                row.add(box)
                rowAnchorCenterYs[targetRowIndex] = row.map { (it.top + it.bottom) / 2.0 }.average()
            } else {
                rows.add(mutableListOf(box))
                rowAnchorCenterYs.add(boxCenterY)
            }
        }

        val orderedButtons = LinkedHashSet<String>()
        rows.forEach { row ->
            row.sortedWith(compareBy<OcrTokenBox> { it.left }.thenBy { it.top })
                .forEach { orderedButtons.add(it.text) }
        }

        val finalButtons = orderedButtons.toList()
        val inferredType = inferDeviceType(finalButtons)
        return OcrExtractionResult(
            buttons = finalButtons,
            inferredType = inferredType,
            inferredName = defaultNameForType(inferredType)
        )
    }

    internal fun cleanToken(raw: String): String? {
        val normalized = raw.trim().replace(whitespaceRegex, " ")
        if (normalized.isEmpty()) return null

        // 过滤过长说明文字 / 品牌 Slogan（长度 > 18 且含多个空格，或超长无功能符号说明句）
        if (normalized.length > 18 && normalized.count { it == ' ' } >= 2) return null
        if (normalized.length > 18 && !normalized.any { it == '+' || it == '-' || it == '/' }) return null

        val trimmed = normalized.trim(*trimNoiseChars).trim()
        if (trimmed.isEmpty()) return null

        // 必须包含至少一个字母、数字、中文汉字，或有效遥控加减符号（+ / -）
        val hasMeaningfulChar = trimmed.any { ch ->
            ch.isLetterOrDigit() || ch == '+' || ch == '-'
        }
        if (!hasMeaningfulChar) return null

        // 过滤纯重复连字符/加号横线噪声（如 "---"、"==="）
        if (trimmed.length >= 3 && trimmed.all { it == '-' || it == '+' || it == '/' || it == ' ' }) {
            return null
        }

        return trimmed
    }

    private fun inferDeviceType(buttons: List<String>): DeviceType {
        if (buttons.isEmpty()) return DeviceType.CUSTOM

        val scores = linkedMapOf(
            DeviceType.SPEAKER to 0,
            DeviceType.AC to 0,
            DeviceType.TV to 0,
            DeviceType.FAN to 0,
            DeviceType.LIGHT to 0,
            DeviceType.PROJECTOR to 0
        )

        for (btn in buttons) {
            val upper = btn.uppercase()
            if (matchesAnyKeyword(upper, speakerKeywords)) scores[DeviceType.SPEAKER] = scores.getValue(DeviceType.SPEAKER) + 1
            if (matchesAnyKeyword(upper, acKeywords)) scores[DeviceType.AC] = scores.getValue(DeviceType.AC) + 1
            if (matchesAnyKeyword(upper, tvKeywords)) scores[DeviceType.TV] = scores.getValue(DeviceType.TV) + 1
            if (matchesAnyKeyword(upper, fanKeywords)) scores[DeviceType.FAN] = scores.getValue(DeviceType.FAN) + 1
            if (matchesAnyKeyword(upper, lightKeywords)) scores[DeviceType.LIGHT] = scores.getValue(DeviceType.LIGHT) + 1
            if (matchesAnyKeyword(upper, projectorKeywords)) scores[DeviceType.PROJECTOR] = scores.getValue(DeviceType.PROJECTOR) + 1
        }

        val best = scores.maxByOrNull { it.value }
        return if (best != null && best.value > 0) best.key else DeviceType.CUSTOM
    }

    private fun matchesAnyKeyword(upperText: String, keywords: Set<String>): Boolean {
        val parts = upperText.split(' ', '/', '+', '-', '_').filter { it.isNotEmpty() }
        for (kw in keywords) {
            val isShortAscii = kw.length <= 3 && kw.all { it in 'A'..'Z' }
            if (isShortAscii) {
                if (upperText == kw || parts.any { it == kw }) return true
            } else {
                if (upperText.contains(kw)) return true
            }
        }
        return false
    }

    private fun Char.isCjk(): Boolean = this in '\u4E00'..'\u9FFF'

    private fun defaultNameForType(type: DeviceType): String = when (type) {
        DeviceType.SPEAKER -> "音箱遥控器"
        DeviceType.AC -> "空调遥控器"
        DeviceType.TV -> "电视遥控器"
        DeviceType.FAN -> "风扇遥控器"
        DeviceType.LIGHT -> "灯光遥控器"
        DeviceType.PROJECTOR -> "投影仪遥控器"
        DeviceType.CUSTOM -> "拍照识别遥控器"
    }
}
