package com.xiaomi15u.irremote

import android.content.Context
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import org.json.JSONObject
import java.util.concurrent.Executors

data class CapturedIrFrame(
    val freqHz: Int,
    val rawUs: IntArray,
    val timestampMs: Long
)

/**
 * 通过 USB-C OTG 串口连接 ESP32-C3 SuperMini（115200 8N1），
 * 按行解析固件输出的 {"type":"ir_raw","freq_hz":38000,"raw_us":[...]} JSON。
 */
class UsbIrReceiver(private val context: Context) {

    private var serialPort: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private val lineBuffer = StringBuilder()

    fun connect(
        onFrame: (CapturedIrFrame) -> Unit,
        onStatus: (String) -> Unit
    ): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (drivers.isEmpty()) {
            onStatus("未检测到 ESP32-C3（请确认 OTG 转接头与数据线已插紧）")
            return false
        }

        val driver = drivers.first()
        val connection = usbManager.openDevice(driver.device)
        if (connection == null) {
            onStatus("缺少 USB 权限，请在系统弹窗中点击允许")
            return false
        }

        return try {
            val port = driver.ports.first()
            port.open(connection)
            port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port.dtr = true
            port.rts = true
            serialPort = port

            val manager = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    val chunk = String(data, Charsets.UTF_8)
                    synchronized(lineBuffer) {
                        lineBuffer.append(chunk)
                        var idx = lineBuffer.indexOf("\n")
                        while (idx >= 0) {
                            val line = lineBuffer.substring(0, idx).trim()
                            lineBuffer.delete(0, idx + 1)
                            parseLine(line, onFrame, onStatus)
                            idx = lineBuffer.indexOf("\n")
                        }
                    }
                }

                override fun onRunError(e: Exception) {
                    onStatus("USB 串口断开：${e.message}")
                }
            })
            ioManager = manager
            Executors.newSingleThreadExecutor().submit(manager)
            port.write("PING\n".toByteArray(), 500)
            onStatus("已连接 ESP32-C3 学习头，请对准 VS1838B 按遥控器")
            true
        } catch (e: Exception) {
            onStatus("连接失败：${e.message}")
            disconnect()
            false
        }
    }

    private fun parseLine(
        line: String,
        onFrame: (CapturedIrFrame) -> Unit,
        onStatus: (String) -> Unit
    ) {
        if (!line.startsWith("{")) return
        runCatching {
            val json = JSONObject(line)
            when (json.optString("type")) {
                "ir_raw" -> {
                    val freq = json.optInt("freq_hz", 38000)
                    val arr = json.getJSONArray("raw_us")
                    val raw = IntArray(arr.length()) { arr.getInt(it) }
                    onFrame(CapturedIrFrame(freq, raw, System.currentTimeMillis()))
                }
                "ready", "pong", "status" -> {
                    onStatus("ESP32-C3 在线（GPIO${json.optInt("rx_gpio", 4)} 就绪）")
                }
            }
        }
    }

    fun disconnect() {
        runCatching { ioManager?.stop() }
        runCatching { serialPort?.close() }
        ioManager = null
        serialPort = null
    }
}
