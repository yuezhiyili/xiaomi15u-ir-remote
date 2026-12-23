package com.xiaomi15u.irremote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * 场景宏执行过程中的实时进度快照。
 */
data class MacroRunProgress(
    val macroId: String,
    val macroName: String,
    val stepIndex: Int,
    val totalSteps: Int,
    val currentStepLabel: String,
    val phase: String,
    val waitingMs: Int = 0
)

/**
 * 场景宏执行完成后的统计汇总。
 */
data class MacroRunSummary(
    val completedSteps: Int,
    val skippedSteps: Int,
    val failedSteps: Int,
    val cancelled: Boolean,
    val message: String
)

/**
 * 纯 Kotlin 跨设备场景宏执行引擎：
 * - 按 (deviceId, buttonId) 动态解析最新按键，设备/按键被删或未录码时安全跳过并计数；
 * - 发射前与步间延时后均严格检查协程取消，绝不吞 CancellationException；
 * - 最后一步执行完或跳过最后一步时均不空等 delayAfterMs。
 */
object MacroRunner {

    const val PHASE_TRANSMITTING = "transmitting"
    const val PHASE_WAITING = "waiting"
    const val PHASE_SKIPPED = "skipped"
    const val PHASE_FAILED = "failed"

    suspend fun run(
        macro: IrMacro,
        devices: List<IrDevice>,
        transmitFn: suspend (SavedIrButton) -> Result<Unit>,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        onProgress: (MacroRunProgress) -> Unit = {}
    ): MacroRunSummary {
        currentCoroutineContext().ensureActive()

        val steps = macro.steps
        val total = steps.size
        if (total == 0) {
            return MacroRunSummary(
                completedSteps = 0,
                skippedSteps = 0,
                failedSteps = 0,
                cancelled = false,
                message = "场景宏「${macro.name}」还没有配置步骤"
            )
        }

        val deviceMap = devices.associateBy { it.id }
        var completed = 0
        var skipped = 0
        var failed = 0

        for ((index, step) in steps.withIndex()) {
            currentCoroutineContext().ensureActive()

            val device = deviceMap[step.deviceId]
            val button = device?.buttons?.firstOrNull { it.id == step.buttonId }
            val stepLabel = formatStepLabel(step, device, button)

            if (device == null || button == null || !button.isRecorded) {
                skipped++
                onProgress(
                    MacroRunProgress(
                        macroId = macro.id,
                        macroName = macro.name,
                        stepIndex = index,
                        totalSteps = total,
                        currentStepLabel = stepLabel,
                        phase = PHASE_SKIPPED,
                        waitingMs = 0
                    )
                )
                continue
            }

            onProgress(
                MacroRunProgress(
                    macroId = macro.id,
                    macroName = macro.name,
                    stepIndex = index,
                    totalSteps = total,
                    currentStepLabel = stepLabel,
                    phase = PHASE_TRANSMITTING,
                    waitingMs = 0
                )
            )

            val txResult = try {
                transmitFn(button)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                Result.failure(e)
            }

            currentCoroutineContext().ensureActive()

            if (txResult.isSuccess) {
                completed++
            } else {
                failed++
                onProgress(
                    MacroRunProgress(
                        macroId = macro.id,
                        macroName = macro.name,
                        stepIndex = index,
                        totalSteps = total,
                        currentStepLabel = stepLabel,
                        phase = PHASE_FAILED,
                        waitingMs = 0
                    )
                )
            }

            // 最后一步不需要额外等待；其余步骤若配置了正等待时长则延时并检查取消
            if (index < total - 1) {
                val waitMs = MacroStep.clampDelayMs(step.delayAfterMs)
                if (waitMs > 0) {
                    onProgress(
                        MacroRunProgress(
                            macroId = macro.id,
                            macroName = macro.name,
                            stepIndex = index,
                            totalSteps = total,
                            currentStepLabel = stepLabel,
                            phase = PHASE_WAITING,
                            waitingMs = waitMs
                        )
                    )
                    delayFn(waitMs.toLong())
                    currentCoroutineContext().ensureActive()
                }
            }
        }

        val summaryMessage = buildSummaryMessage(macro.name, completed, skipped, failed)
        return MacroRunSummary(
            completedSteps = completed,
            skippedSteps = skipped,
            failedSteps = failed,
            cancelled = false,
            message = summaryMessage
        )
    }

    private fun formatStepLabel(step: MacroStep, device: IrDevice?, button: SavedIrButton?): String {
        val devName = device?.name?.takeIf { it.isNotBlank() }
            ?: step.deviceName.takeIf { it.isNotBlank() }
            ?: "已删除设备"
        val btnName = button?.name?.takeIf { it.isNotBlank() }
            ?: step.buttonName.takeIf { it.isNotBlank() }
            ?: "已删除按键"
        return "$devName · $btnName"
    }

    private fun buildSummaryMessage(name: String, completed: Int, skipped: Int, failed: Int): String {
        val details = buildList {
            add("成功 $completed 步")
            if (skipped > 0) add("跳过 $skipped 步")
            if (failed > 0) add("失败 $failed 步")
        }.joinToString("，")
        return "⚡ 场景宏「$name」执行完成（$details）"
    }
}
