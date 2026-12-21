package com.xiaomi15u.irremote

import android.content.Context
import android.hardware.ConsumerIrManager

/**
 * 封装小米 15 Ultra 原生红外发射接口（ConsumerIrManager）。
 * 平时拔掉 ESP32-C3 学习头，纯裸机即可发射已保存的微秒级波形。
 */
class IrTransmitter(context: Context) {

    private val irManager: ConsumerIrManager? =
        context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    fun isAvailable(): Boolean = irManager?.hasIrEmitter() == true

    /**
     * 发射原始微秒交替数组 [mark, space, mark, ...]。
     * Android 官方规定单次 pattern 总时长不可超过 2 秒（2_000_000 us）。
     */
    fun transmitRaw(freqHz: Int, rawPatternUs: IntArray): Result<Unit> {
        val manager = irManager
            ?: return Result.failure(IllegalStateException("当前设备无 ConsumerIrManager 服务"))
        if (!manager.hasIrEmitter()) {
            return Result.failure(IllegalStateException("当前设备不支持红外发射"))
        }
        if (rawPatternUs.isEmpty()) {
            return Result.failure(IllegalArgumentException("红外波形为空"))
        }
        val totalUs = rawPatternUs.sumOf { it.toLong() }
        if (totalUs > 2_000_000L) {
            return Result.failure(IllegalArgumentException("波形总时长超过 Android 2 秒上限（当前 ${totalUs}us）"))
        }
        return runCatching {
            manager.transmit(freqHz, rawPatternUs)
        }
    }
}
