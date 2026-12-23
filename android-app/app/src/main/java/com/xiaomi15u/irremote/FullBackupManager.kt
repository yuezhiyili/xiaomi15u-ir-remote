package com.xiaomi15u.irremote

import java.util.UUID

/**
 * 整机全量备份载荷（包含所有遥控器设备与场景宏）。
 */
data class FullBackupPayload(
    val schemaVersion: Int = FullBackupManager.CURRENT_SCHEMA_VERSION,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val devices: List<IrDevice>,
    val macros: List<IrMacro>
) {
    val totalButtonCount: Int get() = devices.sumOf { it.buttons.size }
    val recordedButtonCount: Int get() = devices.sumOf { d -> d.buttons.count { it.isRecorded } }
}

/**
 * 合并还原的结果统计。
 */
data class BackupMergeResult(
    val devices: List<IrDevice>,
    val macros: List<IrMacro>,
    val addedDevices: Int,
    val addedMacros: Int,
    val remappedDeviceIds: Int,
    val remappedButtonIds: Int
)

/**
 * 整机全量备份与无损还原管理器：
 * - 纯 Kotlin 标准库 JSON 序列化/解析（零 org.json 依赖，支持纯 JVM 单测）；
 * - 支持 schemaVersion 校验（拒绝高版本备份并提示升级 App）；
 * - 解析时自动对备份文件内部重复设备/按键/宏/步骤 ID 去重；
 * - 合并模式自动重映射冲突 ID 并同步更新 MacroStep 中的 deviceId / buttonId 引用。
 */
object FullBackupManager {

    const val CURRENT_SCHEMA_VERSION: Int = 1
    const val MAX_BACKUP_BYTES: Int = 4 * 1024 * 1024

    fun serialize(
        devices: List<IrDevice>,
        macros: List<IrMacro>,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val devicesJson = IrCodeRepository.serializeDevicesJson(devices).trimEnd()
        val macrosJson = IrMacroRepository.serializeMacrosJson(macros).trimEnd()
        return buildString {
            append("{\n")
            append("  \"schemaVersion\": ").append(CURRENT_SCHEMA_VERSION).append(",\n")
            append("  \"exportedAtMs\": ").append(exportedAtMs).append(",\n")
            append("  \"devices\": ").append(indentBlock(devicesJson, 2)).append(",\n")
            append("  \"macros\": ").append(indentBlock(macrosJson, 2)).append("\n")
            append("}\n")
        }
    }

    fun parse(raw: String): Result<FullBackupPayload> = runCatching {
        val root = MinimalJsonParser(raw).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("备份文件格式错误：根节点必须是 JSON 对象")

        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt()
            ?: throw IllegalArgumentException("备份文件缺少 schemaVersion 字段")
        if (schemaVersion < 1) {
            throw IllegalArgumentException("备份文件 schemaVersion 无效（$schemaVersion）")
        }
        if (schemaVersion > CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException("备份文件版本过新（v$schemaVersion），请先升级 App 后再还原")
        }

        val exportedAtMs = (root["exportedAtMs"] as? Number)?.toLong() ?: 0L
        val rawDevices = root["devices"] as? List<*>
            ?: throw IllegalArgumentException("备份文件缺少 devices 列表")
        val rawMacros = root["macros"] as? List<*> ?: emptyList<Any?>()

        val parsedDevices = deduplicateDevices(IrCodeRepository.parseDeviceList(rawDevices))
        val parsedMacros = deduplicateMacros(parseMacroList(rawMacros))

        FullBackupPayload(
            schemaVersion = schemaVersion,
            exportedAtMs = exportedAtMs,
            devices = parsedDevices,
            macros = parsedMacros
        )
    }

