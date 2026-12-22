package com.xiaomi15u.irremote

/**
 * 将设备的按键列表智能划分为实体遥控器分区：
 * 1. 顶部电源键（圆形红键）+ 辅助键（静音/信号源等）
 * 2. 可折叠 3x4 数字拨号盘（1-9、指南/0/更多）
 * 3. 竖向双头大胶囊 Rocker（音量+/-、频道+/-、温度+/-、亮度+/-）
 * 4. 圆形十字方向盘 D-Pad（上/下/左/右 + 中心确认键）
 * 5. 四色彩色横排条（红/绿/黄/蓝）
 * 6. 媒体控制条（上一曲 / 播放 / 暂停 / 下一曲）
 * 7. 其余常规实体按键网格
 * 保证所有按键不丢、不重，完全兼容旧版数据与自定义/导入按键。
 */
data class RockerPair(
    val label: String,
    val plusButton: SavedIrButton,
    val minusButton: SavedIrButton
)

data class DPadGroup(
    val up: SavedIrButton,
    val down: SavedIrButton,
    val left: SavedIrButton,
    val right: SavedIrButton,
    val ok: SavedIrButton?
)

data class RemoteLayoutSpec(
    val powerButton: SavedIrButton?,
    val topRightButton: SavedIrButton?,
    val numpadButtons: List<SavedIrButton>,
    val rockers: List<RockerPair>,
    val dpad: DPadGroup?,
    val colorRow: List<SavedIrButton>,
    val mediaRow: List<SavedIrButton>,
    val gridButtons: List<SavedIrButton>
)

object RemoteLayoutEngine {

    private val rockerPairsSpec = listOf(
        Triple("音量", listOf("音量+", "音量加", "VOL+", "VOL_UP"), listOf("音量-", "音量减", "VOL-", "VOL_DOWN")),
        Triple("频道", listOf("频道+", "频道加", "CH+", "CH_UP"), listOf("频道-", "频道减", "CH-", "CH_DOWN")),
        Triple("温度", listOf("温度+", "温度加", "TEMP+"), listOf("温度-", "温度减", "TEMP-")),
        Triple("亮度", listOf("亮度+", "亮度加", "BRIGHT+"), listOf("亮度-", "亮度减", "BRIGHT-"))
    )

