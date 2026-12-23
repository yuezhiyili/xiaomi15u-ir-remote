package com.xiaomi15u.irremote

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews

/**
 * 桌面红外遥控小组件（AppWidgetProvider，exported="true" 仅接收系统 APPWIDGET_UPDATE / onDeleted）。
 * 所有按键发射与切换动作均通过同包非导出广播接收器 IrWidgetActionReceiver 执行，彻底防范第三方越权触发。
 */
class IrRemoteWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for (widgetId in appWidgetIds) {
            editor.remove(prefKeyForWidget(widgetId))
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "ir_remote_widget_prefs"
        private val BUTTON_VIEW_IDS = intArrayOf(
            R.id.widget_btn_1,
            R.id.widget_btn_2,
            R.id.widget_btn_3,
            R.id.widget_btn_4
        )

        private fun prefKeyForWidget(appWidgetId: Int): String = "widget_device_$appWidgetId"

        internal fun getBoundDeviceId(context: Context, appWidgetId: Int): String? {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(prefKeyForWidget(appWidgetId), null)
        }

        internal fun setBoundDeviceId(context: Context, appWidgetId: Int, deviceId: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(prefKeyForWidget(appWidgetId), deviceId)
                .apply()
        }

        fun refreshAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, IrRemoteWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(appContext, manager, id)
            }
        }

        internal fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            statusOverride: String? = null
        ) {
            val repo = IrCodeRepository(context)
            val devices = repo.loadDevices()
            val savedId = getBoundDeviceId(context, appWidgetId)
            val currentDevice = devices.firstOrNull { it.id == savedId }
                ?: devices.firstOrNull { d -> d.buttons.any { it.isRecorded } }
                ?: devices.firstOrNull()

            if (currentDevice != null && currentDevice.id != savedId) {
                setBoundDeviceId(context, appWidgetId, currentDevice.id)
            }

            val views = RemoteViews(context.packageName, R.layout.widget_ir_remote)

            if (currentDevice == null) {
                views.setTextViewText(R.id.widget_device_title, "尚未添加遥控器")
                views.setTextViewText(R.id.widget_status_text, statusOverride ?: "点击打开 App 添加设备或试码")
                views.setViewVisibility(R.id.widget_btn_switch, View.GONE)
                val openAppIntent = createOpenDevicePendingIntent(context, appWidgetId, null)
                views.setOnClickPendingIntent(R.id.widget_device_title, openAppIntent)
                views.setOnClickPendingIntent(R.id.widget_status_text, openAppIntent)
                for (viewId in BUTTON_VIEW_IDS) {
                    views.setViewVisibility(viewId, View.INVISIBLE)
                }
            } else {
                views.setTextViewText(
                    R.id.widget_device_title,
                    "${currentDevice.type.badge} ${currentDevice.name}"
                )
                val openDevIntent = createOpenDevicePendingIntent(context, appWidgetId, currentDevice.id)
                views.setOnClickPendingIntent(R.id.widget_device_title, openDevIntent)

                if (devices.size > 1) {
                    views.setViewVisibility(R.id.widget_btn_switch, View.VISIBLE)
                    views.setOnClickPendingIntent(
                        R.id.widget_btn_switch,
                        createSwitchDevicePendingIntent(context, appWidgetId)
                    )
                } else {
                    views.setViewVisibility(R.id.widget_btn_switch, View.GONE)
                }

                val coreButtons = selectCoreButtons(currentDevice)
                if (coreButtons.isEmpty()) {
                    views.setTextViewText(
                        R.id.widget_status_text,
                        statusOverride ?: "当前设备尚未录码，点标题打开录码"
                    )
                } else {
                    views.setTextViewText(
                        R.id.widget_status_text,
                        statusOverride ?: "已就绪 ${coreButtons.size} 个高频键 · 点击直发"
                    )
                }

                for (slot in BUTTON_VIEW_IDS.indices) {
                    val viewId = BUTTON_VIEW_IDS[slot]
                    val btn = coreButtons.getOrNull(slot)
                    if (btn != null) {
                        views.setViewVisibility(viewId, View.VISIBLE)
                        views.setTextViewText(viewId, btn.name)
                        views.setOnClickPendingIntent(
                            viewId,
                            createTransmitPendingIntent(
                                context = context,
                                appWidgetId = appWidgetId,
                                slot = slot,
                                deviceId = currentDevice.id,
                                buttonId = btn.id
                            )
                        )
                    } else {
                        views.setViewVisibility(viewId, View.INVISIBLE)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        internal fun selectCoreButtons(device: IrDevice): List<SavedIrButton> {
            val recorded = device.buttons.filter { it.isRecorded }
            if (recorded.isEmpty()) return emptyList()

            val selected = ArrayList<SavedIrButton>(4)
            val usedIds = HashSet<String>()

            fun pickFirst(predicate: (SavedIrButton) -> Boolean) {
                if (selected.size >= 4) return
                val found = recorded.firstOrNull { it.id !in usedIds && predicate(it) } ?: return
                usedIds.add(found.id)
                selected.add(found)
            }

            pickFirst { RemoteLayoutEngine.isPowerName(it.name) }
            pickFirst { it.name.contains("静音") || it.name.equals("Mute", ignoreCase = true) }
            pickFirst { isVolumeUpButtonName(it.name) }
            pickFirst { isVolumeDownButtonName(it.name) }

            for (btn in recorded) {
                if (selected.size >= 4) break
                if (usedIds.add(btn.id)) {
                    selected.add(btn)
                }
            }
            return selected
        }

        private fun createOpenDevicePendingIntent(
            context: Context,
            appWidgetId: Int,
            deviceId: String?
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("xiaomi15u-ir://widget/$appWidgetId/open/${deviceId ?: "home"}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!deviceId.isNullOrBlank()) {
                    putExtra(MainActivity.EXTRA_OPEN_DEVICE_ID, deviceId)
                }
            }
            val requestCode = appWidgetId * 10 + 9
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createSwitchDevicePendingIntent(
            context: Context,
            appWidgetId: Int
        ): PendingIntent {
            val intent = Intent(context, IrWidgetActionReceiver::class.java).apply {
                action = IrWidgetActionReceiver.ACTION_SWITCH_DEVICE
                data = Uri.parse("xiaomi15u-ir://widget/$appWidgetId/switch")
                putExtra(IrWidgetActionReceiver.EXTRA_APP_WIDGET_ID, appWidgetId)
            }
            val requestCode = appWidgetId * 10
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createTransmitPendingIntent(
            context: Context,
            appWidgetId: Int,
            slot: Int,
            deviceId: String,
            buttonId: String
        ): PendingIntent {
            val intent = Intent(context, IrWidgetActionReceiver::class.java).apply {
                action = IrWidgetActionReceiver.ACTION_TRANSMIT_BUTTON
                data = Uri.parse("xiaomi15u-ir://widget/$appWidgetId/btn/$slot/$buttonId")
                putExtra(IrWidgetActionReceiver.EXTRA_APP_WIDGET_ID, appWidgetId)
                putExtra(IrWidgetActionReceiver.EXTRA_DEVICE_ID, deviceId)
                putExtra(IrWidgetActionReceiver.EXTRA_BUTTON_ID, buttonId)
            }
            val requestCode = appWidgetId * 10 + (slot + 1)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

internal fun isVolumeUpButtonName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed == "音量+" ||
        trimmed == "音量加" ||
        trimmed.equals("VOL+", ignoreCase = true) ||
        trimmed.equals("VOL_UP", ignoreCase = true) ||
        trimmed.equals("VOLUME+", ignoreCase = true) ||
        trimmed.equals("VOLUME_UP", ignoreCase = true)
}

internal fun isVolumeDownButtonName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed == "音量-" ||
        trimmed == "音量减" ||
        trimmed.equals("VOL-", ignoreCase = true) ||
        trimmed.equals("VOL_DOWN", ignoreCase = true) ||
        trimmed.equals("VOLUME-", ignoreCase = true) ||
        trimmed.equals("VOLUME_DOWN", ignoreCase = true)
}
