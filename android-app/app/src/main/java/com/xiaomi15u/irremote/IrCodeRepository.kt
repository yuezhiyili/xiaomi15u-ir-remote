package com.xiaomi15u.irremote

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

enum class DeviceType(val label: String, val badge: String, val presetButtons: List<String>) {
    SPEAKER(
        "音箱",
        "🔊",
        listOf("电源", "静音", "音量+", "音量-", "上一曲", "播放/暂停", "下一曲", "蓝牙", "光纤")
    ),
    TV(
        "电视",
        "📺",
        listOf("电源", "静音", "音量+", "音量-", "频道+", "频道-", "主页", "返回", "确认")
    ),
    AC(
        "空调",
        "❄️",
        listOf("开关", "制冷", "制热", "温度+", "温度-", "风速", "扫风", "定时")
    ),
    FAN(
        "风扇",
        "🌀",
        listOf("开关", "风速", "摇头", "模式", "定时", "睡眠")
    ),
    LIGHT(
        "灯光",
        "💡",
        listOf("开关", "亮度+", "亮度-", "冷光", "暖光", "夜灯")
    ),
    PROJECTOR(
        "投影仪",
        "📽️",
        listOf("电源", "信号源", "音量+", "音量-", "确认", "返回", "菜单", "对焦")
    ),
    CUSTOM(
        "自定义",
        "🎛️",
        listOf("电源", "功能 1", "功能 2")
    );

    companion object {
        fun fromName(name: String?): DeviceType =
            entries.firstOrNull { it.name == name } ?: CUSTOM
    }
}

data class SavedIrButton(
    val id: String,
    val name: String,
    val freqHz: Int = 38000,
    val rawUs: IntArray = intArrayOf(),
    val protocol: String? = null,
    val addressHex: String? = null,
    val commandHex: String? = null
) {
    val isRecorded: Boolean get() = rawUs.isNotEmpty()
}

data class IrDevice(
    val id: String,
    val name: String,
    val type: DeviceType,
    val buttons: List<SavedIrButton>
)

/**
 * 按「设备 -> 按键」两级结构持久化到本地私有目录（Files.move 原子落盘），
 * 自动兼容并无损迁移旧版平铺 ir_codes.json，纯 Kotlin JSON 读写支持纯 JVM 单测。
 */