    private val numpadOrder = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "指南", "0", "更多")

    fun buildLayout(buttons: List<SavedIrButton>): RemoteLayoutSpec {
        val usedIds = mutableSetOf<String>()

        val power = buttons.firstOrNull { isPowerName(it.name) }
        if (power != null) usedIds += power.id

        val topRight = buttons.firstOrNull {
            it.id !in usedIds && isTopRightAuxName(it.name)
        }
        if (topRight != null) usedIds += topRight.id

        // 3x4 数字区：至少匹配到 6 个数字键才归为独立数字键盘
        val digitMatches = numpadOrder.mapNotNull { key ->
            buttons.firstOrNull { b ->
                b.id !in usedIds && (
                    b.name.equals(key, ignoreCase = true) ||
                        (key == "指南" && (b.name.equals("Guide", ignoreCase = true) || b.name.equals("List", ignoreCase = true))) ||
                        (key == "更多" && (b.name == "..." || b.name.equals("More", ignoreCase = true)))
                    )
            }
        }.distinctBy { it.id }
        val numpadButtons = if (digitMatches.count { it.name.length == 1 && it.name[0].isDigit() } >= 6) {
            digitMatches.also { list -> list.forEach { usedIds += it.id } }
        } else {
            emptyList()
        }

        // 竖向大胶囊 Rocker
        val rockers = mutableListOf<RockerPair>()
        for ((label, plusKeys, minusKeys) in rockerPairsSpec) {
            val plus = buttons.firstOrNull { b ->
                b.id !in usedIds && plusKeys.any { b.name.equals(it, ignoreCase = true) }
            }
            val minus = buttons.firstOrNull { b ->
                b.id !in usedIds && b.id != plus?.id && minusKeys.any { b.name.equals(it, ignoreCase = true) }
            }
            if (plus != null && minus != null) {
                usedIds += plus.id
                usedIds += minus.id
                rockers += RockerPair(label, plus, minus)
            }
        }

        // 圆形十字方向盘 D-Pad（必须凑齐 上/下/左/右 四键）
        val up = buttons.firstOrNull { it.id !in usedIds && isUpName(it.name) }
        val down = buttons.firstOrNull { it.id !in usedIds && it.id != up?.id && isDownName(it.name) }
        val left = buttons.firstOrNull { it.id !in usedIds && it.id != up?.id && it.id != down?.id && isLeftName(it.name) }
        val right = buttons.firstOrNull {
            it.id !in usedIds && it.id != up?.id && it.id != down?.id && it.id != left?.id && isRightName(it.name)
        }
        val dpad = if (up != null && down != null && left != null && right != null) {
            usedIds += up.id
            usedIds += down.id
            usedIds += left.id
            usedIds += right.id
            val ok = buttons.firstOrNull { it.id !in usedIds && isOkName(it.name) }
            if (ok != null) usedIds += ok.id
            DPadGroup(up = up, down = down, left = left, right = right, ok = ok)
        } else {
            null
        }

        // 四色横排条（红/绿/黄/蓝）
        val red = buttons.firstOrNull { it.id !in usedIds && isRedName(it.name) }
        val green = buttons.firstOrNull { it.id !in usedIds && it.id != red?.id && isGreenName(it.name) }
        val yellow = buttons.firstOrNull { it.id !in usedIds && it.id != red?.id && it.id != green?.id && isYellowName(it.name) }
        val blue = buttons.firstOrNull {
            it.id !in usedIds && it.id != red?.id && it.id != green?.id && it.id != yellow?.id && isBlueName(it.name)
        }
        val colorCandidates = listOfNotNull(red, green, yellow, blue)
        val colorRow = if (colorCandidates.size >= 3) {
            colorCandidates.also { row -> row.forEach { usedIds += it.id } }
        } else {
            emptyList()
        }

        // 媒体控制条
        val prevBtn = buttons.firstOrNull { it.id !in usedIds && isPrevName(it.name) }
        val playBtn = buttons.firstOrNull { it.id !in usedIds && it.id != prevBtn?.id && isPlayName(it.name) }
        val pauseBtn = buttons.firstOrNull {
            it.id !in usedIds && it.id != prevBtn?.id && it.id != playBtn?.id && isPauseOnlyName(it.name)
        }
        val nextBtn = buttons.firstOrNull {
            it.id !in usedIds && it.id != prevBtn?.id && it.id != playBtn?.id && it.id != pauseBtn?.id && isNextName(it.name)
        }
        val mediaCandidates = listOfNotNull(prevBtn, playBtn, pauseBtn, nextBtn)
        val mediaRow = if (mediaCandidates.size >= 2) {
            mediaCandidates.also { row -> row.forEach { usedIds += it.id } }
        } else {
            emptyList()
        }

        val gridButtons = buttons.filter { it.id !in usedIds }
        return RemoteLayoutSpec(
            powerButton = power,
            topRightButton = topRight,
            numpadButtons = numpadButtons,
            rockers = rockers,
            dpad = dpad,
            colorRow = colorRow,
            mediaRow = mediaRow,
            gridButtons = gridButtons
        )
    }

    fun isPowerName(name: String): Boolean =
        name.contains("电源") || name.contains("开关") || name.equals("Power", ignoreCase = true)

    fun isTopRightAuxName(name: String): Boolean =
        name.contains("静音") || name.equals("Mute", ignoreCase = true) ||
            name.contains("信号源") || name.contains("输入") || name.contains("定时")

    private fun isUpName(name: String): Boolean =
        name == "上" || name == "方向上" || name.equals("Up", ignoreCase = true)

    private fun isDownName(name: String): Boolean =
        name == "下" || name == "方向下" || name.equals("Down", ignoreCase = true)

    private fun isLeftName(name: String): Boolean =
        name == "左" || name == "方向左" || name.equals("Left", ignoreCase = true)

    private fun isRightName(name: String): Boolean =
        name == "右" || name == "方向右" || name.equals("Right", ignoreCase = true)

    private fun isOkName(name: String): Boolean =
        name.contains("确认") || name.equals("OK", ignoreCase = true) || name.equals("Enter", ignoreCase = true)

    fun isRedName(name: String): Boolean = name == "红键" || name == "红" || name.equals("Red", ignoreCase = true)
    fun isGreenName(name: String): Boolean = name == "绿键" || name == "绿" || name.equals("Green", ignoreCase = true)
    fun isYellowName(name: String): Boolean = name == "黄键" || name == "黄" || name.equals("Yellow", ignoreCase = true)
    fun isBlueName(name: String): Boolean = name == "蓝键" || name == "蓝" || name.equals("Blue", ignoreCase = true)

    private fun isPrevName(name: String): Boolean =
        name.contains("上一曲") || name.contains("上一首") || name.equals("Prev", ignoreCase = true)

    private fun isPlayName(name: String): Boolean =
        name.contains("播放") || name.equals("Play", ignoreCase = true)

    private fun isPauseOnlyName(name: String): Boolean =
        name == "暂停" || name.equals("Pause", ignoreCase = true)

    private fun isNextName(name: String): Boolean =
        name.contains("下一曲") || name.contains("下一首") || name.equals("Next", ignoreCase = true)

    fun iconForButton(name: String): String = when {
        isPowerName(name) -> "⏻"
        name.contains("静音") || name.equals("Mute", ignoreCase = true) -> "🔇"
        name.contains("音量+") || name.contains("音量加") -> "🔊"
        name.contains("音量-") || name.contains("音量减") -> "🔉"
        name.contains("上一") -> "⏮"
        name.contains("下一") -> "⏭"
        name.contains("播放") || name.contains("暂停") -> "⏯"
        name.contains("主页") || name.equals("Home", ignoreCase = true) -> "⌂"
        name.contains("返回") || name.equals("Back", ignoreCase = true) -> "↩"
        name.contains("确认") || name.equals("OK", ignoreCase = true) -> "✓"
        name.contains("菜单") || name.contains("设置") || name.equals("Menu", ignoreCase = true) -> "☰"
        name.contains("制冷") -> "❄"
        name.contains("制热") -> "☀"
        name.contains("风速") || name.contains("扫风") || name.contains("摇头") -> "〰"
        name.contains("定时") -> "⏱"
        name.contains("睡眠") || name.contains("夜灯") -> "☾"
        name.contains("冷光") || name.contains("暖光") || name.contains("亮度") -> "☀"
        name.contains("蓝牙") -> "ᛒ"
        name.contains("光纤") || name.contains("同轴") || name.contains("信号源") -> "⇄"
        name.contains("对焦") -> "◎"
        name.contains("模式") -> "◈"
        else -> "●"
    }
}
