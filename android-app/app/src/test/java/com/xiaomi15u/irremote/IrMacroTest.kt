package com.xiaomi15u.irremote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IrMacroTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun repositoryRoundTripAtomicOverwriteAndDoesNotTouchDevicesFile() {
        val dir = tempFolder.newFolder("macro_repo")
        val devicesSentinel = File(dir, "ir_devices_v2.json")
        val originalDevicesContent = """[{"id":"d1","name":"客厅电视","type":"TV","buttons":[]}]"""
        devicesSentinel.writeText(originalDevicesContent, Charsets.UTF_8)

        val repo = IrMacroRepository(dir)
        assertTrue(repo.loadMacros().isEmpty())

        val firstBatch = listOf(
            IrMacro(
                id = "m1",
                name = "观影\"影院\"\\模式",
                iconBadge = "🎬",
                steps = listOf(
                    MacroStep("s1", "dev1", "btn1", delayAfterMs = -200, deviceName = "电视", buttonName = "电源"),
                    MacroStep("s2", "dev2", "btn2", delayAfterMs = 25_000, deviceName = "音箱", buttonName = "光纤")
                )
            )
        )
        repo.saveMacros(firstBatch)

        // 确认 .part 临时文件已原子替换完成
        assertFalse(File(dir, "${IrMacroRepository.FILE_NAME}.part").exists())
        assertTrue(File(dir, IrMacroRepository.FILE_NAME).exists())

        val loadedFirst = repo.loadMacros()
        assertEquals(1, loadedFirst.size)
        assertEquals("观影\"影院\"\\模式", loadedFirst[0].name)
        assertEquals("🎬", loadedFirst[0].iconBadge)
        assertEquals(2, loadedFirst[0].steps.size)
        // 验证 delayAfterMs 钳位在 0..10000
        assertEquals(0, loadedFirst[0].steps[0].delayAfterMs)
        assertEquals(10_000, loadedFirst[0].steps[1].delayAfterMs)
        assertEquals("电视", loadedFirst[0].steps[0].deviceName)
        assertEquals("光纤", loadedFirst[0].steps[1].buttonName)

        // 原子覆盖写第二版
        val secondBatch = listOf(
            IrMacro(
                id = "m2",
                name = "晚安关机",
                iconBadge = "🌙",
                steps = listOf(
                    MacroStep("s3", "dev1", "btn1", delayAfterMs = 1500, deviceName = "电视", buttonName = "电源")
                )
            )
        )
        repo.saveMacros(secondBatch)

        val loadedSecond = repo.loadMacros()
        assertEquals(1, loadedSecond.size)
        assertEquals("m2", loadedSecond[0].id)
        assertEquals("晚安关机", loadedSecond[0].name)
        assertEquals(1500, loadedSecond[0].steps[0].delayAfterMs)

        // 确认完全未破坏 ir_devices_v2.json
        assertEquals(originalDevicesContent, devicesSentinel.readText(Charsets.UTF_8))
    }

    @Test
    fun runnerExecutesInOrderWithDelaysAndSkipsTrailingDelay() = runBlocking {
        val tvPower = SavedIrButton(id = "b_tv_pwr", name = "电源", freqHz = 38000, rawUs = intArrayOf(9000, 4500, 560))
        val spkPower = SavedIrButton(id = "b_spk_pwr", name = "电源", freqHz = 38000, rawUs = intArrayOf(4500, 4500, 560))
        val spkOpt = SavedIrButton(id = "b_spk_opt", name = "光纤", freqHz = 38000, rawUs = intArrayOf(9000, 2250, 560))

        val devices = listOf(
            IrDevice("d_tv", "客厅电视", DeviceType.TV, listOf(tvPower)),
            IrDevice("d_spk", "漫步者音箱", DeviceType.SPEAKER, listOf(spkPower, spkOpt))
        )
        val macro = IrMacro(
            id = "m_cinema",
            name = "观影模式",
            iconBadge = "🎬",
            steps = listOf(
                MacroStep("s1", "d_tv", "b_tv_pwr", delayAfterMs = 2000),
                MacroStep("s2", "d_spk", "b_spk_pwr", delayAfterMs = 500),
                MacroStep("s3", "d_spk", "b_spk_opt", delayAfterMs = 5000) // 最后一步不应等待
            )
        )

        val events = mutableListOf<String>()
        val progresses = mutableListOf<MacroRunProgress>()

        val summary = MacroRunner.run(
            macro = macro,
            devices = devices,
            transmitFn = { btn ->
                events.add("TX:${btn.id}")
                Result.success(Unit)
            },
            delayFn = { ms ->
                events.add("WAIT:$ms")
            },
            onProgress = { progresses.add(it) }
        )

        assertEquals(
            listOf("TX:b_tv_pwr", "WAIT:2000", "TX:b_spk_pwr", "WAIT:500", "TX:b_spk_opt"),
            events
        )
        assertEquals(3, summary.completedSteps)
        assertEquals(0, summary.skippedSteps)
        assertEquals(0, summary.failedSteps)
        assertFalse(summary.cancelled)
        assertTrue(progresses.any { it.phase == MacroRunner.PHASE_WAITING && it.waitingMs == 2000 })
        assertTrue(progresses.none { it.stepIndex == 2 && it.phase == MacroRunner.PHASE_WAITING })
    }

    @Test
    fun runnerSkipsMissingOrUnrecordedStepsAndSummarizesFailures() = runBlocking {
        val recordedBtn = SavedIrButton(id = "b_ok", name = "开机", freqHz = 38000, rawUs = intArrayOf(9000, 4500, 560))
        val unrecordedBtn = SavedIrButton(id = "b_empty", name = "未录键", freqHz = 38000, rawUs = intArrayOf())
        val failingBtn = SavedIrButton(id = "b_fail", name = "异常键", freqHz = 38000, rawUs = intArrayOf(9000, 4500, 560))

        val devices = listOf(
            IrDevice("d1", "空调", DeviceType.AC, listOf(recordedBtn, unrecordedBtn, failingBtn))
        )
        val macro = IrMacro(
            id = "m_mixed",
            name = "混合测试",
            steps = listOf(
                MacroStep("s1", "d_missing", "b_x", delayAfterMs = 1000, deviceName = "旧设备", buttonName = "旧键"),
                MacroStep("s2", "d1", "b_empty", delayAfterMs = 1000),
                MacroStep("s3", "d1", "b_ok", delayAfterMs = 300),
                MacroStep("s4", "d1", "b_fail", delayAfterMs = 300),
                MacroStep("s5", "d1", "b_missing_btn", delayAfterMs = 4000) // 最后一步被跳过不应空等
            )
        )

        val delays = mutableListOf<Long>()
        val summary = MacroRunner.run(
            macro = macro,
            devices = devices,
            transmitFn = { btn ->
                if (btn.id == "b_fail") Result.failure(IllegalStateException("模拟发射失败"))
                else Result.success(Unit)
            },
            delayFn = { delays.add(it) }
        )

        assertEquals(1, summary.completedSteps)
        assertEquals(3, summary.skippedSteps)
        assertEquals(1, summary.failedSteps)
        assertFalse(summary.cancelled)
        // s1/s2 跳过不等待，s3 等待 300，s4 等待 300，s5 跳过不等待
        assertEquals(listOf(300L, 300L), delays)
    }

    @Test
    fun runnerStopsImmediatelyOnCancelAndDoesNotSwallowCancellationException() = runBlocking {
        val btn1 = SavedIrButton(id = "b1", name = "键1", freqHz = 38000, rawUs = intArrayOf(9000, 4500, 560))
        val btn2 = SavedIrButton(id = "b2", name = "键2", freqHz = 38000, rawUs = intArrayOf(9000, 4500, 560))
        val devices = listOf(IrDevice("d1", "测试设备", DeviceType.CUSTOM, listOf(btn1, btn2)))
        val macro = IrMacro(
            id = "m_cancel",
            name = "可取消宏",
            steps = listOf(
                MacroStep("s1", "d1", "b1", delayAfterMs = 5000),
                MacroStep("s2", "d1", "b2", delayAfterMs = 500)
            )
        )

        // 场景 A：步间等待时取消，后续步骤绝不执行
        val transmittedA = mutableListOf<String>()
        var caughtCancellationInJob = false
        val job = launch {
            try {
                MacroRunner.run(
                    macro = macro,
                    devices = devices,
                    transmitFn = { btn ->
                        transmittedA.add(btn.id)
                        Result.success(Unit)
                    },
                    delayFn = {
                        kotlinx.coroutines.delay(10_000)
                    }
                )
            } catch (e: CancellationException) {
                caughtCancellationInJob = true
                throw e
            }
        }
        // 等第一步发射并进入等待后立即取消
        kotlinx.coroutines.delay(50)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue(caughtCancellationInJob)
        assertEquals(listOf("b1"), transmittedA)

        // 场景 B：transmitFn 内抛出 CancellationException，MacroRunner 绝不能吞掉转为 failedSteps
        var rethrown = false
        val deferred = async {
            try {
                MacroRunner.run(
                    macro = macro,
                    devices = devices,
                    transmitFn = { throw CancellationException("cancelled inside tx") }
                )
            } catch (e: CancellationException) {
                rethrown = true
                throw e
            }
        }
        try {
            deferred.await()
        } catch (_: CancellationException) {
            // expected
        }
        assertTrue(rethrown)
        assertTrue(deferred.isCancelled)
    }
}
