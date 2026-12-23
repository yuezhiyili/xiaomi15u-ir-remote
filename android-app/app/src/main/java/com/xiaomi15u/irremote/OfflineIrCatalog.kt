package com.xiaomi15u.irremote

import java.util.UUID

/**
 * 离线码库中的单个按键定义。
 */
data class CatalogKeySpec(
    val name: String,
    val command: Int,
    val isQuickTest: Boolean = false
)

/**
 * 内置离线品牌遥控器模板。
 */
data class CatalogPreset(
    val id: String,
    val name: String,
    val brand: String,
    val type: DeviceType,
    val address: Int,
    val extended: Boolean,
    val description: String,
    val keys: List<CatalogKeySpec>
) {
    val protocol: String get() = if (extended) "NECext" else "NEC"
    val addressHex: String get() = "0x%04X".format(address)
}

/**
 * 内置 6 套常见公开标准 NEC / NECext 离线码库。
 * 严格使用四参 NecProtocolDecoder.encodeNecToRaw(address, command, extended, fullCommand = false)，
 * 避免低地址 NECext（如 0x00BF / 0x00F0）被误判为标准 NEC。
 */
object OfflineIrCatalog {

    val presets: List<CatalogPreset> = listOf(
        CatalogPreset(
            id = "lg_oled_tv",
            name = "LG OLED / webOS 电视",
            brand = "LG",
            type = DeviceType.TV,
            address = 0x04,
            extended = false,
            description = "标准 NEC (0x0004) · 覆盖电源/音量/频道/方向导航/媒体核心键",
            keys = listOf(
                CatalogKeySpec("电源", 0x08, isQuickTest = true),
                CatalogKeySpec("静音", 0x09, isQuickTest = true),
                CatalogKeySpec("音量+", 0x02, isQuickTest = true),
                CatalogKeySpec("音量-", 0x03),
                CatalogKeySpec("频道+", 0x00),
                CatalogKeySpec("频道-", 0x01),
                CatalogKeySpec("主页", 0x7C),
                CatalogKeySpec("信号源", 0x0B),
                CatalogKeySpec("方向上", 0x40),
                CatalogKeySpec("方向下", 0x41),
                CatalogKeySpec("方向左", 0x07),
                CatalogKeySpec("方向右", 0x06),
                CatalogKeySpec("确认", 0x44),
                CatalogKeySpec("返回", 0x28),
                CatalogKeySpec("设置", 0x43),
                CatalogKeySpec("播放", 0xB0),
                CatalogKeySpec("暂停", 0xBA)
            )
        ),
        CatalogPreset(
            id = "hisense_tv",
            name = "海信 Hisense 电视",
            brand = "海信",
            type = DeviceType.TV,
            address = 0x00BF,
            extended = true,
            description = "NECext (0x00BF) · 海信主流智能电视通用红外码",
            keys = listOf(
                CatalogKeySpec("电源", 0x0D, isQuickTest = true),
                CatalogKeySpec("静音", 0x0E, isQuickTest = true),
                CatalogKeySpec("音量+", 0x44, isQuickTest = true),
                CatalogKeySpec("音量-", 0x43),
                CatalogKeySpec("频道+", 0x4A),
                CatalogKeySpec("频道-", 0x4B),
                CatalogKeySpec("信号源", 0x12),
                CatalogKeySpec("主页", 0x4E),
                CatalogKeySpec("方向上", 0x16),
                CatalogKeySpec("方向下", 0x17),
                CatalogKeySpec("方向左", 0x19),
                CatalogKeySpec("方向右", 0x18),
                CatalogKeySpec("确认", 0x15),
                CatalogKeySpec("返回", 0x48),
                CatalogKeySpec("菜单", 0x14)
            )
        ),
        CatalogPreset(
            id = "skyworth_tv",
            name = "创维 Skyworth 电视",
            brand = "创维",
            type = DeviceType.TV,
            address = 0x0E0E,
            extended = true,
            description = "NECext (0x0E0E) · 创维 / 酷开电视通用红外码",
            keys = listOf(
                CatalogKeySpec("电源", 0x0C, isQuickTest = true),
                CatalogKeySpec("静音", 0x0D, isQuickTest = true),
                CatalogKeySpec("音量+", 0x14, isQuickTest = true),
                CatalogKeySpec("音量-", 0x15),
                CatalogKeySpec("频道+", 0x12),
                CatalogKeySpec("频道-", 0x13),
                CatalogKeySpec("信号源", 0x04),
                CatalogKeySpec("主页", 0x70),
                CatalogKeySpec("方向上", 0x42),
                CatalogKeySpec("方向下", 0x43),
                CatalogKeySpec("方向左", 0x44),
                CatalogKeySpec("方向右", 0x45),
                CatalogKeySpec("确认", 0x46),
                CatalogKeySpec("返回", 0x47),
                CatalogKeySpec("菜单", 0x48)
            )
        ),
        CatalogPreset(
            id = "tcl_tv",
            name = "TCL 电视",
            brand = "TCL",
            type = DeviceType.TV,
            address = 0x00F0,
            extended = true,
            description = "NECext (0x00F0) · TCL / 雷鸟电视常用红外码",
            keys = listOf(
                CatalogKeySpec("电源", 0x2A, isQuickTest = true),
                CatalogKeySpec("静音", 0x0F, isQuickTest = true),
                CatalogKeySpec("音量+", 0x2F, isQuickTest = true),
                CatalogKeySpec("音量-", 0x30),
                CatalogKeySpec("频道+", 0x2D),
                CatalogKeySpec("频道-", 0x2E),
                CatalogKeySpec("信号源", 0x1C),
                CatalogKeySpec("主页", 0x55),
                CatalogKeySpec("方向上", 0xA6),
                CatalogKeySpec("方向下", 0xA7),
                CatalogKeySpec("方向左", 0xA9),
                CatalogKeySpec("方向右", 0xA8),
                CatalogKeySpec("确认", 0x0B),
                CatalogKeySpec("返回", 0x1B),
                CatalogKeySpec("菜单", 0x14)
            )
        ),
        CatalogPreset(
            id = "xiaomi_tv_box",
            name = "小米电视 / 小米盒子",
            brand = "小米",
            type = DeviceType.TV,
            address = 0x047B,
            extended = true,
            description = "NECext (0x047B) · 小米红外遥控电视与盒子通用码",
            keys = listOf(
                CatalogKeySpec("电源", 0x0D, isQuickTest = true),
                CatalogKeySpec("静音", 0x10, isQuickTest = true),
                CatalogKeySpec("音量+", 0x14, isQuickTest = true),
                CatalogKeySpec("音量-", 0x15),
                CatalogKeySpec("主页", 0x12),
                CatalogKeySpec("方向上", 0x04),
                CatalogKeySpec("方向下", 0x05),
                CatalogKeySpec("方向左", 0x06),
                CatalogKeySpec("方向右", 0x07),
                CatalogKeySpec("确认", 0x08),
                CatalogKeySpec("返回", 0x09),
                CatalogKeySpec("菜单", 0x0A)
            )
        ),
        CatalogPreset(
            id = "midea_fan",
            name = "美的 / 通用落地扇",
            brand = "美的",
            type = DeviceType.FAN,
            address = 0x80,
            extended = false,
            description = "标准 NEC (0x0080) · 开关/风速/摇头/定时/模式",
            keys = listOf(
                CatalogKeySpec("开关", 0x01, isQuickTest = true),
                CatalogKeySpec("风速", 0x02, isQuickTest = true),
                CatalogKeySpec("摇头", 0x04, isQuickTest = true),
                CatalogKeySpec("定时", 0x08),
                CatalogKeySpec("模式", 0x10),
                CatalogKeySpec("睡眠", 0x12)
            )
        )
    )

    fun buildButton(preset: CatalogPreset, key: CatalogKeySpec): SavedIrButton {
        val raw = NecProtocolDecoder.encodeNecToRaw(
            address = preset.address,
            command = key.command,
            extended = preset.extended,
            fullCommand = false
        )
        return SavedIrButton(
            id = UUID.randomUUID().toString(),
            name = key.name,
            freqHz = NecProtocolDecoder.FREQUENCY_HZ,
            rawUs = raw,
            protocol = preset.protocol,
            addressHex = preset.addressHex,
            commandHex = "0x%02X".format(key.command)
        )
    }

    fun quickTestButtons(preset: CatalogPreset): List<SavedIrButton> {
        val quickKeys = preset.keys.filter { it.isQuickTest }.ifEmpty { preset.keys.take(3) }
        return quickKeys.map { buildButton(preset, it) }
    }

    fun createDeviceFromCatalog(
        preset: CatalogPreset,
        customName: String = preset.name
    ): IrDevice {
        val safeName = customName.trim().ifBlank { preset.name }
        return IrDevice(
            id = UUID.randomUUID().toString(),
            name = safeName,
            type = preset.type,
            buttons = preset.keys.map { buildButton(preset, it) }
        )
    }
}
