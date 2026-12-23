package com.xiaomi15u.irremote

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class IrCatalogAndBackupTest {

    @Test
    fun allSixPresetsEncodeAndDecodeRoundTripIncludingLowAddressNecExt() {
        val presets = OfflineIrCatalog.presets
        assertEquals(6, presets.size)

        // 明确校验低地址 NECext（海信 0x00BF、TCL 0x00F0）不会被误编成标准 NEC
        val hisense = presets.first { it.id == "hisense_tv" }
        assertTrue(hisense.extended)
        assertEquals(0x00BF, hisense.address)

        val tcl = presets.first { it.id == "tcl_tv" }
        assertTrue(tcl.extended)
        assertEquals(0x00F0, tcl.address)

        for (preset in presets) {
            assertTrue("Preset ${preset.id} should have buttons", preset.keys.isNotEmpty())
            val device = OfflineIrCatalog.createDeviceFromCatalog(preset)
            assertEquals(preset.keys.size, device.buttons.size)
            assertEquals(preset.type, device.type)

            for ((idx, key) in preset.keys.withIndex()) {
                val btn = device.buttons[idx]
                assertEquals(67, btn.rawUs.size)
                assertEquals(NecProtocolDecoder.FREQUENCY_HZ, btn.freqHz)
                assertEquals(preset.protocol, btn.protocol)
                assertEquals(preset.addressHex, btn.addressHex)
                assertEquals("0x%02X".format(key.command), btn.commandHex)

                val decoded = NecProtocolDecoder.decode(btn.rawUs) as? NecProtocolDecoder.Code
                assertNotNull("Failed to decode ${preset.id}/${key.name}", decoded)
                assertEquals(
                    "Protocol mismatch for ${preset.id}/${key.name}",
                    preset.extended,
                    decoded!!.extended
                )
                assertEquals(
                    "Address mismatch for ${preset.id}/${key.name}",
                    preset.address,
                    decoded.address
                )
                assertEquals(
                    "Command mismatch for ${preset.id}/${key.name}",
                    key.command,
                    decoded.command
                )
                assertEquals(btn.protocol, decoded.protocol)
                assertEquals(btn.addressHex, decoded.addressHex)
                assertEquals(btn.commandHex, decoded.commandHex)
            }
        }

        // 连续创建两次应生成不同 UUID
        val first = OfflineIrCatalog.createDeviceFromCatalog(hisense, "客厅海信")
        val second = OfflineIrCatalog.createDeviceFromCatalog(hisense, "卧室海信")
        assertNotEquals(first.id, second.id)
        assertEquals("客厅海信", first.name)
        assertTrue((first.buttons.map { it.id }.toSet() intersect second.buttons.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun fullBackupRoundTripSerialization() {
        val lgDevice = OfflineIrCatalog.createDeviceFromCatalog(
            OfflineIrCatalog.presets.first { it.id == "lg_oled_tv" }
        )
        val fanDevice = OfflineIrCatalog.createDeviceFromCatalog(
            OfflineIrCatalog.presets.first { it.id == "midea_fan" }
        )
        val macro = IrMacro(
            id = "macro-movie",
            name = "观影模式",
            iconBadge = "🎬",
            steps = listOf(
                MacroStep(
                    id = "step-1",
                    deviceId = lgDevice.id,
                    buttonId = lgDevice.buttons[0].id,
                    delayAfterMs = 1500,
                    deviceName = lgDevice.name,
                    buttonName = lgDevice.buttons[0].name
                ),
                MacroStep(
                    id = "step-2",
                    deviceId = fanDevice.id,
                    buttonId = fanDevice.buttons[0].id,
                    delayAfterMs = 0,
                    deviceName = fanDevice.name,
                    buttonName = fanDevice.buttons[0].name
                )
            )
        )

        val json = FullBackupManager.serialize(
            devices = listOf(lgDevice, fanDevice),
            macros = listOf(macro),
            exportedAtMs = 1766400000000L
        )
        val parsed = FullBackupManager.parse(json).getOrThrow()

        assertEquals(1, parsed.schemaVersion)
        assertEquals(1766400000000L, parsed.exportedAtMs)
        assertEquals(2, parsed.devices.size)
        assertEquals(1, parsed.macros.size)
        assertEquals(lgDevice.id, parsed.devices[0].id)
        assertEquals(lgDevice.buttons.size, parsed.devices[0].buttons.size)
        assertArrayEquals(lgDevice.buttons[0].rawUs, parsed.devices[0].buttons[0].rawUs)
        assertEquals(lgDevice.buttons[0].protocol, parsed.devices[0].buttons[0].protocol)
        assertEquals(lgDevice.buttons[0].addressHex, parsed.devices[0].buttons[0].addressHex)
        assertEquals(lgDevice.buttons[0].commandHex, parsed.devices[0].buttons[0].commandHex)
        assertEquals(macro, parsed.macros[0])
    }

    @Test
    fun rejectFutureSchemaVersion() {
        val futureJson = """
            {
              "schemaVersion": 2,
              "exportedAtMs": 1766400000000,
              "devices": [],
              "macros": []
            }
        """.trimIndent()
        val result = FullBackupManager.parse(futureJson)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("升级 App") == true)
    }

    @Test
    fun parseDeduplicatesDuplicateIdsInsideBackup() {
        val raw = NecProtocolDecoder.encodeNecToRaw(0x04, 0x08, extended = false, fullCommand = false)
        val rawStr = raw.joinToString(",")
        val duplicateJson = """
            {
              "schemaVersion": 1,
              "exportedAtMs": 100,
              "devices": [
                {
                  "id": "dup-dev",
                  "name": "主设备",
                  "type": "TV",
                  "buttons": [
                    {"id": "dup-btn", "name": "电源", "freqHz": 38000, "rawUs": [$rawStr]},
                    {"id": "dup-btn", "name": "重复电源", "freqHz": 38000, "rawUs": [$rawStr]}
                  ]
                },
                {
                  "id": "dup-dev",
                  "name": "重复设备",
                  "type": "TV",
                  "buttons": []
                }
              ],
              "macros": [
                {
                  "id": "dup-macro",
                  "name": "宏A",
                  "iconBadge": "⚡",
                  "steps": [
                    {"id": "dup-step", "deviceId": "dup-dev", "buttonId": "dup-btn", "delayAfterMs": 500, "deviceName": "主设备", "buttonName": "电源"},
                    {"id": "dup-step", "deviceId": "dup-dev", "buttonId": "dup-btn", "delayAfterMs": 500, "deviceName": "主设备", "buttonName": "电源"}
                  ]
                },
                {
                  "id": "dup-macro",
                  "name": "宏B",
                  "iconBadge": "⚡",
                  "steps": []
                }
              ]
            }
        """.trimIndent()

        val parsed = FullBackupManager.parse(duplicateJson).getOrThrow()
        assertEquals(1, parsed.devices.size)
        assertEquals(1, parsed.devices[0].buttons.size)
        assertEquals(1, parsed.macros.size)
        assertEquals(1, parsed.macros[0].steps.size)
    }

    @Test
    fun mergeBackupRemapsConflictingIdsAndRewritesMacroStepReferences() {
        val raw = NecProtocolDecoder.encodeNecToRaw(0x00BF, 0x0D, extended = true, fullCommand = false)
        val existingDev = IrDevice(
            id = "dev-1",
            name = "现有电视",
            type = DeviceType.TV,
            buttons = listOf(
                SavedIrButton(id = "btn-1", name = "电源", rawUs = raw, protocol = "NECext", addressHex = "0x00BF", commandHex = "0x0D")
            )
        )
        val existingMacro = IrMacro(
            id = "macro-1",
            name = "现有宏",
            steps = listOf(
                MacroStep(id = "step-1", deviceId = "dev-1", buttonId = "btn-1", delayAfterMs = 500)
            )
        )

        val incomingDev = IrDevice(
            id = "dev-1",
            name = "备份电视",
            type = DeviceType.TV,
            buttons = listOf(
                SavedIrButton(id = "btn-1", name = "电源", rawUs = raw, protocol = "NECext", addressHex = "0x00BF", commandHex = "0x0D")
            )
        )
        val incomingMacro = IrMacro(
            id = "macro-1",
            name = "备份宏",
            steps = listOf(
                MacroStep(id = "step-1", deviceId = "dev-1", buttonId = "btn-1", delayAfterMs = 800, deviceName = "备份电视", buttonName = "电源")
            )
        )

        val merged = FullBackupManager.mergeBackup(
            existingDevices = listOf(existingDev),
            existingMacros = listOf(existingMacro),
            backup = FullBackupPayload(devices = listOf(incomingDev), macros = listOf(incomingMacro))
        )

        assertEquals(2, merged.devices.size)
        assertEquals(2, merged.macros.size)
        assertEquals(1, merged.remappedDeviceIds)
        assertEquals(1, merged.remappedButtonIds)

        // 所有设备 ID、按键 ID、宏 ID、步骤 ID 均严格唯一（杜绝 LazyVerticalGrid 重复 key 崩溃）
        assertEquals(2, merged.devices.map { it.id }.toSet().size)
        assertEquals(2, merged.devices.flatMap { d -> d.buttons.map { it.id } }.toSet().size)
        assertEquals(2, merged.macros.map { it.id }.toSet().size)
        assertEquals(2, merged.macros.flatMap { m -> m.steps.map { it.id } }.toSet().size)

        // 导入宏的步骤必须准确指向重映射后的新设备 ID 与新按键 ID
        val remappedDev = merged.devices[1]
        val remappedBtn = remappedDev.buttons[0]
        val remappedMacroStep = merged.macros[1].steps[0]
        assertNotEquals("dev-1", remappedDev.id)
        assertNotEquals("btn-1", remappedBtn.id)
        assertEquals(remappedDev.id, remappedMacroStep.deviceId)
        assertEquals(remappedBtn.id, remappedMacroStep.buttonId)
    }

    @Test
    fun repositoryAtomicOverwriteWriteWorksOnJvm() {
        val tempDir = Files.createTempDirectory("ir_repo_atomic_test").toFile()
        try {
            val repo = IrCodeRepository(tempDir)
            val v1 = listOf(OfflineIrCatalog.createDeviceFromCatalog(OfflineIrCatalog.presets[0], "设备V1"))
            val v2 = listOf(OfflineIrCatalog.createDeviceFromCatalog(OfflineIrCatalog.presets[1], "设备V2"))

            repo.saveDevices(v1)
            assertEquals("设备V1", repo.loadDevices().single().name)

            repo.saveDevices(v2)
            val reloaded = repo.loadDevices()
            assertEquals(1, reloaded.size)
            assertEquals("设备V2", reloaded[0].name)
            assertFalse("Temp .part file should be cleaned up after atomic move", File(tempDir, "${IrCodeRepository.FILE_NAME}.part").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun widgetCoreButtonsAndVolumeNameMatching() {
        val raw = NecProtocolDecoder.encodeNecToRaw(0x04, 0x08, extended = false, fullCommand = false)
        val dev = IrDevice(
            id = "d1",
            name = "客厅电视",
            type = DeviceType.TV,
            buttons = listOf(
                SavedIrButton(id = "b1", name = "主页", rawUs = raw),
                SavedIrButton(id = "b2", name = "音量+", rawUs = raw),
                SavedIrButton(id = "b3", name = "电源", rawUs = raw),
                SavedIrButton(id = "b4", name = "静音", rawUs = intArrayOf()), // 未录码应跳过
                SavedIrButton(id = "b5", name = "返回", rawUs = raw),
                SavedIrButton(id = "b6", name = "确认", rawUs = raw)
            )
        )
        val core = IrRemoteWidgetProvider.selectCoreButtons(dev)
        assertEquals(4, core.size)
        assertEquals(listOf("电源", "音量+", "主页", "返回"), core.map { it.name })
        assertTrue(isVolumeUpButtonName("音量+"))
        assertTrue(isVolumeUpButtonName("VOL_UP"))
        assertTrue(isVolumeDownButtonName("音量-"))
        assertTrue(isVolumeDownButtonName("vol-"))
        assertFalse(isVolumeUpButtonName("音量-"))
    }
}
