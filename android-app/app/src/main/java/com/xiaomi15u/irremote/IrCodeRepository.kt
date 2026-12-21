package com.xiaomi15u.irremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
 * 按「设备 -> 按键」两级结构持久化到本地私有目录（原子落盘），
 * 自动兼容并无损迁移旧版平铺 ir_codes.json。
 */
class IrCodeRepository(context: Context) {

    private val devicesFile = File(context.filesDir, "ir_devices_v2.json")
    private val legacyFile = File(context.filesDir, "ir_codes.json")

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
            val legacyButtons = runCatching { parseButtonArray(JSONArray(legacyFile.readText(Charsets.UTF_8))) }
                .getOrDefault(emptyList())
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
        val arr = JSONArray()
        devices.forEach { dev ->
            val btnsArr = JSONArray()
            dev.buttons.forEach { btn ->
                val rawArr = JSONArray()
                btn.rawUs.forEach { rawArr.put(it) }
                btnsArr.put(
                    JSONObject()
                        .put("id", btn.id)
                        .put("name", btn.name)
                        .put("freqHz", btn.freqHz)
                        .put("rawUs", rawArr)
                        .apply {
                            if (!btn.protocol.isNullOrBlank()) put("protocol", btn.protocol)
                            if (!btn.addressHex.isNullOrBlank()) put("addressHex", btn.addressHex)
                            if (!btn.commandHex.isNullOrBlank()) put("commandHex", btn.commandHex)
                        }
                )
            }
            arr.put(
                JSONObject()
                    .put("id", dev.id)
                    .put("name", dev.name)
                    .put("type", dev.type.name)
                    .put("buttons", btnsArr)
            )
        }
        val tmp = File(devicesFile.parentFile, "ir_devices_v2.json.part")
        tmp.writeText(arr.toString(2), Charsets.UTF_8)
        tmp.renameTo(devicesFile)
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

    private fun parseDevicesJson(raw: String): List<IrDevice> {
        val arr = JSONArray(raw)
        return List(arr.length()) { i ->
            val obj = arr.getJSONObject(i)
            IrDevice(
                id = obj.getString("id"),
                name = obj.getString("name"),
                type = DeviceType.fromName(obj.optString("type")),
                buttons = parseButtonArray(obj.getJSONArray("buttons"))
            )
        }
    }

    private fun parseButtonArray(arr: JSONArray): List<SavedIrButton> {
        return List(arr.length()) { i ->
            val obj = arr.getJSONObject(i)
            val rawArr = obj.optJSONArray("rawUs")
            val raw = if (rawArr != null) IntArray(rawArr.length()) { rawArr.getInt(it) } else intArrayOf()
            SavedIrButton(
                id = obj.getString("id"),
                name = obj.getString("name"),
                freqHz = obj.optInt("freqHz", 38000),
                rawUs = raw,
                protocol = obj.optString("protocol").ifBlank { null },
                addressHex = obj.optString("addressHex").ifBlank { null },
                commandHex = obj.optString("commandHex").ifBlank { null }
            )
        }
    }
}
