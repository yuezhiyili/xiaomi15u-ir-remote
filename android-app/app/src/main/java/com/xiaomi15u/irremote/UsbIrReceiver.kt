package com.xiaomi15u.irremote

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class CapturedIrFrame(
    val freqHz: Int,
    val rawUs: IntArray,
    val timestampMs: Long
)

/**
 * 通过 USB-C OTG 串口连接 ESP32-C3 SuperMini（115200 8N1），
 * 按行解析固件输出的 {"type":"ir_raw","freq_hz":38000,"raw_us":[...]} JSON。
 * 支持动态回调刷新、重连前清理旧连接与缓冲、断开自动通知及主动申请 USB 权限。
 */
class UsbIrReceiver(private val context: Context) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.xiaomi15u.irremote.USB_PERMISSION"
        private const val PC_BRIDGE_HOST = "127.0.0.1"
        private const val PC_BRIDGE_PORT = 19838
    }

    private var serialPort: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private var bridgeSocket: Socket? = null
    private var executor: ExecutorService? = null
    private val lineBuffer = StringBuilder()
    private val sessionSeq = AtomicLong(0L)

    @Volatile
    private var onFrameCallback: ((CapturedIrFrame) -> Unit)? = null

    @Volatile
    private var onStatusCallback: ((String) -> Unit)? = null

    @Volatile
    private var onDisconnectedCallback: ((String) -> Unit)? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    fun updateCallbacks(
        onFrame: (CapturedIrFrame) -> Unit,
        onStatus: (String) -> Unit,
        onDisconnected: (String) -> Unit
    ) {
        onFrameCallback = onFrame
        onStatusCallback = onStatus
        onDisconnectedCallback = onDisconnected
    }

    fun connect(
        onFrame: (CapturedIrFrame) -> Unit,
        onStatus: (String) -> Unit,
        onDisconnected: (String) -> Unit
    ): Boolean {
        disconnect()
        updateCallbacks(onFrame, onStatus, onDisconnected)

        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (drivers.isEmpty()) {
            // 真机未插 OTG 或在电脑 Android 模拟器中时，尝试自动连接电脑端本地串口桥接 (adb reverse 127.0.0.1:18765)
            return connectPcBridgeAsync(onStatus)
        }

        val driver = drivers.first()
        if (!usbManager.hasPermission(driver.device)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val intent = PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags
            )
            usbManager.requestPermission(driver.device, intent)
            onStatus("已弹出 USB 授权请求，请在系统弹窗中点击「允许」后再次点击连接")
            return false
        }

        val connection = usbManager.openDevice(driver.device)
        if (connection == null) {
            onStatus("无法打开 USB 设备，请重新插拔学习头后再试")
            return false
        }

        return try {
            val mySession = sessionSeq.incrementAndGet()
            val port = driver.ports.first()
            port.open(connection)
            port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port.dtr = true
            port.rts = true
            serialPort = port

            val manager = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    if (sessionSeq.get() != mySession) return
                    val chunk = String(data, Charsets.UTF_8)
                    synchronized(lineBuffer) {
                        if (sessionSeq.get() != mySession) return
                        lineBuffer.append(chunk)
                        var idx = lineBuffer.indexOf("\n")
                        while (idx >= 0) {
                            val line = lineBuffer.substring(0, idx).trim()
                            lineBuffer.delete(0, idx + 1)
                            parseLine(line, mySession)
                            idx = lineBuffer.indexOf("\n")
                        }
                        if (lineBuffer.length > 32 * 1024) {
                            lineBuffer.setLength(0)
                        }
                    }
                }

                override fun onRunError(e: Exception) {
                    // 仅当前活跃会话异常中断时才触发断开逻辑，避免主动断开或重连时旧线程反杀新连接
                    if (sessionSeq.get() != mySession || !isConnected) return
                    val reason = "USB 学习头已断开（${e.message ?: "连接中断"}）"
                    disconnect()
                    onDisconnectedCallback?.invoke(reason)
                }
            })
            ioManager = manager
            val exec = Executors.newSingleThreadExecutor()
            executor = exec
            exec.submit(manager)
            isConnected = true
            port.write("PING\n".toByteArray(), 500)
            onStatus("已连接 ESP32-C3 学习头，请点选下方按键并对准 VS1838B 按遥控器")
            true
        } catch (e: Exception) {
            onStatus("连接失败：${e.message}")
            disconnect()
            false
        }
    }

    private fun parseLine(line: String, mySession: Long) {
        if (sessionSeq.get() != mySession) return
        if (!line.startsWith("{")) return
        runCatching {
            val json = JSONObject(line)
            when (json.optString("type")) {
                "ir_raw" -> {
                    val freq = json.optInt("freq_hz", 38000)
                    val arr = json.getJSONArray("raw_us")
                    val raw = IntArray(arr.length()) { arr.getInt(it) }
                    onFrameCallback?.invoke(CapturedIrFrame(freq, raw, System.currentTimeMillis()))
                }
                "ready", "pong", "status" -> {
                    val board = json.optString("board", "ESP32-C3")
                    onStatusCallback?.invoke("$board 在线（GPIO${json.optInt("rx_gpio", 4)} 就绪）")
                }
                "bridge_waiting" -> {
                    onStatusCallback?.invoke(
                        json.optString("msg", "已连电脑桥接，请将 ESP32-C3 插到电脑 USB 口")
                    )
                }
            }
        }
    }

    private fun connectPcBridgeAsync(onStatus: (String) -> Unit): Boolean {
        val mySession = sessionSeq.incrementAndGet()
        isConnected = true
        onStatus("正在连接电脑 USB 串口桥接（127.0.0.1:$PC_BRIDGE_PORT）...")
        val exec = Executors.newSingleThreadExecutor()
        executor = exec
        exec.submit {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(PC_BRIDGE_HOST, PC_BRIDGE_PORT), 650)
                if (sessionSeq.get() != mySession) {
                    runCatching { sock.close() }
                    return@submit
                }
                bridgeSocket = sock
                sock.getOutputStream().write("PING\n".toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                onStatusCallback?.invoke("已通过电脑桥接连上 ESP32-C3，请点选下方按键并对准接收器按遥控器")

                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                while (sessionSeq.get() == mySession) {
                    val line = reader.readLine() ?: break
                    parseLine(line.trim(), mySession)
                }
                if (sessionSeq.get() == mySession && isConnected) {
                    disconnect()
                    onDisconnectedCallback?.invoke("电脑 USB 串口桥接已断开")
                }
            } catch (_: Exception) {
                if (sessionSeq.get() == mySession) {
                    disconnect()
                    onDisconnectedCallback?.invoke("未检测到 ESP32-C3（真机请插紧 OTG；电脑模拟器请先启动 USB 桥接）")
                }
            }
        }
        return true
    }

    fun disconnect() {
        // 先递增代际并置 false，使任何阻塞读被打断触发的 onRunError 立刻判定为过期会话
        sessionSeq.incrementAndGet()
        isConnected = false
        val oldManager = ioManager
        val oldPort = serialPort
        val oldSock = bridgeSocket
        val oldExec = executor
        ioManager = null
        serialPort = null
        bridgeSocket = null
        executor = null
        runCatching { oldManager?.stop() }
        runCatching { oldPort?.close() }
        runCatching { oldSock?.close() }
        runCatching { oldExec?.shutdownNow() }
        synchronized(lineBuffer) {
            lineBuffer.setLength(0)
        }
    }
}
