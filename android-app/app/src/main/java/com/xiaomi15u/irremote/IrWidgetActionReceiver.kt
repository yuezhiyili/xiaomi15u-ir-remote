package com.xiaomi15u.irremote

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 桌面小组件内部私有动作广播接收器（Manifest 中严格声明 android:exported="false"）。
 * - 仅接收同包 PendingIntent，Extra 仅含 appWidgetId / deviceId / buttonId（绝不透传 rawUs）；
 * - 走 goAsync() + 单线程 ExecutorService + try/finally finish()，不阻塞主线程且串行化红外 HAL 调用。
 */
class IrWidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        irExecutor.execute {
            try {
                when (action) {
                    ACTION_TRANSMIT_BUTTON -> handleTransmit(appContext, intent)
                    ACTION_SWITCH_DEVICE -> handleSwitchDevice(appContext, intent)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleTransmit(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID) ?: return
        val buttonId = intent.getStringExtra(EXTRA_BUTTON_ID) ?: return

        val repo = IrCodeRepository(context)
        val device = repo.loadDevices().firstOrNull { it.id == deviceId }
        val button = device?.buttons?.firstOrNull { it.id == buttonId && it.isRecorded }

        val statusMsg = if (button == null) {
            "按键已失效，请刷新小组件"
        } else {
            val res = IrTransmitter(context).transmitRaw(button.freqHz, button.rawUs)
            if (res.isSuccess) {
                "📡 已发射「${button.name}」"
            } else {
                "发射失败：${res.exceptionOrNull()?.message ?: "无红外硬件"}"
            }
        }

        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            IrRemoteWidgetProvider.updateWidget(
                context = context,
                appWidgetManager = AppWidgetManager.getInstance(context),
                appWidgetId = appWidgetId,
                statusOverride = statusMsg
            )
        }
    }

    private fun handleSwitchDevice(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        val devices = IrCodeRepository(context).loadDevices()
        if (devices.isEmpty()) return

        val currentId = IrRemoteWidgetProvider.getBoundDeviceId(context, appWidgetId)
        val currentIdx = devices.indexOfFirst { it.id == currentId }
        val nextDevice = devices[(currentIdx + 1) % devices.size]
        IrRemoteWidgetProvider.setBoundDeviceId(context, appWidgetId, nextDevice.id)

        IrRemoteWidgetProvider.updateWidget(
            context = context,
            appWidgetManager = AppWidgetManager.getInstance(context),
            appWidgetId = appWidgetId,
            statusOverride = "已切换至「${nextDevice.name}」"
        )
    }

    companion object {
        const val ACTION_TRANSMIT_BUTTON = "com.xiaomi15u.irremote.ACTION_WIDGET_TRANSMIT"
        const val ACTION_SWITCH_DEVICE = "com.xiaomi15u.irremote.ACTION_WIDGET_SWITCH_DEVICE"

        const val EXTRA_APP_WIDGET_ID = "com.xiaomi15u.irremote.EXTRA_APP_WIDGET_ID"
        const val EXTRA_DEVICE_ID = "com.xiaomi15u.irremote.EXTRA_DEVICE_ID"
        const val EXTRA_BUTTON_ID = "com.xiaomi15u.irremote.EXTRA_BUTTON_ID"

        private val irExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "IrWidgetTxThread").apply { isDaemon = true }
        }
    }
}