    fun mergeBackup(
        existingDevices: List<IrDevice>,
        existingMacros: List<IrMacro>,
        backup: FullBackupPayload
    ): BackupMergeResult {
        val usedDeviceIds = existingDevices.map { it.id }.toMutableSet()
        val usedButtonIds = existingDevices.flatMap { d -> d.buttons.map { it.id } }.toMutableSet()
        val usedMacroIds = existingMacros.map { it.id }.toMutableSet()
        val usedStepIds = existingMacros.flatMap { m -> m.steps.map { it.id } }.toMutableSet()

        val deviceIdMap = HashMap<String, String>()
        val buttonIdMap = HashMap<Pair<String, String>, String>()
        var remappedDeviceCount = 0
        var remappedButtonCount = 0

        val mergedIncomingDevices = backup.devices.map { dev ->
            val finalDeviceId = if (dev.id.isBlank() || dev.id in usedDeviceIds) {
                val fresh = UUID.randomUUID().toString()
                deviceIdMap[dev.id] = fresh
                remappedDeviceCount++
                fresh
            } else {
                dev.id
            }
            usedDeviceIds.add(finalDeviceId)

            val mappedButtons = dev.buttons.map { btn ->
                val finalBtnId = if (btn.id.isBlank() || btn.id in usedButtonIds) {
                    val fresh = UUID.randomUUID().toString()
                    buttonIdMap[dev.id to btn.id] = fresh
                    remappedButtonCount++
                    fresh
                } else {
                    btn.id
                }
                usedButtonIds.add(finalBtnId)
                if (finalBtnId == btn.id) btn else btn.copy(id = finalBtnId)
            }

            dev.copy(id = finalDeviceId, buttons = mappedButtons)
        }

        val mergedIncomingMacros = backup.macros.map { macro ->
            val finalMacroId = if (macro.id.isBlank() || macro.id in usedMacroIds) {
                UUID.randomUUID().toString()
            } else {
                macro.id
            }
            usedMacroIds.add(finalMacroId)

            val mappedSteps = macro.steps.map { step ->
                val finalStepId = if (step.id.isBlank() || step.id in usedStepIds) {
                    UUID.randomUUID().toString()
                } else {
                    step.id
                }
                usedStepIds.add(finalStepId)
                val mappedDeviceId = deviceIdMap[step.deviceId] ?: step.deviceId
                val mappedButtonId = buttonIdMap[step.deviceId to step.buttonId] ?: step.buttonId
                step.copy(
                    id = finalStepId,
                    deviceId = mappedDeviceId,
                    buttonId = mappedButtonId
                )
            }

            macro.copy(id = finalMacroId, steps = mappedSteps)
        }

        return BackupMergeResult(
            devices = existingDevices + mergedIncomingDevices,
            macros = existingMacros + mergedIncomingMacros,
            addedDevices = mergedIncomingDevices.size,
            addedMacros = mergedIncomingMacros.size,
            remappedDeviceIds = remappedDeviceCount,
            remappedButtonIds = remappedButtonCount
        )
    }

    private fun deduplicateDevices(devices: List<IrDevice>): List<IrDevice> {
        val seenDeviceIds = HashSet<String>()
        val result = ArrayList<IrDevice>(devices.size)
        for (dev in devices) {
            if (dev.id.isBlank() || !seenDeviceIds.add(dev.id)) continue
            val seenBtnIds = HashSet<String>()
            val uniqueButtons = dev.buttons.filter { btn ->
                btn.id.isNotBlank() && seenBtnIds.add(btn.id)
            }
            result.add(dev.copy(buttons = uniqueButtons))
        }
        return result
    }

    private fun deduplicateMacros(macros: List<IrMacro>): List<IrMacro> {
        val seenMacroIds = HashSet<String>()
        val result = ArrayList<IrMacro>(macros.size)
        for (macro in macros) {
            if (macro.id.isBlank() || !seenMacroIds.add(macro.id)) continue
            val seenStepIds = HashSet<String>()
            val uniqueSteps = macro.steps.filter { step ->
                step.id.isNotBlank() && seenStepIds.add(step.id)
            }
            result.add(macro.copy(steps = uniqueSteps))
        }
        return result
    }

    private fun parseMacroList(rawList: List<*>): List<IrMacro> {
        val result = ArrayList<IrMacro>(rawList.size)
        for (item in rawList) {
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

    private fun indentBlock(text: String, spaces: Int): String {
        val prefix = " ".repeat(spaces)
        val lines = text.split('\n')
        return buildString {
            lines.forEachIndexed { idx, line ->
                if (idx > 0) {
                    append('\n')
                    append(prefix)
                }
                append(line)
            }
        }
    }
}