class IrCodeRepository(private val filesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val devicesFile = File(filesDir, FILE_NAME)
    private val legacyFile = File(filesDir, LEGACY_FILE_NAME)

    fun createDeviceFromTemplate(name: String, type: DeviceType): IrDevice {
        val buttons = type.presetButtons.map { label ->
            SavedIrButton(
                id = UUID.randomUUID().toString(),
                name = label
            )
        }
        return IrDevice(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { type.label },
            type = type,
            buttons = buttons
        )
    }

    fun loadDevices(): List<IrDevice> {
        if (devicesFile.exists()) {
            return runCatching { parseDevicesJson(devicesFile.readText(Charsets.UTF_8)) }
                .getOrDefault(emptyList())
        }
        // 兼容迁移旧版平铺码库
        if (legacyFile.exists()) {
            val legacyButtons = runCatching {
                val root = MinimalJsonParser(legacyFile.readText(Charsets.UTF_8)).parseValue() as? List<*>
                    ?: emptyList<Any?>()
                parseButtonList(root)
            }.getOrDefault(emptyList())
            if (legacyButtons.isNotEmpty()) {
                val migrated = listOf(
                    IrDevice(
                        id = UUID.randomUUID().toString(),
                        name = "已录按键（旧版迁移）",
                        type = DeviceType.CUSTOM,
                        buttons = legacyButtons
                    )
                )
                saveDevices(migrated)
                return migrated
            }
        }
        return emptyList()
    }

    fun saveDevices(devices: List<IrDevice>) {
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        val json = serializeDevicesJson(devices)
        val tmp = File(filesDir, "$FILE_NAME.part")
        tmp.writeText(json, Charsets.UTF_8)
        Files.move(tmp.toPath(), devicesFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    // 保留旧方法签名以兼容已有单测
    fun loadAll(): List<SavedIrButton> = loadDevices().flatMap { it.buttons }

    fun saveAll(buttons: List<SavedIrButton>) {
        val dev = IrDevice(
            id = "default",
            name = "默认设备",
            type = DeviceType.CUSTOM,
            buttons = buttons
        )
        saveDevices(listOf(dev))
    }

    fun exportFlipperIr(buttons: List<SavedIrButton>): String = buildString {
        appendLine("Filetype: IR signals file")
        appendLine("Version: 1")
        buttons.filter { it.isRecorded }.forEach { btn ->
            appendLine("#")
            appendLine("name: ${btn.name}")
            appendLine("type: raw")
            appendLine("frequency: ${btn.freqHz}")
            appendLine("duty_cycle: 0.330000")
            appendLine("data: ${btn.rawUs.joinToString(" ")}")
        }
    }

    companion object {
        const val FILE_NAME: String = "ir_devices_v2.json"
        const val LEGACY_FILE_NAME: String = "ir_codes.json"

        internal fun serializeDevicesJson(devices: List<IrDevice>): String = buildString {
            append("[\n")
            devices.forEachIndexed { dIdx, dev ->
                append("  {\n")
                append("    \"id\": ").append(IrMacroRepository.jsonString(dev.id)).append(",\n")
                append("    \"name\": ").append(IrMacroRepository.jsonString(dev.name)).append(",\n")
                append("    \"type\": ").append(IrMacroRepository.jsonString(dev.type.name)).append(",\n")
                append("    \"buttons\": [")
                if (dev.buttons.isNotEmpty()) {
                    append('\n')
                    dev.buttons.forEachIndexed { bIdx, btn ->
                        append("      {\n")
                        append("        \"id\": ").append(IrMacroRepository.jsonString(btn.id)).append(",\n")
                        append("        \"name\": ").append(IrMacroRepository.jsonString(btn.name)).append(",\n")
                        append("        \"freqHz\": ").append(btn.freqHz).append(",\n")
                        append("        \"rawUs\": [")
                        btn.rawUs.forEachIndexed { rIdx, v ->
                            if (rIdx > 0) append(',')
                            append(v)
                        }
                        append("]")
                        if (!btn.protocol.isNullOrBlank()) {
                            append(",\n        \"protocol\": ").append(IrMacroRepository.jsonString(btn.protocol))
                        }
                        if (!btn.addressHex.isNullOrBlank()) {
                            append(",\n        \"addressHex\": ").append(IrMacroRepository.jsonString(btn.addressHex))
                        }
                        if (!btn.commandHex.isNullOrBlank()) {
                            append(",\n        \"commandHex\": ").append(IrMacroRepository.jsonString(btn.commandHex))
                        }
                        append("\n      }")
                        if (bIdx < dev.buttons.lastIndex) append(',')
                        append('\n')
                    }
                    append("    ")
                }
                append("]\n")
                append("  }")
                if (dIdx < devices.lastIndex) append(',')
                append('\n')
            }
            append("]\n")
        }

        internal fun parseDevicesJson(raw: String): List<IrDevice> {
            val root = MinimalJsonParser(raw).parseValue() as? List<*> ?: return emptyList()
            return parseDeviceList(root)
        }

        internal fun parseDeviceList(rawList: List<*>): List<IrDevice> {
            val result = ArrayList<IrDevice>(rawList.size)
            for (item in rawList) {
                val obj = item as? Map<*, *> ?: continue
                val id = obj["id"] as? String ?: continue
                val name = obj["name"] as? String ?: continue
                val type = DeviceType.fromName(obj["type"] as? String)
                val btnsRaw = obj["buttons"] as? List<*> ?: emptyList<Any?>()
                result.add(
                    IrDevice(
                        id = id,
                        name = name,
                        type = type,
                        buttons = parseButtonList(btnsRaw)
                    )
                )
            }
            return result
        }

        internal fun parseButtonList(rawList: List<*>): List<SavedIrButton> {
            val result = ArrayList<SavedIrButton>(rawList.size)
            for (item in rawList) {
                val obj = item as? Map<*, *> ?: continue
                val id = obj["id"] as? String ?: continue
                val name = obj["name"] as? String ?: continue
                val freqHz = (obj["freqHz"] as? Number)?.toInt() ?: 38000
                val rawArr = obj["rawUs"] as? List<*>
                val raw = if (rawArr != null) {
                    IntArray(rawArr.size) { idx -> (rawArr[idx] as? Number)?.toInt() ?: 0 }
                } else {
                    intArrayOf()
                }
                val protocol = (obj["protocol"] as? String)?.ifBlank { null }
                val addressHex = (obj["addressHex"] as? String)?.ifBlank { null }
                val commandHex = (obj["commandHex"] as? String)?.ifBlank { null }
                result.add(
                    SavedIrButton(
                        id = id,
                        name = name,
                        freqHz = freqHz,
                        rawUs = raw,
                        protocol = protocol,
                        addressHex = addressHex,
                        commandHex = commandHex
                    )
                )
            }
            return result
        }
    }
}
