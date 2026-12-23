package com.xiaomi15u.irremote

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MainActivity : ComponentActivity() {

    private lateinit var transmitter: IrTransmitter
    private lateinit var usbReceiver: UsbIrReceiver
    private lateinit var repository: IrCodeRepository
    private lateinit var macroRepository: IrMacroRepository
    private lateinit var photoRecognizer: RemotePhotoRecognizer
    private var cancelActiveMacroCallback: (() -> Unit)? = null
    private val pendingOpenDeviceIdState = mutableStateOf<String?>(null)
    private var volumeKeyHandler: ((isUp: Boolean, isRepeat: Boolean) -> Boolean)? = null
    private val interceptedVolumeKeys = mutableSetOf<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        transmitter = IrTransmitter(this)
        usbReceiver = UsbIrReceiver(this)
        repository = IrCodeRepository(this)
        macroRepository = IrMacroRepository(this)
        photoRecognizer = RemotePhotoRecognizer(this)

        intent?.getStringExtra(EXTRA_OPEN_DEVICE_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { pendingOpenDeviceIdState.value = it }

        val loadedDevices = repository.loadDevices()
        updateDynamicShortcuts(loadedDevices)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF1D4ED8),
                    secondary = Color(0xFF0F766E),
                    surface = Color(0xFFF8FAFC),
                    background = Color(0xFFF1F5F9)
                )
            ) {
                IrRemoteApp(
                    hasIrEmitter = transmitter.isAvailable(),
                    initialDevices = remember { loadedDevices },
                    onSaveDevices = { list ->
                        repository.saveDevices(list)
                        updateDynamicShortcuts(list)
                        IrRemoteWidgetProvider.refreshAllWidgets(this)
                    },
                    initialMacros = remember { macroRepository.loadMacros() },
                    onSaveMacros = { list -> macroRepository.saveMacros(list) },
                    pendingOpenDeviceId = pendingOpenDeviceIdState.value,
                    onConsumePendingOpenDeviceId = { pendingOpenDeviceIdState.value = null },
                    initialVolumeBlindEnabled = remember { loadVolumeBlindEnabled() },
                    onSetVolumeBlindEnabled = { enabled -> saveVolumeBlindEnabled(enabled) },
                    onRegisterVolumeKeyHandler = { handler ->
                        volumeKeyHandler = handler
                        if (handler == null) {
                            interceptedVolumeKeys.clear()
                        }
                    },
                    onRegisterMacroCancel = { cancelFn -> cancelActiveMacroCallback = cancelFn },
                    onCreateTemplate = { name, type -> repository.createDeviceFromTemplate(name, type) },
                    onExportIrText = { buttons -> repository.exportFlipperIr(buttons) },
                    onConnectUsb = { onFrame, onStatus, onDisconnected ->
                        usbReceiver.connect(
                            onFrame = { frame -> runOnUiThread { onFrame(frame) } },
                            onStatus = { msg -> runOnUiThread { onStatus(msg) } },
                            onDisconnected = { reason -> runOnUiThread { onDisconnected(reason) } }
                        )
                    },
                    onUpdateUsbCallbacks = { onFrame, onStatus, onDisconnected ->
                        usbReceiver.updateCallbacks(
                            onFrame = { frame -> runOnUiThread { onFrame(frame) } },
                            onStatus = { msg -> runOnUiThread { onStatus(msg) } },
                            onDisconnected = { reason -> runOnUiThread { onDisconnected(reason) } }
                        )
                    },
                    onDisconnectUsb = { usbReceiver.disconnect() },
                    onTransmit = { btn -> transmitter.transmitRaw(btn.freqHz, btn.rawUs) },
                    onReadUriText = { uri, maxBytes -> readUriText(uri, maxBytes) },
                    onWriteUriText = { uri, text -> writeUriText(uri, text) },
                    onGetUriDisplayName = { uri -> getUriDisplayName(uri) },
                    onDecodeUriBitmap = { uri -> decodeUriBitmap(uri) },
                    onRecognizePhoto = { bmp -> photoRecognizer.recognize(bmp) },
                    onLoadVisionConfig = { photoRecognizer.loadConfig() },
                    onSaveVisionConfig = { cfg -> photoRecognizer.saveConfig(cfg) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val targetId = intent.getStringExtra(EXTRA_OPEN_DEVICE_ID)
        if (!targetId.isNullOrBlank()) {
            pendingOpenDeviceIdState.value = targetId
        }
    }

    override fun onPause() {
        interceptedVolumeKeys.clear()
        super.onPause()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val handler = volumeKeyHandler
            if (handler != null) {
                val isUp = keyCode == KeyEvent.KEYCODE_VOLUME_UP
                val isRepeat = (event?.repeatCount ?: 0) > 0
                if (handler(isUp, isRepeat)) {
                    interceptedVolumeKeys.add(keyCode)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (interceptedVolumeKeys.remove(keyCode)) {
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        cancelActiveMacroCallback?.invoke()
        cancelActiveMacroCallback = null
        volumeKeyHandler = null
        interceptedVolumeKeys.clear()
        usbReceiver.disconnect()
        super.onDestroy()
    }

    private fun updateDynamicShortcuts(devices: List<IrDevice>) {
        runCatching {
            val manager = getSystemService(ShortcutManager::class.java) ?: return
            val ordered = devices.sortedByDescending { d -> d.buttons.count { it.isRecorded } }
            val topDevices = ordered.take(3)
            val shortcuts = topDevices.map { dev ->
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    putExtra(EXTRA_OPEN_DEVICE_ID, dev.id)
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val shortLabel = dev.name.trim().ifBlank { dev.type.label }.take(24)
                ShortcutInfo.Builder(this, "device_${dev.id}")
                    .setShortLabel(shortLabel)
                    .setLongLabel("${dev.type.badge} $shortLabel")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_widget_remote))
                    .setIntent(openIntent)
                    .build()
            }
            manager.dynamicShortcuts = shortcuts
        }
    }

    private fun loadVolumeBlindEnabled(): Boolean =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_VOLUME_BLIND, true)

    private fun saveVolumeBlindEnabled(enabled: Boolean) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_VOLUME_BLIND, enabled)
            .apply()
    }

    private fun readUriText(uri: Uri, maxBytes: Int = 2 * 1024 * 1024): Result<String> = runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    val mb = maxBytes / (1024 * 1024)
                    throw IllegalArgumentException("文件超过 ${mb} MiB 上限")
                }
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        } ?: throw IllegalStateException("无法读取所选文件")
    }

    companion object {
        const val EXTRA_OPEN_DEVICE_ID = "com.xiaomi15u.irremote.EXTRA_OPEN_DEVICE_ID"
        private const val PREFS_NAME = "ir_remote_prefs"
        private const val KEY_VOLUME_BLIND = "volume_key_blind_enabled"
    }

    private fun writeUriText(uri: Uri, text: String): Result<Unit> = runCatching {
        contentResolver.openOutputStream(uri)?.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: throw IllegalStateException("无法写入目标文件")
    }

    // Android 29+ ImageDecoder 原生解码：自动应用 EXIF 旋转并按最长边 <= 1600px 等比降采样防 OOM（须在 IO 线程调用）
    private fun decodeUriBitmap(uri: Uri): Result<Bitmap> = runCatching {
        val source = ImageDecoder.createSource(contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = maxOf(w, h)
            if (longest > 1600) {
                val ratio = 1600f / longest.toFloat()
                decoder.setTargetSize(
                    (w * ratio).toInt().coerceAtLeast(1),
                    (h * ratio).toInt().coerceAtLeast(1)
                )
            }
        }
    }

    private fun getUriDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name.substringBeforeLast('.')
            }
        }
        return "导入的遥控器"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IrRemoteApp(
    hasIrEmitter: Boolean,
    initialDevices: List<IrDevice>,
    onSaveDevices: (List<IrDevice>) -> Unit,
    initialMacros: List<IrMacro>,
    onSaveMacros: (List<IrMacro>) -> Unit,
    pendingOpenDeviceId: String?,
    onConsumePendingOpenDeviceId: () -> Unit,
    initialVolumeBlindEnabled: Boolean,
    onSetVolumeBlindEnabled: (Boolean) -> Unit,
    onRegisterVolumeKeyHandler: (((Boolean, Boolean) -> Boolean)?) -> Unit,
    onRegisterMacroCancel: ((() -> Unit)?) -> Unit,
    onCreateTemplate: (String, DeviceType) -> IrDevice,
    onExportIrText: (List<SavedIrButton>) -> String,
    onConnectUsb: ((CapturedIrFrame) -> Unit, (String) -> Unit, (String) -> Unit) -> Boolean,
    onUpdateUsbCallbacks: ((CapturedIrFrame) -> Unit, (String) -> Unit, (String) -> Unit) -> Unit,
    onDisconnectUsb: () -> Unit,
    onTransmit: (SavedIrButton) -> Result<Unit>,
    onReadUriText: (Uri, Int) -> Result<String>,
    onWriteUriText: (Uri, String) -> Result<Unit>,
    onGetUriDisplayName: (Uri) -> String,
    onDecodeUriBitmap: (Uri) -> Result<Bitmap>,
    onRecognizePhoto: suspend (Bitmap) -> RecognizedRemotePlan,
    onLoadVisionConfig: () -> VisionApiConfig,
    onSaveVisionConfig: (VisionApiConfig) -> Unit
) {
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf(initialDevices) }
    var macros by remember { mutableStateOf(initialMacros) }
    var activeDeviceId by remember { mutableStateOf<String?>(null) }
    var volumeBlindEnabled by remember { mutableStateOf(initialVolumeBlindEnabled) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }
    var showPhotoRecognizeDialog by remember { mutableStateOf(false) }
    var showCatalogDialog by remember { mutableStateOf(false) }
    var showBackupMenuDialog by remember { mutableStateOf(false) }
    var pendingBackupPayload by remember { mutableStateOf<FullBackupPayload?>(null) }
    var showOverwriteBackupConfirm by remember { mutableStateOf(false) }
    var pendingDeleteDevice by remember { mutableStateOf<IrDevice?>(null) }
    var showMacroEditorDialog by remember { mutableStateOf(false) }
    var editingMacro by remember { mutableStateOf<IrMacro?>(null) }
    var pendingDeleteMacro by remember { mutableStateOf<IrMacro?>(null) }
    var runningMacroProgress by remember { mutableStateOf<MacroRunProgress?>(null) }
    var runningMacroJob by remember { mutableStateOf<Job?>(null) }
    var statusBanner by remember {
        mutableStateOf(
            if (hasIrEmitter) "红外发射器就绪 · 选择设备即可遥控"
            else "⚠️ 当前设备未检测到红外发射器"
        )
    }

    val activeDevice = devices.firstOrNull { it.id == activeDeviceId }

    fun updateDevices(newList: List<IrDevice>) {
        devices = newList
        onSaveDevices(newList)
    }

    fun updateMacros(newList: List<IrMacro>) {
        macros = newList
        onSaveMacros(newList)
    }

    fun cancelRunningMacro(bannerMessage: String? = null) {
        val job = runningMacroJob
        if (job != null && job.isActive) {
            job.cancel()
        }
        runningMacroJob = null
        runningMacroProgress = null
        if (bannerMessage != null) {
            statusBanner = bannerMessage
        }
    }

    fun openDevice(id: String, cancelReason: String? = null) {
        if (runningMacroJob?.isActive == true) {
            cancelRunningMacro(cancelReason)
        }
        activeDeviceId = id
    }

    fun startMacro(macro: IrMacro) {
        if (!hasIrEmitter) {
            statusBanner = "⚠️ 当前设备未检测到红外发射器，无法执行场景宏"
            return
        }
        if (runningMacroJob?.isActive == true) {
            statusBanner = "已有场景宏正在执行，请等待完成或先点击「停止」"
            return
        }
        if (macro.steps.isEmpty()) {
            statusBanner = "场景宏「${macro.name}」还没有步骤，请先点击编辑添加"
            return
        }
        statusBanner = "⚡ 正在执行场景宏「${macro.name}」..."
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val summary = MacroRunner.run(
                    macro = macro,
                    devices = devices,
                    transmitFn = { btn ->
                        withContext(Dispatchers.IO) {
                            onTransmit(btn)
                        }
                    },
                    onProgress = { progress ->
                        if (runningMacroJob === job) {
                            runningMacroProgress = progress
                        }
                    }
                )
                if (runningMacroJob === job) {
                    statusBanner = summary.message
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (runningMacroJob === job) {
                    runningMacroProgress = null
                    runningMacroJob = null
                }
            }
        }
        runningMacroJob = job
        job.start()
    }

    LaunchedEffect(pendingOpenDeviceId) {
        val targetId = pendingOpenDeviceId ?: return@LaunchedEffect
        onConsumePendingOpenDeviceId()
        val matched = devices.firstOrNull { it.id == targetId }
        if (matched != null) {
            openDevice(matched.id)
        } else {
            activeDeviceId = null
            statusBanner = "快捷方式对应的遥控器已被删除，已返回首页"
        }
    }

    LaunchedEffect(activeDeviceId) {
        if (activeDeviceId != null && runningMacroJob?.isActive == true) {
            cancelRunningMacro("已进入设备页，场景宏已停止")
        }
    }

    DisposableEffect(Unit) {
        onRegisterMacroCancel { cancelRunningMacro() }
        onDispose {
            cancelRunningMacro()
            onRegisterMacroCancel(null)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onReadUriText(uri, 2 * 1024 * 1024).onSuccess { text ->
            val parsed = FlipperIrParser.parse(text)
            if (parsed.buttons.isEmpty()) {
                statusBanner = "导入失败：未找到有效红外按键（跳过 ${parsed.skippedUnsupported} 个）"
            } else {
                val devName = onGetUriDisplayName(uri)
                val newDev = IrDevice(
                    id = UUID.randomUUID().toString(),
                    name = devName,
                    type = DeviceType.CUSTOM,
                    buttons = parsed.buttons.map { sig ->
                        SavedIrButton(
                            id = UUID.randomUUID().toString(),
                            name = sig.name,
                            freqHz = sig.freqHz,
                            rawUs = sig.rawUs,
                            protocol = sig.code?.protocol,
                            addressHex = sig.code?.addressHex,
                            commandHex = sig.code?.commandHex
                        )
                    }
                )
                updateDevices(devices + newDev)
                openDevice(newDev.id)
                statusBanner = "已导入「$devName」共 ${parsed.buttons.size} 个按键（跳过 ${parsed.skippedUnsupported} 个）"
            }
        }.onFailure { err ->
            statusBanner = "导入失败：${err.message}"
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshotDevices = devices
        val snapshotMacros = macros
        statusBanner = "正在导出整机备份..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                val json = FullBackupManager.serialize(snapshotDevices, snapshotMacros)
                onWriteUriText(uri, json)
            }
            res.onSuccess {
                statusBanner = "💾 已导出整机备份：${snapshotDevices.size} 台设备、${snapshotMacros.size} 条场景宏"
            }.onFailure { err ->
                statusBanner = "整机备份导出失败：${err.message}"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        statusBanner = "正在读取整机备份文件..."
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                onReadUriText(uri, FullBackupManager.MAX_BACKUP_BYTES).mapCatching { text ->
                    FullBackupManager.parse(text).getOrThrow()
                }
            }
            parsed.onSuccess { payload ->
                pendingBackupPayload = payload
                statusBanner = "已解析备份：${payload.devices.size} 台设备 / ${payload.macros.size} 条场景宏，请选择还原方式"
            }.onFailure { err ->
                statusBanner = "备份还原失败：${err.message}"
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val dev = activeDevice ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val recorded = dev.buttons.filter { it.isRecorded }
        if (recorded.isEmpty()) {
            statusBanner = "「${dev.name}」还没有已录按键，无法导出"
            return@rememberLauncherForActivityResult
        }
        val text = onExportIrText(recorded)
        onWriteUriText(uri, text)
            .onSuccess { statusBanner = "已导出「${dev.name}」共 ${recorded.size} 个按键 (.ir)" }
            .onFailure { err -> statusBanner = "导出失败：${err.message}" }
    }

    if (activeDevice == null) {
        DeviceListScreen(
            devices = devices,
            macros = macros,
            runningMacroProgress = runningMacroProgress,
            statusBanner = statusBanner,
            onOpenDevice = { target ->
                openDevice(target.id, "⏹️ 已停止场景宏并进入「${target.name}」")
            },
            onRequestDeleteDevice = { target -> pendingDeleteDevice = target },
            onOpenAddDialog = { showAddDeviceDialog = true },
            onOpenPhotoRecognize = { showPhotoRecognizeDialog = true },
            onOpenCatalog = { showCatalogDialog = true },
            onOpenBackup = { showBackupMenuDialog = true },
            onImportIr = { importLauncher.launch(arrayOf("*/*")) },
            onRunMacro = { macro -> startMacro(macro) },
            onStopMacro = { cancelRunningMacro("⏹️ 已手动停止场景宏") },
            onOpenCreateMacro = {
                editingMacro = null
                showMacroEditorDialog = true
            },
            onOpenEditMacro = { macro ->
                if (runningMacroProgress?.macroId == macro.id) {
                    cancelRunningMacro("⏹️ 已停止场景宏「${macro.name}」以进行编辑")
                }
                editingMacro = macro
                showMacroEditorDialog = true
            },
            onRequestDeleteMacro = { macro -> pendingDeleteMacro = macro }
        )
    } else {
        BackHandler {
            onDisconnectUsb()
            activeDeviceId = null
        }
        DeviceRemoteScreen(
            device = activeDevice,
            statusBanner = statusBanner,
            volumeBlindEnabled = volumeBlindEnabled,
            onToggleVolumeBlind = { enabled ->
                volumeBlindEnabled = enabled
                onSetVolumeBlindEnabled(enabled)
                statusBanner = if (enabled) {
                    "🔊 已开启侧边物理音量键盲操"
                } else {
                    "已关闭侧边物理音量键盲操（恢复调节手机音量）"
                }
            },
            onRegisterVolumeKeyHandler = onRegisterVolumeKeyHandler,
            onBack = {
                onDisconnectUsb()
                activeDeviceId = null
            },
            onMutateDevice = { transform ->
                val targetId = activeDevice.id
                var mutated: IrDevice? = null
                val nextList = devices.map { dev ->
                    if (dev.id == targetId) {
                        transform(dev).also { mutated = it }
                    } else dev
                }
                updateDevices(nextList)
                mutated
            },
            onConnectUsb = onConnectUsb,
            onUpdateUsbCallbacks = onUpdateUsbCallbacks,
            onDisconnectUsb = onDisconnectUsb,
            onTransmit = onTransmit,
            onExportIr = {
                val safeName = activeDevice.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                exportLauncher.launch("$safeName.ir")
            },
            onStatusChange = { statusBanner = it }
        )
    }

    if (showCatalogDialog) {
        CatalogTestDialog(
            hasIrEmitter = hasIrEmitter,
            onTransmit = onTransmit,
            onDismiss = { showCatalogDialog = false },
            onSaveDevice = { newDev ->
                updateDevices(devices + newDev)
                showCatalogDialog = false
                openDevice(newDev.id)
                statusBanner = "📚 已从离线码库保存「${newDev.name}」（${newDev.buttons.size} 个按键即点即用）"
            }
        )
    }

    if (showBackupMenuDialog) {
        BackupMenuDialog(
            deviceCount = devices.size,
            macroCount = macros.size,
            onDismiss = { showBackupMenuDialog = false },
            onExportBackup = {
                showBackupMenuDialog = false
                exportBackupLauncher.launch("xiaomi15u-ir-backup.json")
            },
            onImportBackup = {
                showBackupMenuDialog = false
                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
            }
        )
    }

    pendingBackupPayload?.let { payload ->
        if (!showOverwriteBackupConfirm) {
            BackupRestorePreviewDialog(
                payload = payload,
                existingDeviceCount = devices.size,
                existingMacroCount = macros.size,
                onDismiss = { pendingBackupPayload = null },
                onMergeRestore = {
                    val merged = FullBackupManager.mergeBackup(devices, macros, payload)
                    updateDevices(merged.devices)
                    updateMacros(merged.macros)
                    pendingBackupPayload = null
                    statusBanner = "💾 已合并还原：新增 ${merged.addedDevices} 台设备、${merged.addedMacros} 条场景宏"
                },
                onRequestOverwrite = {
                    showOverwriteBackupConfirm = true
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showOverwriteBackupConfirm = false },
                title = { Text("确认覆盖整机数据？", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "覆盖还原将清空当前全部 ${devices.size} 台设备和 ${macros.size} 条场景宏，并替换为备份中的 ${payload.devices.size} 台设备、${payload.macros.size} 条场景宏。\n\n此操作不可撤销，确定继续吗？"
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            cancelRunningMacro()
                            activeDeviceId = null
                            updateDevices(payload.devices)
                            updateMacros(payload.macros)
                            showOverwriteBackupConfirm = false
                            pendingBackupPayload = null
                            statusBanner = "💾 已覆盖还原：${payload.devices.size} 台设备、${payload.macros.size} 条场景宏"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Text("确认覆盖还原", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showOverwriteBackupConfirm = false }) {
                        Text("返回")
                    }
                }
            )
        }
    }

    if (showPhotoRecognizeDialog) {
        PhotoRecognizeDialog(
            initialConfig = remember { onLoadVisionConfig() },
            onSaveConfig = onSaveVisionConfig,
            onDecodeUriBitmap = onDecodeUriBitmap,
            onRecognizePhoto = onRecognizePhoto,
            onDismiss = { showPhotoRecognizeDialog = false },
            onCreateDevice = { name, type, buttonNames ->
                val newDev = IrDevice(
                    id = UUID.randomUUID().toString(),
                    name = name.trim().ifBlank { type.label },
                    type = type,
                    buttons = buttonNames.map { label ->
                        SavedIrButton(id = UUID.randomUUID().toString(), name = label)
                    }
                )
                updateDevices(devices + newDev)
                showPhotoRecognizeDialog = false
                openDevice(newDev.id)
                statusBanner = "📷 识图建键完成：「${newDev.name}」共 ${newDev.buttons.size} 个键，连上学习头即可逐个录码"
            }
        )
    }

    if (showAddDeviceDialog) {
        AddDeviceDialog(
            onDismiss = { showAddDeviceDialog = false },
            onConfirm = { name, type ->
                val newDev = onCreateTemplate(name, type)
                updateDevices(devices + newDev)
                showAddDeviceDialog = false
                openDevice(newDev.id)
                statusBanner = "已创建「${newDev.name}」，已进入录码模式，连上学习头即可逐个录码"
            }
        )
    }

    // 删除设备二次确认
    pendingDeleteDevice?.let { target ->
        val recordedCount = target.buttons.count { it.isRecorded }
        AlertDialog(
            onDismissRequest = { pendingDeleteDevice = null },
            title = { Text("确认删除设备？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (recordedCount > 0) {
                        "确定删除「${target.name}」吗？\n该设备已录制的 $recordedCount 个红外按键将被永久清除，无法恢复。"
                    } else {
                        "确定删除「${target.name}」吗？"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        updateDevices(devices.filterNot { it.id == target.id })
                        statusBanner = "已删除设备「${target.name}」"
                        pendingDeleteDevice = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("确认删除", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDevice = null }) {
                    Text("取消")
                }
            }
        )
    }

    if (showMacroEditorDialog) {
        MacroEditorDialog(
            initialMacro = editingMacro,
            devices = devices,
            onDismiss = {
                showMacroEditorDialog = false
                editingMacro = null
            },
            onSave = { savedMacro ->
                val exists = macros.any { it.id == savedMacro.id }
                val next = if (exists) {
                    macros.map { if (it.id == savedMacro.id) savedMacro else it }
                } else {
                    macros + savedMacro
                }
                updateMacros(next)
                showMacroEditorDialog = false
                editingMacro = null
                statusBanner = if (exists) {
                    "已更新场景宏「${savedMacro.name}」（共 ${savedMacro.steps.size} 步）"
                } else {
                    "已创建场景宏「${savedMacro.name}」（共 ${savedMacro.steps.size} 步）"
                }
            }
        )
    }

    // 删除场景宏二次确认
    pendingDeleteMacro?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMacro = null },
            title = { Text("确认删除场景宏？", fontWeight = FontWeight.Bold) },
            text = {
                Text("确定删除场景宏「${target.iconBadge} ${target.name}」（共 ${target.steps.size} 步）吗？删除后无法恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (runningMacroProgress?.macroId == target.id) {
                            cancelRunningMacro()
                        }
                        updateMacros(macros.filterNot { it.id == target.id })
                        statusBanner = "已删除场景宏「${target.name}」"
                        pendingDeleteMacro = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("确认删除", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMacro = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceListScreen(
    devices: List<IrDevice>,
    macros: List<IrMacro>,
    runningMacroProgress: MacroRunProgress?,
    statusBanner: String,
    onOpenDevice: (IrDevice) -> Unit,
    onRequestDeleteDevice: (IrDevice) -> Unit,
    onOpenAddDialog: () -> Unit,
    onOpenPhotoRecognize: () -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenBackup: () -> Unit,
    onImportIr: () -> Unit,
    onRunMacro: (IrMacro) -> Unit,
    onStopMacro: () -> Unit,
    onOpenCreateMacro: () -> Unit,
    onOpenEditMacro: (IrMacro) -> Unit,
    onRequestDeleteMacro: (IrMacro) -> Unit
) {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的万能遥控器", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = onOpenPhotoRecognize) {
                        Text("📷 识图建键")
                    }
                    TextButton(onClick = onImportIr) {
                        Text("导入 .ir")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onOpenAddDialog,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            ) {
                Text("+ 添加设备", fontWeight = FontWeight.SemiBold)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Surface(
                color = Color(0xFFEFF6FF),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = statusBanner,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF1E3A8A)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenCatalog,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(38.dp)
                ) {
                    Text("📚 码库试码", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onOpenBackup,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(38.dp)
                ) {
                    Text("💾 整机备份 / 还原", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }

            if (devices.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    MacroSection(
                        macros = macros,
                        devices = devices,
                        runningMacroProgress = runningMacroProgress,
                        onRunMacro = onRunMacro,
                        onStopMacro = onStopMacro,
                        onOpenCreateMacro = onOpenCreateMacro,
                        onOpenEditMacro = onOpenEditMacro,
                        onRequestDeleteMacro = onRequestDeleteMacro
                    )

                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 36.dp)
                        ) {
                            Text("🎛️", fontSize = 52.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("还没有遥控器设备", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "点右下角「+ 添加设备」，选好类型（如音箱/电视/空调）\n自动生成遥控器面板，插上学习头即可逐个录码",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF64748B),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "macro_section", span = { GridItemSpan(maxLineSpan) }) {
                        MacroSection(
                            macros = macros,
                            devices = devices,
                            runningMacroProgress = runningMacroProgress,
                            onRunMacro = onRunMacro,
                            onStopMacro = onStopMacro,
                            onOpenCreateMacro = onOpenCreateMacro,
                            onOpenEditMacro = onOpenEditMacro,
                            onRequestDeleteMacro = onRequestDeleteMacro
                        )
                    }

                    item(key = "devices_header", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = "📱 遥控器设备（${devices.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF334155),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    items(devices, key = { it.id }) { dev ->
                        val recorded = dev.buttons.count { it.isRecorded }
                        val total = dev.buttons.size.coerceAtLeast(1)
                        val progress = recorded.toFloat() / total.toFloat()

                        ElevatedCard(
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDevice(dev) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(dev.type.badge, fontSize = 28.sp)
                                    Surface(
                                        color = Color(0xFFFEE2E2),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.clickable { onRequestDeleteDevice(dev) }
                                    ) {
                                        Text(
                                            text = "删除",
                                            fontSize = 11.sp,
                                            color = Color(0xFFB91C1C),
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = dev.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${dev.type.label} · 已录 $recorded / ${dev.buttons.size} 键",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (recorded > 0) Color(0xFF0F766E) else Color(0xFF64748B)
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = if (recorded > 0) Color(0xFF0F766E) else Color(0xFFCBD5E1),
                                    trackColor = Color(0xFFE2E8F0)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroSection(
    macros: List<IrMacro>,
    devices: List<IrDevice>,
    runningMacroProgress: MacroRunProgress?,
    onRunMacro: (IrMacro) -> Unit,
    onStopMacro: () -> Unit,
    onOpenCreateMacro: () -> Unit,
    onOpenEditMacro: (IrMacro) -> Unit,
    onRequestDeleteMacro: (IrMacro) -> Unit
) {
    val deviceMap = remember(devices) { devices.associateBy { it.id } }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⚡ 一键场景宏",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0F172A)
                )
                FilledTonalButton(
                    onClick = onOpenCreateMacro,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("+ 新建宏", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // 运行中进度条 + 红色停止按钮
            runningMacroProgress?.let { prog ->
                val fraction = ((prog.stepIndex + 1).toFloat() / prog.totalSteps.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                val phaseText = when (prog.phase) {
                    MacroRunner.PHASE_TRANSMITTING -> "正在发射：${prog.currentStepLabel}"
                    MacroRunner.PHASE_WAITING -> "等待 ${formatDelayLabel(prog.waitingMs)} 后执行下一步..."
                    MacroRunner.PHASE_SKIPPED -> "已跳过无效步骤：${prog.currentStepLabel}"
                    MacroRunner.PHASE_FAILED -> "发射失败：${prog.currentStepLabel}"
                    else -> prog.currentStepLabel
                }
                Surface(
                    color = Color(0xFFFEF3C7),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "正在运行「${prog.macroName}」(${prog.stepIndex + 1}/${prog.totalSteps})",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF78350F),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = phaseText,
                                    fontSize = 11.sp,
                                    color = Color(0xFF92400E),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onStopMacro,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("⏹ 停止", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Color(0xFFD97706),
                            trackColor = Color(0xFFFDE68A)
                        )
                    }
                }
            }

            if (macros.isEmpty()) {
                Text(
                    text = "把多个设备的常用按键串成一键动作（例如：观影模式 = 开电视 → 等2秒 → 开音箱）",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF64748B)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    macros.forEach { macro ->
                        val isRunningThis = runningMacroProgress?.macroId == macro.id
                        val isAnyRunning = runningMacroProgress != null
                        val invalidCount = macro.steps.count { step ->
                            val btn = deviceMap[step.deviceId]?.buttons?.firstOrNull { it.id == step.buttonId }
                            btn == null || !btn.isRecorded
                        }

                        Surface(
                            color = if (isRunningThis) Color(0xFFEFF6FF) else Color(0xFFF8FAFC),
                            border = BorderStroke(
                                1.dp,
                                if (isRunningThis) Color(0xFF2563EB) else Color(0xFFE2E8F0)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(macro.iconBadge.ifBlank { "⚡" }, fontSize = 22.sp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = macro.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF0F172A),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append("共 ${macro.steps.size} 步")
                                            if (invalidCount > 0) append(" · ⚠️ $invalidCount 步已失效/未录码")
                                        },
                                        fontSize = 11.sp,
                                        color = if (invalidCount > 0) Color(0xFFB45309) else Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = { onRunMacro(macro) },
                                    enabled = !isAnyRunning,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F766E)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text(
                                        text = if (isRunningThis) "运行中" else "▶ 运行",
                                        fontSize = 12.sp,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Surface(
                                    color = Color(0xFFE2E8F0),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable { onOpenEditMacro(macro) }
                                ) {
                                    Text(
                                        text = "编辑",
                                        fontSize = 11.sp,
                                        color = Color(0xFF334155),
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                                Surface(
                                    color = Color(0xFFFEE2E2),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable { onRequestDeleteMacro(macro) }
                                ) {
                                    Text(
                                        text = "删",
                                        fontSize = 11.sp,
                                        color = Color(0xFFB91C1C),
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDelayLabel(ms: Int): String {
    val clamped = MacroStep.clampDelayMs(ms)
    return if (clamped >= 1000 && clamped % 100 == 0) {
        val sec = clamped / 1000
        val tenth = (clamped % 1000) / 100
        if (tenth == 0) "${sec}s" else "${sec}.${tenth}s"
    } else {
        "${clamped}ms"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DeviceRemoteScreen(
    device: IrDevice,
    statusBanner: String,
    volumeBlindEnabled: Boolean,
    onToggleVolumeBlind: (Boolean) -> Unit,
    onRegisterVolumeKeyHandler: (((Boolean, Boolean) -> Boolean)?) -> Unit,
    onBack: () -> Unit,
    onMutateDevice: ((IrDevice) -> IrDevice) -> IrDevice?,
    onConnectUsb: ((CapturedIrFrame) -> Unit, (String) -> Unit, (String) -> Unit) -> Boolean,
    onUpdateUsbCallbacks: ((CapturedIrFrame) -> Unit, (String) -> Unit, (String) -> Unit) -> Unit,
    onDisconnectUsb: () -> Unit,
    onTransmit: (SavedIrButton) -> Result<Unit>,
    onExportIr: () -> Unit,
    onStatusChange: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var isRecordMode by remember(device.id) { mutableStateOf(device.buttons.none { it.isRecorded }) }
    var usbConnected by remember { mutableStateOf(false) }
    var armedButtonId by remember { mutableStateOf<String?>(null) }
    var autoAdvance by remember { mutableStateOf(true) }
    var autoAdvanceCooldownUntilMs by remember { mutableStateOf(0L) }
    var rxFrameCount by remember { mutableStateOf(0) }
    var txLedLit by remember { mutableStateOf(false) }
    var txLedJob by remember { mutableStateOf<Job?>(null) }
    var showNumpad by remember(device.id) { mutableStateOf(false) }

    var showAddButtonDialog by remember { mutableStateOf(false) }
    var showRenameDeviceDialog by remember { mutableStateOf(false) }
    var editingButton by remember { mutableStateOf<SavedIrButton?>(null) }
    var pendingDeleteButton by remember { mutableStateOf<SavedIrButton?>(null) }

    var lastVolumeFireMs by remember { mutableStateOf(0L) }
    var volumeFireJob by remember { mutableStateOf<Job?>(null) }

    // 关键修复：
    // 1. 每次重组通过 SideEffect 刷新到 UsbIrReceiver；
    // 2. 通过 onMutateDevice 基于最新设备状态原子变换，彻底避免连续帧在重组间隙覆盖丢码；
    // 3. 自动顺延下一键后设置 550ms 防连录冷却窗口，避免非 NEC Repeat 遥控器单次按压污染下一键；
    // 4. 遥控模式下忽略到达的红外杂波。
    val handleIncomingFrame: (CapturedIrFrame) -> Unit = { frame ->
        if (isRecordMode) {
            rxFrameCount += 1
            val decoded = NecProtocolDecoder.decode(frame.rawUs)
            val nowMs = SystemClock.elapsedRealtime()
            if (decoded !is NecProtocolDecoder.Repeat && nowMs >= autoAdvanceCooldownUntilMs) {
                val targetId = armedButtonId
                if (targetId == null) {
                    onStatusChange("已收到红外信号（第 $rxFrameCount 帧 · ${frame.rawUs.size}段），请先点选下方一个按键再按遥控器")
                } else {
                    val code = decoded as? NecProtocolDecoder.Code
                    var boundBtnName = "按键"
                    var boundIdx = -1
                    val updatedDevice = onMutateDevice { latestDev ->
                        boundIdx = latestDev.buttons.indexOfFirst { it.id == targetId }
                        boundBtnName = latestDev.buttons.getOrNull(boundIdx)?.name ?: "按键"
                        val updatedBtns = latestDev.buttons.map { b ->
                            if (b.id == targetId) {
                                b.copy(
                                    freqHz = frame.freqHz,
                                    rawUs = frame.rawUs,
                                    protocol = code?.protocol,
                                    addressHex = code?.addressHex,
                                    commandHex = code?.commandHex
                                )
                            } else b
                        }
                        latestDev.copy(buttons = updatedBtns)
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                    val tag = code?.label ?: "${frame.rawUs.size}段 Raw"
                    val latestBtns = updatedDevice?.buttons ?: emptyList()
                    if (autoAdvance) {
                        val nextUnrecorded = latestBtns.drop((boundIdx + 1).coerceAtLeast(0))
                            .firstOrNull { !it.isRecorded }
                            ?: latestBtns.firstOrNull { !it.isRecorded }
                        if (nextUnrecorded != null) {
                            armedButtonId = nextUnrecorded.id
                            autoAdvanceCooldownUntilMs = SystemClock.elapsedRealtime() + 550L
                            onStatusChange("✅ 已绑定「$boundBtnName」（$tag）→ 自动等待下一键「${nextUnrecorded.name}」")
                        } else {
                            armedButtonId = null
                            autoAdvanceCooldownUntilMs = 0L
                            onStatusChange("🎉 已绑定「$boundBtnName」（$tag），全部按键录码完成！可切到遥控模式使用")
                        }
                    } else {
                        armedButtonId = null
                        autoAdvanceCooldownUntilMs = 0L
                        onStatusChange("✅ 已绑定「$boundBtnName」（$tag），请继续点下一个按键录码")
                    }
                }
            }
        }
    }

    val handleUsbStatus: (String) -> Unit = { msg ->
        // 已自动/手动选中待录按键时，不让后台 pong 心跳冲掉选键引导文案
        if (armedButtonId == null || !msg.startsWith("ESP32-C3 在线")) {
            onStatusChange(msg)
        }
    }

    val handleUsbDisconnected: (String) -> Unit = { reason ->
        usbConnected = false
        armedButtonId = null
        autoAdvanceCooldownUntilMs = 0L
        onStatusChange(reason)
    }

    // 每次重组后实时刷新 UsbIrReceiver 里的回调指针，确保连续录码永远读写最新状态
    SideEffect {
        if (usbConnected) {
            onUpdateUsbCallbacks(handleIncomingFrame, handleUsbStatus, handleUsbDisconnected)
        }
    }

    fun fireButton(btn: SavedIrButton) {
        if (!btn.isRecorded) {
            onStatusChange("「${btn.name}」尚未录码，请切到顶部「🔧 录码编辑」绑定")
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        txLedJob?.cancel()
        txLedLit = true
        txLedJob = scope.launch {
            delay(180)
            txLedLit = false
        }
        val res = onTransmit(btn)
        onStatusChange(
            if (res.isSuccess) "📡 已发射「${btn.name}」"
            else "发射失败：${res.exceptionOrNull()?.message}"
        )
    }

    fun selectForRecording(btn: SavedIrButton) {
        if (!usbConnected) {
            onStatusChange("请先点上方「连接 USB-C 学习头」，再点按键录码")
            return
        }
        // 手动切键立即清零防连录冷却，保持零延迟响应
        autoAdvanceCooldownUntilMs = 0L
        if (armedButtonId == btn.id) {
            armedButtonId = null
            onStatusChange("已取消选中「${btn.name}」，可点其他按键继续录码")
        } else {
            armedButtonId = btn.id
            onStatusChange("📡 正在等待录入「${btn.name}」：请拿实体遥控器对准 VS1838B 按一下...")
        }
    }

    val pageBgColor by animateColorAsState(
        targetValue = if (isRecordMode) Color(0xFFFFFBEB) else Color(0xFF0F172A),
        label = "pageBg"
    )
    val topBarBg by animateColorAsState(
        targetValue = if (isRecordMode) Color(0xFFFEF3C7) else Color(0xFF0F172A),
        label = "topBarBg"
    )
    val topBarContentColor = if (isRecordMode) Color(0xFF78350F) else Color(0xFFF8FAFC)

    // 根据浅色录码顶栏 / 深色遥控顶栏动态适配系统状态栏图标颜色
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = isRecordMode
    }

    val hasOpenModal = showAddButtonDialog || showRenameDeviceDialog || editingButton != null || pendingDeleteButton != null
    val recordedVolUp = remember(device.buttons) {
        device.buttons.firstOrNull { it.isRecorded && isVolumeUpButtonName(it.name) }
    }
    val recordedVolDown = remember(device.buttons) {
        device.buttons.firstOrNull { it.isRecorded && isVolumeDownButtonName(it.name) }
    }

    val latestVolumeBlindHandler by rememberUpdatedState<(Boolean, Boolean) -> Boolean> { isUp, isRepeat ->
        if (isRecordMode || hasOpenModal || !volumeBlindEnabled) {
            false
        } else {
            val targetBtn = if (isUp) recordedVolUp else recordedVolDown
            if (targetBtn == null || !targetBtn.isRecorded) {
                false
            } else {
                val nowMs = SystemClock.elapsedRealtime()
                if (isRepeat && (nowMs - lastVolumeFireMs) < 220L) {
                    true
                } else if (volumeFireJob?.isActive == true) {
                    true
                } else {
                    lastVolumeFireMs = nowMs
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    txLedJob?.cancel()
                    txLedLit = true
                    txLedJob = scope.launch {
                        delay(180)
                        txLedLit = false
                    }
                    onStatusChange("🔊 侧边音量键盲操：发射「${targetBtn.name}」")
                    volumeFireJob = scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            onTransmit(targetBtn)
                        }
                        if (res.isFailure) {
                            onStatusChange("侧边键发射失败：${res.exceptionOrNull()?.message}")
                        }
                    }
                    true
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onRegisterVolumeKeyHandler { isUp, isRepeat ->
            latestVolumeBlindHandler(isUp, isRepeat)
        }
        onDispose {
            onRegisterVolumeKeyHandler(null)
        }
    }

    val layoutSpec = remember(device.buttons) { RemoteLayoutEngine.buildLayout(device.buttons) }

    Scaffold(
        containerColor = pageBgColor,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = topBarBg,
                    titleContentColor = topBarContentColor,
                    navigationIconContentColor = topBarContentColor
                ),
                navigationIcon = {
                    TextButton(onClick = {
                        if (usbConnected) {
                            onDisconnectUsb()
                            usbConnected = false
                        }
                        onBack()
                    }) {
                        Text("← 返回", color = topBarContentColor, fontWeight = FontWeight.Medium)
                    }
                },
                title = {
                    Column {
                        Text(
                            "${device.type.badge} ${device.name}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Text(
                            text = if (isRecordMode) "🔧 录码编辑模式 · 点按键录码 · 长按编辑"
                            else "📡 遥控模式 · 已录 ${device.buttons.count { it.isRecorded }}/${device.buttons.size} 键",
                            fontSize = 11.sp,
                            color = if (isRecordMode) Color(0xFFB45309) else Color(0xFF94A3B8)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(6.dp))

            // 醒目的双段式模式切换条：吸顶固定，不随页面滚动消失
            ModeSegmentedBar(
                isRecordMode = isRecordMode,
                onSelectMode = { record ->
                    isRecordMode = record
                    if (!record) {
                        armedButtonId = null
                        onStatusChange("已切换到「遥控模式」· 点击实体按键即可直接发射")
                    } else {
                        onStatusChange(
                            if (usbConnected) "已切换到「录码编辑模式」· 点选任意按键即可录入红外码"
                            else "已切换到「录码编辑模式」· 请先连接 USB-C 学习头"
                        )
                    }
                }
            )

            Spacer(Modifier.height(8.dp))

            // 下方主体区域独立滚动
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 状态提示条
                Surface(
                    color = when {
                        isRecordMode && armedButtonId != null -> Color(0xFFFDE68A)
                        isRecordMode -> Color(0xFFFFF7ED)
                        else -> Color(0xFF1E293B)
                    },
                    border = if (isRecordMode) BorderStroke(1.dp, Color(0xFFF59E0B)) else BorderStroke(1.dp, Color(0xFF334155)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusBanner,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isRecordMode) Color(0xFF78350F) else Color(0xFFE2E8F0)
                    )
                }

                // 遥控模式下提供侧边物理音量键盲操开关
                if (!isRecordMode) {
                    Spacer(Modifier.height(6.dp))
                    val hasAnyVol = recordedVolUp != null || recordedVolDown != null
                    Surface(
                        color = Color(0xFF1E293B),
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "🔊 侧边音量键盲操",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFF8FAFC)
                                )
                                Text(
                                    text = if (hasAnyVol) {
                                        "按手机侧边音量±直接发红外（不调手机媒体音量）"
                                    } else {
                                        "当前设备未录「音量+/音量-」，侧边键保持默认"
                                    },
                                    fontSize = 10.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                            Switch(
                                checked = volumeBlindEnabled,
                                onCheckedChange = onToggleVolumeBlind
                            )
                        }
                    }
                }

                // 录码模式专属工作台工具栏（遥控模式下完全隐藏）
                if (isRecordMode) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFFFCD34D)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (usbConnected) {
                                        onDisconnectUsb()
                                        usbConnected = false
                                        armedButtonId = null
                                        onStatusChange("已断开学习头，可切回「遥控模式」纯裸机发射")
                                    } else {
                                        val ok = onConnectUsb(
                                            handleIncomingFrame,
                                            handleUsbStatus,
                                            handleUsbDisconnected
                                        )
                                        usbConnected = ok
                                        if (ok) {
                                            val firstEmpty = device.buttons.firstOrNull { !it.isRecorded }
                                            if (firstEmpty != null && armedButtonId == null) {
                                                armedButtonId = firstEmpty.id
                                                onStatusChange("📡 已连接学习头，已自动选中「${firstEmpty.name}」，请按实体遥控器...")
                                            }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (usbConnected) Color(0xFF0F766E) else Color(0xFFD97706)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val dot = if (usbConnected) "● " else "○ "
                                Text(
                                    if (usbConnected) "${dot}已连学习头（收 $rxFrameCount 帧 · 点此断开）"
                                    else "${dot}连接 USB-C 学习头",
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { autoAdvance = !autoAdvance }
                                ) {
                                    Checkbox(
                                        checked = autoAdvance,
                                        onCheckedChange = { autoAdvance = it },
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("录完自动跳下一键", fontSize = 12.sp, color = Color(0xFF475569))
                                }
                                Text(
                                    text = "已录 ${device.buttons.count { it.isRecorded }} / ${device.buttons.size} 键",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF0F766E)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showAddButtonDialog = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("+ 新增按键", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { showRenameDeviceDialog = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("设备改名", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = onExportIr,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("导出 .ir", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ================= 实体拟物遥控器机身（首屏黄金单手布局） =================
                val bodyBorderColor = if (isRecordMode) Color(0xFFF59E0B) else Color(0xFF334155)
                Box(
                    modifier = Modifier
                        .widthIn(max = 356.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(34.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFF1F2937), Color(0xFF111827))
                            )
                        )
                        .border(
                            width = if (isRecordMode) 2.5.dp else 1.5.dp,
                            color = bodyBorderColor,
                            shape = RoundedCornerShape(34.dp)
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 机身顶部 IR 发射指示灯 + 设备微标
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            txLedLit -> Color(0xFFEF4444)
                                            isRecordMode && usbConnected -> Color(0xFF22C55E)
                                            isRecordMode -> Color(0xFFF59E0B)
                                            else -> Color(0xFF334155)
                                        }
                                    )
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (isRecordMode) "LEARNING MODE" else "IR REMOTE",
                                fontSize = 10.sp,
                                letterSpacing = 2.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isRecordMode) Color(0xFFFBBF24) else Color(0xFF64748B)
                            )
                        }

                        // 1. 顶部一行：左「电源」 + 中「可折叠数字键盘入口」 + 右「静音」
                        val armedInNumpad = layoutSpec.numpadButtons.any { it.id == armedButtonId }
                        val numpadExpanded = showNumpad || armedInNumpad
                        if (layoutSpec.powerButton != null || layoutSpec.topRightButton != null || layoutSpec.numpadButtons.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (layoutSpec.powerButton != null) {
                                    RemoteCircleButton(
                                        btn = layoutSpec.powerButton,
                                        isPower = true,
                                        isRecordMode = isRecordMode,
                                        isArmed = armedButtonId == layoutSpec.powerButton.id,
                                        circleSize = 58.dp,
                                        onClick = {
                                            if (isRecordMode) selectForRecording(layoutSpec.powerButton)
                                            else fireButton(layoutSpec.powerButton)
                                        },
                                        onEdit = { editingButton = layoutSpec.powerButton }
                                    )
                                } else {
                                    Spacer(Modifier.size(58.dp))
                                }

                                if (layoutSpec.numpadButtons.isNotEmpty()) {
                                    Surface(
                                        color = if (numpadExpanded) Color(0xFF1D4ED8) else Color(0xFF1E293B),
                                        shape = RoundedCornerShape(18.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (numpadExpanded) Color(0xFF60A5FA) else Color(0xFF475569)
                                        ),
                                        modifier = Modifier.clickable { showNumpad = !showNumpad }
                                    ) {
                                        Text(
                                            text = if (numpadExpanded) "123 ▴" else "123 ▾",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFF8FAFC),
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }

                                if (layoutSpec.topRightButton != null) {
                                    RemoteCircleButton(
                                        btn = layoutSpec.topRightButton,
                                        isPower = false,
                                        isRecordMode = isRecordMode,
                                        isArmed = armedButtonId == layoutSpec.topRightButton.id,
                                        circleSize = 58.dp,
                                        onClick = {
                                            if (isRecordMode) selectForRecording(layoutSpec.topRightButton)
                                            else fireButton(layoutSpec.topRightButton)
                                        },
                                        onEdit = { editingButton = layoutSpec.topRightButton }
                                    )
                                } else {
                                    Spacer(Modifier.size(58.dp))
                                }
                            }
                        }

                        // 展开时的 3x4 数字键盘
                        if (layoutSpec.numpadButtons.isNotEmpty() && numpadExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                layoutSpec.numpadButtons.chunked(3).forEach { rowBtns ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowBtns.forEach { btn ->
                                            RemoteNumpadKey(
                                                btn = btn,
                                                isRecordMode = isRecordMode,
                                                isArmed = armedButtonId == btn.id,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (isRecordMode) selectForRecording(btn) else fireButton(btn)
                                                },
                                                onEdit = { editingButton = btn }
                                            )
                                        }
                                        repeat(3 - rowBtns.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }

                        // 2. 中上黄金区：音量±大胶囊 + 中间语音/麦克风（若有） + 频道±大胶囊
                        if (layoutSpec.rockers.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (layoutSpec.rockers.size == 2 && layoutSpec.centerBetweenRockers != null) {
                                    val midBtn = layoutSpec.centerBetweenRockers
                                    RemoteRockerCapsule(
                                        rocker = layoutSpec.rockers[0],
                                        isRecordMode = isRecordMode,
                                        armedButtonId = armedButtonId,
                                        onClickButton = { b ->
                                            if (isRecordMode) selectForRecording(b) else fireButton(b)
                                        },
                                        onEditButton = { b -> editingButton = b }
                                    )
                                    RemoteCircleButton(
                                        btn = midBtn,
                                        isPower = false,
                                        isRecordMode = isRecordMode,
                                        isArmed = armedButtonId == midBtn.id,
                                        circleSize = 52.dp,
                                        onClick = {
                                            if (isRecordMode) selectForRecording(midBtn) else fireButton(midBtn)
                                        },
                                        onEdit = { editingButton = midBtn }
                                    )
                                    RemoteRockerCapsule(
                                        rocker = layoutSpec.rockers[1],
                                        isRecordMode = isRecordMode,
                                        armedButtonId = armedButtonId,
                                        onClickButton = { b ->
                                            if (isRecordMode) selectForRecording(b) else fireButton(b)
                                        },
                                        onEditButton = { b -> editingButton = b }
                                    )
                                } else {
                                    layoutSpec.rockers.forEach { rocker ->
                                        RemoteRockerCapsule(
                                            rocker = rocker,
                                            isRecordMode = isRecordMode,
                                            armedButtonId = armedButtonId,
                                            onClickButton = { b ->
                                                if (isRecordMode) selectForRecording(b) else fireButton(b)
                                            },
                                            onEditButton = { b -> editingButton = b }
                                        )
                                    }
                                }
                            }
                        }

                        // 3. 单手拇指黄金区：圆形十字方向盘 D-Pad + 四角高频键（左上主页/右上信号源/左下返回/右下设置）
                        layoutSpec.dpad?.let { dpad ->
                            RemoteDPadCluster(
                                dpad = dpad,
                                isRecordMode = isRecordMode,
                                armedButtonId = armedButtonId,
                                onClickButton = { b ->
                                    if (isRecordMode) selectForRecording(b) else fireButton(b)
                                },
                                onEditButton = { b -> editingButton = b }
                            )
                        }

                        // 4. 红/绿/黄/蓝四色彩色横排条
                        if (layoutSpec.colorRow.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                layoutSpec.colorRow.forEach { btn ->
                                    RemoteColorBarKey(
                                        btn = btn,
                                        isRecordMode = isRecordMode,
                                        isArmed = armedButtonId == btn.id,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (isRecordMode) selectForRecording(btn) else fireButton(btn)
                                        },
                                        onEdit = { editingButton = btn }
                                    )
                                }
                            }
                        }

                        // 5. 媒体控制胶囊（上一曲 / 播放 / 暂停 / 下一曲）
                    if (layoutSpec.mediaRow.isNotEmpty()) {
                        Surface(
                            color = Color(0xFF1E293B),
                            shape = RoundedCornerShape(28.dp),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                layoutSpec.mediaRow.forEach { btn ->
                                    RemotePillButton(
                                        btn = btn,
                                        isRecordMode = isRecordMode,
                                        isArmed = armedButtonId == btn.id,
                                        modifier = Modifier.weight(1f).padding(horizontal = 3.dp),
                                        onClick = {
                                            if (isRecordMode) selectForRecording(btn) else fireButton(btn)
                                        },
                                        onEdit = { editingButton = btn }
                                    )
                                }
                            }
                        }
                    }

                    // 4. 其余功能按键区（3 列实体圆角按键）
                    if (layoutSpec.gridButtons.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            layoutSpec.gridButtons.chunked(3).forEach { rowBtns ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowBtns.forEach { btn ->
                                        RemoteGridKey(
                                            btn = btn,
                                            isRecordMode = isRecordMode,
                                            isArmed = armedButtonId == btn.id,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (isRecordMode) selectForRecording(btn) else fireButton(btn)
                                            },
                                            onEdit = { editingButton = btn }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(28.dp))
            }
        }
    }

    // 新增自定义按键弹窗
    if (showAddButtonDialog) {
        var customName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddButtonDialog = false },
            title = { Text("新增自定义按键") },
            text = {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("按键名称（如：同轴 / 夜间模式）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = customName.trim()
                    if (trimmed.isNotEmpty()) {
                        val newBtn = SavedIrButton(id = UUID.randomUUID().toString(), name = trimmed)
                        onMutateDevice { it.copy(buttons = it.buttons + newBtn) }
                        showAddButtonDialog = false
                        if (usbConnected) {
                            armedButtonId = newBtn.id
                            autoAdvanceCooldownUntilMs = 0L
                            onStatusChange("已添加「$trimmed」并自动选中，直接按实体遥控器即可录码")
                        } else {
                            onStatusChange("已添加按键「$trimmed」")
                        }
                    }
                }) {
                    Text("添加")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddButtonDialog = false }) { Text("取消") }
            }
        )
    }

    // 重命名设备弹窗
    if (showRenameDeviceDialog) {
        var newName by remember(device.name) { mutableStateOf(device.name) }
        AlertDialog(
            onDismissRequest = { showRenameDeviceDialog = false },
            title = { Text("重命名设备") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("设备名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newName.trim()
                    if (trimmed.isNotEmpty()) {
                        onMutateDevice { it.copy(name = trimmed) }
                        showRenameDeviceDialog = false
                        onStatusChange("设备已重命名为「$trimmed」")
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDeviceDialog = false }) { Text("取消") }
            }
        )
    }

    // 按键编辑弹窗（重命名 / 清空红外码 / 删除按键）
    editingButton?.let { target ->
        var btnName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { editingButton = null },
            title = { Text("编辑按键「${target.name}」", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = btnName,
                        onValueChange = { btnName = it },
                        label = { Text("按键名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (target.isRecorded) {
                            "当前状态：已录码（${target.protocol ?: "Raw"} · ${target.rawUs.size}段）"
                        } else {
                            "当前状态：待录码"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (target.isRecorded) {
                            OutlinedButton(
                                onClick = {
                                    onMutateDevice { latest ->
                                        latest.copy(
                                            buttons = latest.buttons.map { b ->
                                                if (b.id == target.id) {
                                                    b.copy(
                                                        rawUs = intArrayOf(),
                                                        protocol = null,
                                                        addressHex = null,
                                                        commandHex = null
                                                    )
                                                } else b
                                            }
                                        )
                                    }
                                    editingButton = null
                                    onStatusChange("已清空「${target.name}」的红外码，可重新录入")
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("清空红外码", fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                editingButton = null
                                pendingDeleteButton = target
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                            border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("删除按键", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = btnName.trim()
                    if (trimmed.isNotEmpty()) {
                        onMutateDevice { latest ->
                            latest.copy(
                                buttons = latest.buttons.map { b ->
                                    if (b.id == target.id) b.copy(name = trimmed) else b
                                }
                            )
                        }
                        editingButton = null
                        onStatusChange("已保存按键名称「$trimmed」")
                    }
                }) {
                    Text("保存名称")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingButton = null }) { Text("取消") }
            }
        )
    }

    // 删除按键二次确认弹窗
    pendingDeleteButton?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteButton = null },
            title = { Text("确认删除按键？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (target.isRecorded) {
                        "确定删除按键「${target.name}」吗？\n已录制的红外波形也将一并删除，无法恢复。"
                    } else {
                        "确定删除按键「${target.name}」吗？"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (armedButtonId == target.id) armedButtonId = null
                        onMutateDevice { latest ->
                            latest.copy(buttons = latest.buttons.filterNot { it.id == target.id })
                        }
                        onStatusChange("已删除按键「${target.name}」")
                        pendingDeleteButton = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("确认删除", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteButton = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun ModeSegmentedBar(
    isRecordMode: Boolean,
    onSelectMode: (Boolean) -> Unit
) {
    Surface(
        color = if (isRecordMode) Color(0xFFFDE68A) else Color(0xFF1E293B),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isRecordMode) Color(0xFFF59E0B) else Color(0xFF334155)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val remoteActive = !isRecordMode
            Surface(
                color = if (remoteActive) Color(0xFF2563EB) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clickable { onSelectMode(false) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "📡 遥控模式",
                        fontWeight = if (remoteActive) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp,
                        color = if (remoteActive) Color.White else Color(0xFF92400E)
                    )
                }
            }

            Surface(
                color = if (isRecordMode) Color(0xFFD97706) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clickable { onSelectMode(true) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "🔧 录码编辑",
                        fontWeight = if (isRecordMode) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp,
                        color = if (isRecordMode) Color.White else Color(0xFF94A3B8)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteCircleButton(
    btn: SavedIrButton,
    isPower: Boolean,
    isRecordMode: Boolean,
    isArmed: Boolean,
    circleSize: androidx.compose.ui.unit.Dp = 62.dp,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val bgColor = when {
        isArmed -> Color(0xFFFACC15)
        isPower && btn.isRecorded -> Color(0xFFDC2626)
        isPower -> Color(0xFF7F1D1D)
        btn.isRecorded -> Color(0xFF334155)
        else -> Color(0xFF1E293B)
    }
    val contentColor = when {
        isArmed -> Color(0xFF422006)
        btn.isRecorded -> Color.White
        else -> Color(0xFF94A3B8)
    }
    val border = when {
        isArmed -> BorderStroke(3.dp, Color(0xFFF59E0B))
        isRecordMode && btn.isRecorded -> BorderStroke(1.5.dp, Color(0xFF22C55E))
        isRecordMode -> BorderStroke(1.dp, Color(0xFF64748B))
        else -> BorderStroke(1.dp, Color(0xFF475569))
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.TopEnd) {
            Surface(
                color = bgColor,
                contentColor = contentColor,
                shape = CircleShape,
                border = border,
                shadowElevation = if (btn.isRecorded && !isArmed) 6.dp else 0.dp,
                modifier = Modifier
                    .size(circleSize)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = { if (isRecordMode) onEdit() }
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    RemoteKeyVectorIcon(
                        name = btn.name,
                        tint = contentColor,
                        size = if (isPower) (circleSize * 0.44f) else (circleSize * 0.42f)
                    )
                }
            }
            if (isRecordMode) {
                SmallEditBadge(onClick = onEdit)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = if (isArmed) "等待按遥控器" else btn.name,
            fontSize = 10.sp,
            color = if (isArmed) Color(0xFFFDE047) else Color(0xFFCBD5E1),
            fontWeight = if (isArmed) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun RemoteRockerCapsule(
    rocker: RockerPair,
    isRecordMode: Boolean,
    armedButtonId: String?,
    onClickButton: (SavedIrButton) -> Unit,
    onEditButton: (SavedIrButton) -> Unit
) {
    Surface(
        color = Color(0xFF273449),
        shape = RoundedCornerShape(36.dp),
        border = BorderStroke(1.5.dp, Color(0xFF475569)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .width(82.dp)
            .height(132.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RockerHalf(
                btn = rocker.plusButton,
                symbol = "+",
                isRecordMode = isRecordMode,
                isArmed = armedButtonId == rocker.plusButton.id,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onTrigger = { onClickButton(rocker.plusButton) },
                onEdit = { onEditButton(rocker.plusButton) }
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1E293B))
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = rocker.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF94A3B8)
                )
            }
            RockerHalf(
                btn = rocker.minusButton,
                symbol = "−",
                isRecordMode = isRecordMode,
                isArmed = armedButtonId == rocker.minusButton.id,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onTrigger = { onClickButton(rocker.minusButton) },
                onEdit = { onEditButton(rocker.minusButton) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RockerHalf(
    btn: SavedIrButton,
    symbol: String,
    isRecordMode: Boolean,
    isArmed: Boolean,
    modifier: Modifier,
    onTrigger: () -> Unit,
    onEdit: () -> Unit
) {
    val currentTrigger by rememberUpdatedState(onTrigger)
    val repeatScope = rememberCoroutineScope()
    val bg = when {
        isArmed -> Color(0xFFFACC15)
        btn.isRecorded -> Color.Transparent
        else -> Color(0xFF172033)
    }
    val textColor = when {
        isArmed -> Color(0xFF422006)
        btn.isRecorded -> Color.White
        else -> Color(0xFF64748B)
    }

    // 遥控模式下支持按住连发（380ms 后每 220ms 连发一次）；录码模式下点击即选中、长按编辑
    val interactionMod = if (!isRecordMode && btn.isRecorded) {
        modifier.pointerInput(btn.id) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                currentTrigger()
                val repeatJob = repeatScope.launch {
                    delay(380)
                    while (true) {
                        currentTrigger()
                        delay(220)
                    }
                }
                try {
                    waitForUpOrCancellation()
                } finally {
                    repeatJob.cancel()
                }
            }
        }
    } else {
        modifier.combinedClickable(
            onClick = onTrigger,
            onLongClick = { if (isRecordMode) onEdit() }
        )
    }

    Box(
        modifier = interactionMod.background(bg),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isArmed) "录入中" else symbol,
                fontSize = if (isArmed) 11.sp else 24.sp,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
            if (isRecordMode && !isArmed) {
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (btn.isRecorded) Color(0xFF22C55E) else Color(0xFF64748B))
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemotePillButton(
    btn: SavedIrButton,
    isRecordMode: Boolean,
    isArmed: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val bg = when {
        isArmed -> Color(0xFFFACC15)
        btn.isRecorded -> Color(0xFF334155)
        else -> Color(0xFF172033)
    }
    val fg = when {
        isArmed -> Color(0xFF422006)
        btn.isRecorded -> Color.White
        else -> Color(0xFF64748B)
    }
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(22.dp),
        border = when {
            isArmed -> BorderStroke(2.dp, Color(0xFFF59E0B))
            isRecordMode && btn.isRecorded -> BorderStroke(1.dp, Color(0xFF22C55E))
            else -> null
        },
        modifier = modifier
            .height(50.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (isRecordMode) onEdit() }
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RemoteKeyVectorIcon(name = btn.name, tint = fg, size = 18.dp)
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (isArmed) "按遥控器" else btn.name,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteGridKey(
    btn: SavedIrButton,
    isRecordMode: Boolean,
    isArmed: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val bg = when {
        isArmed -> Color(0xFFFACC15)
        btn.isRecorded -> Color(0xFF273449)
        else -> Color(0xFF172033)
    }
    val fg = when {
        isArmed -> Color(0xFF422006)
        btn.isRecorded -> Color(0xFFF8FAFC)
        else -> Color(0xFF64748B)
    }
    val border = when {
        isArmed -> BorderStroke(2.dp, Color(0xFFF59E0B))
        isRecordMode && btn.isRecorded -> BorderStroke(1.2.dp, Color(0xFF22C55E))
        isRecordMode -> BorderStroke(1.dp, Color(0xFF475569))
        btn.isRecorded -> BorderStroke(1.dp, Color(0xFF3B4C66))
        else -> BorderStroke(1.dp, Color(0xFF1E293B))
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(18.dp),
        border = border,
        shadowElevation = if (btn.isRecorded && !isArmed) 4.dp else 0.dp,
        modifier = modifier
            .height(88.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (isRecordMode) onEdit() }
            )
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            if (isRecordMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clickable { onEdit() }
                        .padding(2.dp)
                ) {
                    Text(
                        text = "⚙",
                        fontSize = 12.sp,
                        color = if (isArmed) Color(0xFF78350F) else Color(0xFF94A3B8)
                    )
                }
            }

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                RemoteKeyVectorIcon(name = btn.name, tint = fg, size = 20.dp)
                Text(
                    text = btn.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isRecordMode) {
                    Text(
                        text = when {
                            isArmed -> "等待录入..."
                            btn.isRecorded -> btn.protocol ?: "已录"
                            else -> "待录"
                        },
                        fontSize = 10.sp,
                        color = when {
                            isArmed -> Color(0xFF92400E)
                            btn.isRecorded -> Color(0xFF4ADE80)
                            else -> Color(0xFF94A3B8)
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteNumpadKey(
    btn: SavedIrButton,
    isRecordMode: Boolean,
    isArmed: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val bg = when {
        isArmed -> Color(0xFFFACC15)
        btn.isRecorded -> Color(0xFF273449)
        else -> Color(0xFF172033)
    }
    val fg = when {
        isArmed -> Color(0xFF422006)
        btn.isRecorded -> Color.White
        else -> Color(0xFF64748B)
    }
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(14.dp),
        border = when {
            isArmed -> BorderStroke(2.dp, Color(0xFFF59E0B))
            isRecordMode && btn.isRecorded -> BorderStroke(1.dp, Color(0xFF22C55E))
            else -> BorderStroke(1.dp, Color(0xFF334155))
        },
        modifier = modifier
            .height(44.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (isRecordMode) onEdit() }
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = if (isArmed) "录入中" else btn.name,
                fontSize = if (btn.name.length == 1) 17.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteDPadCluster(
    dpad: DPadGroup,
    isRecordMode: Boolean,
    armedButtonId: String?,
    onClickButton: (SavedIrButton) -> Unit,
    onEditButton: (SavedIrButton) -> Unit
) {
    val hasCorners = dpad.topLeft != null || dpad.topRight != null || dpad.bottomLeft != null || dpad.bottomRight != null
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (hasCorners) 212.dp else 184.dp),
        contentAlignment = Alignment.Center
    ) {
        // 四角环绕高频实体圆键：左上主页 / 右上信号源 / 左下返回 / 右下设置
        dpad.topLeft?.let { b ->
            Box(modifier = Modifier.align(Alignment.TopStart)) {
                RemoteCircleButton(
                    btn = b,
                    isPower = false,
                    isRecordMode = isRecordMode,
                    isArmed = armedButtonId == b.id,
                    circleSize = 48.dp,
                    onClick = { onClickButton(b) },
                    onEdit = { onEditButton(b) }
                )
            }
        }
        dpad.topRight?.let { b ->
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                RemoteCircleButton(
                    btn = b,
                    isPower = false,
                    isRecordMode = isRecordMode,
                    isArmed = armedButtonId == b.id,
                    circleSize = 48.dp,
                    onClick = { onClickButton(b) },
                    onEdit = { onEditButton(b) }
                )
            }
        }
        dpad.bottomLeft?.let { b ->
            Box(modifier = Modifier.align(Alignment.BottomStart)) {
                RemoteCircleButton(
                    btn = b,
                    isPower = false,
                    isRecordMode = isRecordMode,
                    isArmed = armedButtonId == b.id,
                    circleSize = 48.dp,
                    onClick = { onClickButton(b) },
                    onEdit = { onEditButton(b) }
                )
            }
        }
        dpad.bottomRight?.let { b ->
            Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                RemoteCircleButton(
                    btn = b,
                    isPower = false,
                    isRecordMode = isRecordMode,
                    isArmed = armedButtonId == b.id,
                    circleSize = 48.dp,
                    onClick = { onClickButton(b) },
                    onEdit = { onEditButton(b) }
                )
            }
        }

        // 中央圆形十字方向盘 + OK 确认大圆键
        Box(
            modifier = Modifier
                .size(174.dp)
                .clip(CircleShape)
                .background(Color(0xFF1E293B))
                .border(2.dp, Color(0xFF475569), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            @Composable
            fun DirHit(btn: SavedIrButton, symbol: String, alignment: Alignment, padModifier: Modifier) {
                val armed = armedButtonId == btn.id
                Surface(
                    color = if (armed) Color(0xFFFACC15) else Color.Transparent,
                    shape = CircleShape,
                    modifier = padModifier
                        .align(alignment)
                        .size(48.dp)
                        .combinedClickable(
                            onClick = { onClickButton(btn) },
                            onLongClick = { if (isRecordMode) onEditButton(btn) }
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (armed) "录" else symbol,
                            fontSize = if (armed) 12.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                armed -> Color(0xFF422006)
                                btn.isRecorded -> Color(0xFFF8FAFC)
                                else -> Color(0xFF64748B)
                            }
                        )
                    }
                }
            }

            DirHit(dpad.up, "▲", Alignment.TopCenter, Modifier.padding(top = 4.dp))
            DirHit(dpad.down, "▼", Alignment.BottomCenter, Modifier.padding(bottom = 4.dp))
            DirHit(dpad.left, "◀", Alignment.CenterStart, Modifier.padding(start = 4.dp))
            DirHit(dpad.right, "▶", Alignment.CenterEnd, Modifier.padding(end = 4.dp))

            dpad.ok?.let { okBtn ->
                val okArmed = armedButtonId == okBtn.id
                Surface(
                    color = when {
                        okArmed -> Color(0xFFFACC15)
                        okBtn.isRecorded -> Color(0xFF334155)
                        else -> Color(0xFF172033)
                    },
                    shape = CircleShape,
                    border = BorderStroke(
                        width = if (okArmed) 2.5.dp else 1.5.dp,
                        color = when {
                            okArmed -> Color(0xFFF59E0B)
                            isRecordMode && okBtn.isRecorded -> Color(0xFF22C55E)
                            else -> Color(0xFF64748B)
                        }
                    ),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(66.dp)
                        .combinedClickable(
                            onClick = { onClickButton(okBtn) },
                            onLongClick = { if (isRecordMode) onEditButton(okBtn) }
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (okArmed) "录入中" else "OK",
                            fontSize = if (okArmed) 11.sp else 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (okArmed) Color(0xFF422006) else Color.White
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteColorBarKey(
    btn: SavedIrButton,
    isRecordMode: Boolean,
    isArmed: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val baseColor = when {
        RemoteLayoutEngine.isRedName(btn.name) -> Color(0xFFDC2626)
        RemoteLayoutEngine.isGreenName(btn.name) -> Color(0xFF16A34A)
        RemoteLayoutEngine.isYellowName(btn.name) -> Color(0xFFEAB308)
        RemoteLayoutEngine.isBlueName(btn.name) -> Color(0xFF2563EB)
        else -> Color(0xFF475569)
    }
    val dotCount = when {
        RemoteLayoutEngine.isRedName(btn.name) -> 1
        RemoteLayoutEngine.isGreenName(btn.name) -> 2
        RemoteLayoutEngine.isYellowName(btn.name) -> 3
        RemoteLayoutEngine.isBlueName(btn.name) -> 4
        else -> 0
    }
    Surface(
        color = if (isArmed) Color(0xFFFACC15) else if (btn.isRecorded) baseColor else baseColor.copy(alpha = 0.35f),
        shape = RoundedCornerShape(12.dp),
        border = if (isArmed) BorderStroke(2.dp, Color(0xFF78350F)) else null,
        shadowElevation = if (btn.isRecorded) 3.dp else 0.dp,
        modifier = modifier
            .height(28.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (isRecordMode) onEdit() }
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isArmed) {
                Text("录入中", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF422006))
            } else if (dotCount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(dotCount) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (btn.isRecorded) 0.92f else 0.5f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallEditBadge(onClick: () -> Unit) {
    Surface(
        color = Color(0xFF1E293B),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color(0xFFF59E0B)),
        modifier = Modifier
            .size(22.dp)
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("⚙", fontSize = 11.sp, color = Color(0xFFFDE047))
        }
    }
}

@Composable
private fun PhotoRecognizeDialog(
    initialConfig: VisionApiConfig,
    onSaveConfig: (VisionApiConfig) -> Unit,
    onDecodeUriBitmap: (Uri) -> Result<Bitmap>,
    onRecognizePhoto: suspend (Bitmap) -> RecognizedRemotePlan,
    onDismiss: () -> Unit,
    onCreateDevice: (String, DeviceType, List<String>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isRecognizing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<RecognizedRemotePlan?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    var editableName by remember { mutableStateOf("") }
    var editableType by remember { mutableStateOf(DeviceType.CUSTOM) }
    var selectedButtons by remember { mutableStateOf<List<String>>(emptyList()) }
    var extraBtnInput by remember { mutableStateOf("") }

    var showApiSettings by remember { mutableStateOf(false) }
    var apiUrl by remember { mutableStateOf(initialConfig.apiBaseUrl) }
    var apiKey by remember { mutableStateOf(initialConfig.apiKey) }
    var apiModel by remember { mutableStateOf(initialConfig.model) }
    var preserveOriginalText by remember { mutableStateOf(initialConfig.preserveOriginalText) }
    var apiSavedHint by remember { mutableStateOf<String?>(null) }

    val quickIconButtons = remember {
        listOf("电源", "静音", "音量+", "音量-", "上一曲", "播放/暂停", "下一曲", "信号源", "返回", "主页")
    }

    fun currentConfig() = VisionApiConfig(apiUrl, apiKey, apiModel, preserveOriginalText)

    fun createPreviewThumbnail(src: Bitmap, maxEdge: Int = 640): Bitmap {
        val longest = maxOf(src.width, src.height)
        return if (longest <= maxEdge) {
            src
        } else {
            val ratio = maxEdge.toFloat() / longest.toFloat()
            Bitmap.createScaledBitmap(
                src,
                (src.width * ratio).toInt().coerceAtLeast(1),
                (src.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        }
    }

    fun recognizeFromUri(uri: Uri, cleanupFile: File? = null) {
        onSaveConfig(currentConfig())
        plan = null
        isRecognizing = true
        errorMsg = null
        scope.launch {
            try {
                val decoded = withContext(Dispatchers.IO) { onDecodeUriBitmap(uri) }
                val bmp = decoded.getOrThrow()
                val thumb = withContext(Dispatchers.IO) { createPreviewThumbnail(bmp) }
                previewBitmap = thumb
                val res = onRecognizePhoto(bmp)
                plan = res
                editableName = res.deviceName
                editableType = res.deviceType
                selectedButtons = res.buttonNames
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorMsg = "识别失败：${e.message}"
            } finally {
                cleanupFile?.delete()
                isRecognizing = false
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        val uri = pendingCameraUri
        pendingCameraFile = null
        pendingCameraUri = null
        if (!success || uri == null) {
            file?.delete()
            return@rememberLauncherForActivityResult
        }
        recognizeFromUri(uri, cleanupFile = file)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        recognizeFromUri(uri)
    }

    AlertDialog(
        onDismissRequest = { if (!isRecognizing) onDismiss() },
        title = { Text("📷 拍照 / 选图自动识键", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            runCatching {
                                val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                                val file = File.createTempFile("remote_", ".jpg", dir)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                pendingCameraFile?.delete()
                                pendingCameraFile = file
                                pendingCameraUri = uri
                                cameraLauncher.launch(uri)
                            }.onFailure { err ->
                                errorMsg = "无法启动相机：${err.message}"
                            }
                        },
                        enabled = !isRecognizing,
                        modifier = Modifier.weight(1f)
                    ) { Text("📸 拍照") }
                    OutlinedButton(
                        onClick = { galleryLauncher.launch("image/*") },
                        enabled = !isRecognizing,
                        modifier = Modifier.weight(1f)
                    ) { Text("🖼️ 相册选图") }
                }

                Text(
                    text = if (showApiSettings) "收起 AI 视觉 API 设置 ▴" else "⚙️ 配置 AI 视觉 API（可选 · 默认纯离线中英文 OCR）▾",
                    fontSize = 12.sp,
                    color = Color(0xFF1D4ED8),
                    modifier = Modifier.clickable { showApiSettings = !showApiSettings }
                )

                if (showApiSettings) {
                    Surface(
                        color = Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = apiUrl,
                                onValueChange = { apiUrl = it; apiSavedHint = null },
                                label = { Text("API URL (OpenAI 兼容)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiModel,
                                onValueChange = { apiModel = it; apiSavedHint = null },
                                label = { Text("模型名（如 gpt-4o-mini / gemini-2.5-flash）", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it; apiSavedHint = null },
                                label = { Text("API Key（留空则走端侧离线 OCR）", fontSize = 11.sp) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "1:1 保留原印字（不自动翻译）",
                                    fontSize = 12.sp,
                                    color = Color(0xFF1E293B),
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = preserveOriginalText,
                                    onCheckedChange = {
                                        preserveOriginalText = it
                                        apiSavedHint = null
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(apiSavedHint ?: "", fontSize = 11.sp, color = Color(0xFF0F766E))
                                Button(
                                    onClick = {
                                        onSaveConfig(currentConfig())
                                        apiSavedHint = "已保存"
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) { Text("保存配置", fontSize = 12.sp) }
                            }
                        }
                    }
                }

                previewBitmap?.let { thumb ->
                    val imageBitmap = remember(thumb) { thumb.asImageBitmap() }
                    Surface(
                        color = Color(0xFF0F172A),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "已拍摄遥控器对照图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(4.dp)
                        )
                    }
                }

                if (isRecognizing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在识别遥控器实体印字与键位...", fontSize = 13.sp)
                    }
                }

                errorMsg?.let { err ->
                    Text(err, color = Color(0xFFDC2626), fontSize = 12.sp)
                }

                plan?.let { p ->
                    Surface(
                        color = Color(0xFFEFF6FF),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = p.sourceSummary,
                            fontSize = 11.sp,
                            color = Color(0xFF1E3A8A),
                            modifier = Modifier.padding(8.dp)
                        )
                    }

                    OutlinedTextField(
                        value = editableName,
                        onValueChange = { editableName = it },
                        label = { Text("设备名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("识别出的按键（点按移除，共 ${selectedButtons.size} 键）：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

                    if (selectedButtons.isEmpty()) {
                        Text(
                            text = "暂未提取到印字按键，可点击下方「快捷补纯图标键」或手动补加。",
                            fontSize = 11.sp,
                            color = Color(0xFF64748B)
                        )
                    } else {
                        // 紧凑每行 3 列展示已识别按键，点按即可移除不需要的键
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            selectedButtons.chunked(3).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    row.forEach { name ->
                                        Surface(
                                            color = Color(0xFFDBEAFE),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { selectedButtons = selectedButtons.filterNot { it == name } }
                                        ) {
                                            Text(
                                                text = "$name ×",
                                                fontSize = 11.sp,
                                                color = Color(0xFF1E3A8A),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }

                    Text(
                        text = "快捷补纯图标键（一键追加无字图标键）：",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickIconButtons.chunked(4).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { iconName ->
                                    val exists = iconName in selectedButtons
                                    Surface(
                                        color = if (exists) Color(0xFFE2E8F0) else Color(0xFFF0FDF4),
                                        border = BorderStroke(
                                            1.dp,
                                            if (exists) Color(0xFFCBD5E1) else Color(0xFF86EFAC)
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(enabled = !exists) {
                                                if (iconName !in selectedButtons) {
                                                    selectedButtons = selectedButtons + iconName
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = if (exists) iconName else "+ $iconName",
                                            fontSize = 10.sp,
                                            color = if (exists) Color(0xFF94A3B8) else Color(0xFF166534),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = extraBtnInput,
                            onValueChange = { extraBtnInput = it },
                            label = { Text("补加按键名", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val t = extraBtnInput.trim()
                                if (t.isNotEmpty() && t !in selectedButtons) {
                                    selectedButtons = selectedButtons + t
                                    extraBtnInput = ""
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("+") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedButtons.isNotEmpty()) {
                        onCreateDevice(editableName, editableType, selectedButtons)
                    }
                },
                enabled = !isRecognizing && selectedButtons.isNotEmpty()
            ) {
                Text("生成遥控器 (${selectedButtons.size}键)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isRecognizing) { Text("取消") }
        }
    )
}

@Composable
private fun AddDeviceDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, DeviceType) -> Unit
) {
    var selectedType by remember { mutableStateOf(DeviceType.SPEAKER) }
    var deviceName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加遥控器设备") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("1. 选择设备类型（自动生成实体遥控器布局）", style = MaterialTheme.typography.bodySmall)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(150.dp)
                ) {
                    items(DeviceType.entries) { type ->
                        val selected = selectedType == type
                        Surface(
                            color = if (selected) Color(0xFFDBEAFE) else Color(0xFFF1F5F9),
                            border = if (selected) BorderStroke(1.5.dp, Color(0xFF1D4ED8)) else null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .clickable { selectedType = type }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("${type.badge} ${type.label}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("2. 设备名称（如：客厅漫步者音箱）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(deviceName, selectedType) }) {
                Text("创建并开始录码")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun MacroEditorDialog(
    initialMacro: IrMacro?,
    devices: List<IrDevice>,
    onDismiss: () -> Unit,
    onSave: (IrMacro) -> Unit
) {
    val badgeOptions = listOf("⚡", "🎬", "🌙", "☀️", "🎵", "❄️")
    var macroName by remember(initialMacro?.id) { mutableStateOf(initialMacro?.name ?: "") }
    var selectedBadge by remember(initialMacro?.id) { mutableStateOf(initialMacro?.iconBadge?.ifBlank { "⚡" } ?: "⚡") }
    var steps by remember(initialMacro?.id) { mutableStateOf(initialMacro?.steps ?: emptyList()) }
    var showAddStepDialog by remember { mutableStateOf(false) }

    val deviceMap = remember(devices) { devices.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialMacro == null) "新建场景宏" else "编辑场景宏",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = macroName,
                    onValueChange = { macroName = it },
                    label = { Text("场景宏名称（如：观影模式 / 晚安关机）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("选择图标徽章", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF334155))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    badgeOptions.forEach { badge ->
                        val selected = selectedBadge == badge
                        Surface(
                            color = if (selected) Color(0xFFDBEAFE) else Color(0xFFF1F5F9),
                            border = if (selected) BorderStroke(1.5.dp, Color(0xFF1D4ED8)) else null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clickable { selectedBadge = badge }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(badge, fontSize = 18.sp)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "执行步骤（${steps.size} 步）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155)
                    )
                    FilledTonalButton(
                        onClick = { showAddStepDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("+ 添加步骤", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (steps.isEmpty()) {
                    Surface(
                        color = Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "还没有步骤，点「+ 添加步骤」跨设备挑选已录按键并设定步间等待时间。",
                            fontSize = 12.sp,
                            color = Color(0xFF64748B),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        steps.forEachIndexed { index, step ->
                            val dev = deviceMap[step.deviceId]
                            val btn = dev?.buttons?.firstOrNull { it.id == step.buttonId }
                            val statusTag = when {
                                dev == null || btn == null -> "已失效"
                                !btn.isRecorded -> "未录码"
                                else -> null
                            }
                            val displayDev = dev?.name ?: step.deviceName.ifBlank { "未知设备" }
                            val displayBtn = btn?.name ?: step.buttonName.ifBlank { "未知按键" }

                            Surface(
                                color = if (statusTag != null) Color(0xFFFFFBEB) else Color(0xFFF8FAFC),
                                border = BorderStroke(
                                    1.dp,
                                    if (statusTag != null) Color(0xFFF59E0B) else Color(0xFFE2E8F0)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "${index + 1}. $displayDev · $displayBtn",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF0F172A),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (statusTag != null) {
                                                Surface(
                                                    color = Color(0xFFFEE2E2),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = statusTag,
                                                        fontSize = 10.sp,
                                                        color = Color(0xFFB91C1C),
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (index < steps.lastIndex) {
                                                "发射后等待 ${formatDelayLabel(step.delayAfterMs)}"
                                            } else {
                                                "最后一步（发射完即结束）"
                                            },
                                            fontSize = 11.sp,
                                            color = Color(0xFF64748B)
                                        )
                                    }

                                    // 上移
                                    Surface(
                                        color = if (index > 0) Color(0xFFE2E8F0) else Color(0xFFF1F5F9),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.clickable(enabled = index > 0) {
                                            val mutable = steps.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index - 1, item)
                                            steps = mutable
                                        }
                                    ) {
                                        Text(
                                            text = "↑",
                                            fontSize = 12.sp,
                                            color = if (index > 0) Color(0xFF0F172A) else Color(0xFF94A3B8),
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                    }

                                    // 下移
                                    Surface(
                                        color = if (index < steps.lastIndex) Color(0xFFE2E8F0) else Color(0xFFF1F5F9),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.clickable(enabled = index < steps.lastIndex) {
                                            val mutable = steps.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index + 1, item)
                                            steps = mutable
                                        }
                                    ) {
                                        Text(
                                            text = "↓",
                                            fontSize = 12.sp,
                                            color = if (index < steps.lastIndex) Color(0xFF0F172A) else Color(0xFF94A3B8),
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                    }

                                    // 删除步骤
                                    Surface(
                                        color = Color(0xFFFEE2E2),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.clickable {
                                            steps = steps.filterIndexed { i, _ -> i != index }
                                        }
                                    ) {
                                        Text(
                                            text = "×",
                                            fontSize = 12.sp,
                                            color = Color(0xFFB91C1C),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val trimmedName = macroName.trim()
            Button(
                onClick = {
                    if (trimmedName.isNotEmpty()) {
                        onSave(
                            IrMacro(
                                id = initialMacro?.id ?: UUID.randomUUID().toString(),
                                name = trimmedName,
                                iconBadge = selectedBadge,
                                steps = steps.map { it.copy(delayAfterMs = MacroStep.clampDelayMs(it.delayAfterMs)) }
                            )
                        )
                    }
                },
                enabled = trimmedName.isNotEmpty()
            ) {
                Text("保存场景宏")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showAddStepDialog) {
        AddMacroStepDialog(
            devices = devices,
            onDismiss = { showAddStepDialog = false },
            onAddStep = { newStep ->
                steps = steps + newStep
                showAddStepDialog = false
            }
        )
    }
}

@Composable
private fun AddMacroStepDialog(
    devices: List<IrDevice>,
    onDismiss: () -> Unit,
    onAddStep: (MacroStep) -> Unit
) {
    val devicesWithRecorded = remember(devices) {
        devices.filter { dev -> dev.buttons.any { it.isRecorded } }
    }
    var selectedDeviceId by remember(devicesWithRecorded) {
        mutableStateOf(devicesWithRecorded.firstOrNull()?.id)
    }
    val selectedDevice = devicesWithRecorded.firstOrNull { it.id == selectedDeviceId }
    val recordedButtons = remember(selectedDevice) {
        selectedDevice?.buttons?.filter { it.isRecorded } ?: emptyList()
    }
    var selectedButtonId by remember(selectedDevice?.id) {
        mutableStateOf(recordedButtons.firstOrNull()?.id)
    }
    val selectedButton = recordedButtons.firstOrNull { it.id == selectedButtonId }

    val delayPresets = listOf(
        300 to "0.3s",
        500 to "0.5s",
        1000 to "1s",
        2000 to "2s",
        3000 to "3s",
        5000 to "5s"
    )
    var delayInput by remember { mutableStateOf("500") }
    val parsedDelayMs = MacroStep.clampDelayMs(delayInput.toIntOrNull() ?: 500)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加场景宏步骤", fontWeight = FontWeight.Bold) },
        text = {
            if (devicesWithRecorded.isEmpty()) {
                Text(
                    text = "当前还没有任何已录码的红外按键。请先进入设备遥控器完成录码（或导入 .ir 文件）后再添加场景宏步骤。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF64748B)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("1. 选择设备", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF334155))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        devicesWithRecorded.chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { dev ->
                                    val selected = dev.id == selectedDeviceId
                                    Surface(
                                        color = if (selected) Color(0xFFDBEAFE) else Color(0xFFF1F5F9),
                                        border = if (selected) BorderStroke(1.5.dp, Color(0xFF1D4ED8)) else null,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { selectedDeviceId = dev.id }
                                    ) {
                                        Text(
                                            text = "${dev.type.badge} ${dev.name}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    Text(
                        text = "2. 选择已录按键（${recordedButtons.size} 个可用）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        recordedButtons.chunked(3).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { btn ->
                                    val selected = btn.id == selectedButtonId
                                    Surface(
                                        color = if (selected) Color(0xFFCCFBF1) else Color(0xFFF1F5F9),
                                        border = if (selected) BorderStroke(1.5.dp, Color(0xFF0F766E)) else null,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { selectedButtonId = btn.id }
                                    ) {
                                        Text(
                                            text = btn.name,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }

                    Text(
                        text = "3. 本步发射后等待时间（0 ~ 10000 ms）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        delayPresets.chunked(3).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { (ms, label) ->
                                    val selected = parsedDelayMs == ms
                                    Surface(
                                        color = if (selected) Color(0xFFDBEAFE) else Color(0xFFF1F5F9),
                                        border = if (selected) BorderStroke(1.5.dp, Color(0xFF1D4ED8)) else null,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { delayInput = ms.toString() }
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = delayInput,
                        onValueChange = { input ->
                            val digitsOnly = input.filter { it.isDigit() }.take(5)
                            delayInput = digitsOnly
                        },
                        label = { Text("自定义毫秒（自动钳位 0..10000，当前 ${parsedDelayMs}ms）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val dev = selectedDevice ?: return@Button
                    val btn = selectedButton ?: return@Button
                    onAddStep(
                        MacroStep(
                            id = UUID.randomUUID().toString(),
                            deviceId = dev.id,
                            buttonId = btn.id,
                            delayAfterMs = parsedDelayMs,
                            deviceName = dev.name,
                            buttonName = btn.name
                        )
                    )
                },
                enabled = selectedDevice != null && selectedButton != null
            ) {
                Text("添加到步骤")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun CatalogTestDialog(
    hasIrEmitter: Boolean,
    onTransmit: (SavedIrButton) -> Result<Unit>,
    onDismiss: () -> Unit,
    onSaveDevice: (IrDevice) -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val presets = OfflineIrCatalog.presets
    var selectedPresetId by remember { mutableStateOf(presets.first().id) }
    val selectedPreset = presets.first { it.id == selectedPresetId }
    var customName by remember(selectedPresetId) { mutableStateOf(selectedPreset.name) }
    var testFeedback by remember(selectedPresetId) {
        mutableStateOf(
            if (hasIrEmitter) "对准家电，点击下方试码按键测试是否有反应"
            else "⚠️ 当前设备未检测到红外发射器，仍可直接保存码库"
        )
    }
    var isTransmitting by remember { mutableStateOf(false) }
    val quickButtons = remember(selectedPresetId) {
        OfflineIrCatalog.quickTestButtons(selectedPreset)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📚 离线品牌码库 · 一键试码", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "1. 选择品牌模板（共 ${presets.size} 套离线 NEC / NECext 码库）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF334155)
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset ->
                        val selected = preset.id == selectedPresetId
                        Surface(
                            color = if (selected) Color(0xFFDBEAFE) else Color(0xFFF8FAFC),
                            border = BorderStroke(
                                if (selected) 1.5.dp else 1.dp,
                                if (selected) Color(0xFF1D4ED8) else Color(0xFFE2E8F0)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPresetId = preset.id }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${preset.type.badge} ${preset.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF0F172A)
                                    )
                                    Text(
                                        text = "${preset.keys.size} 键",
                                        fontSize = 11.sp,
                                        color = Color(0xFF1D4ED8),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Text(
                                    text = preset.description,
                                    fontSize = 11.sp,
                                    color = Color(0xFF64748B)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "2. 实机试码（点一下看家电是否响应）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF334155)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickButtons.forEach { btn ->
                        Button(
                            onClick = {
                                if (!hasIrEmitter) {
                                    testFeedback = "⚠️ 当前设备不支持红外发射（无 ConsumerIrManager 硬件）"
                                    return@Button
                                }
                                if (isTransmitting) return@Button
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isTransmitting = true
                                testFeedback = "📡 正在试发「${btn.name}」(${btn.protocol} ${btn.addressHex} / ${btn.commandHex})..."
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { onTransmit(btn) }
                                    isTransmitting = false
                                    testFeedback = if (res.isSuccess) {
                                        "✅ 已发射「${btn.name}」— 若家电有反应，点右下角一键保存！"
                                    } else {
                                        "发射失败：${res.exceptionOrNull()?.message}"
                                    }
                                }
                            },
                            enabled = !isTransmitting,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F766E)),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(btn.name, fontSize = 12.sp, color = Color.White, maxLines = 1)
                        }
                    }
                }

                Surface(
                    color = Color(0xFFEFF6FF),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = testFeedback,
                        fontSize = 11.sp,
                        color = Color(0xFF1E3A8A),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("保存后的遥控器名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val created = OfflineIrCatalog.createDeviceFromCatalog(
                        preset = selectedPreset,
                        customName = customName
                    )
                    onSaveDevice(created)
                }
            ) {
                Text("一键保存为我的遥控器")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BackupMenuDialog(
    deviceCount: Int,
    macroCount: Int,
    onDismiss: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("💾 整机备份与还原", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "当前本机共有 $deviceCount 台遥控器设备、$macroCount 条一键场景宏。\n整机备份会把全部设备、红外波形与场景宏打包为单个 .json 文件，换机或重装可无损恢复。",
                    fontSize = 13.sp,
                    color = Color(0xFF334155)
                )
                Button(
                    onClick = onExportBackup,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📤 导出整机备份 (.json)")
                }
                OutlinedButton(
                    onClick = onImportBackup,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("📥 从备份文件还原 (.json)")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun BackupRestorePreviewDialog(
    payload: FullBackupPayload,
    existingDeviceCount: Int,
    existingMacroCount: Int,
    onDismiss: () -> Unit,
    onMergeRestore: () -> Unit,
    onRequestOverwrite: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📥 备份文件预览", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = Color(0xFFF1F5F9),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "备份版本：v${payload.schemaVersion}",
                            fontSize = 12.sp,
                            color = Color(0xFF475569)
                        )
                        Text(
                            text = "包含设备：${payload.devices.size} 台（共 ${payload.totalButtonCount} 个按键，其中 ${payload.recordedButtonCount} 个已录码）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "包含场景宏：${payload.macros.size} 条",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                    }
                }
                Text(
                    text = "当前本机已有 $existingDeviceCount 台设备、$existingMacroCount 条场景宏。\n• 合并追加：保留现有数据，自动处理 ID 冲突并重写场景宏引用\n• 覆盖还原：清空现有数据后完全替换为备份内容",
                    fontSize = 12.sp,
                    color = Color(0xFF475569)
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRequestOverwrite,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626))
                ) {
                    Text("覆盖还原")
                }
                Button(onClick = onMergeRestore) {
                    Text("合并追加")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
