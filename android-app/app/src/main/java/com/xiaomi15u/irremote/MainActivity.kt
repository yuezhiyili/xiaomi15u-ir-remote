package com.xiaomi15u.irremote

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID

class MainActivity : ComponentActivity() {

    private lateinit var transmitter: IrTransmitter
    private lateinit var usbReceiver: UsbIrReceiver
    private lateinit var repository: IrCodeRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        transmitter = IrTransmitter(this)
        usbReceiver = UsbIrReceiver(this)
        repository = IrCodeRepository(this)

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
                    initialDevices = remember { repository.loadDevices() },
                    onSaveDevices = { list -> repository.saveDevices(list) },
                    onCreateTemplate = { name, type -> repository.createDeviceFromTemplate(name, type) },
                    onConnectUsb = { onFrame, onStatus ->
                        usbReceiver.connect(
                            onFrame = { frame -> runOnUiThread { onFrame(frame) } },
                            onStatus = { msg -> runOnUiThread { onStatus(msg) } }
                        )
                    },
                    onDisconnectUsb = { usbReceiver.disconnect() },
                    onTransmit = { btn -> transmitter.transmitRaw(btn.freqHz, btn.rawUs) },
                    onReadUriText = { uri -> readUriText(uri) },
                    onGetUriDisplayName = { uri -> getUriDisplayName(uri) }
                )
            }
        }
    }

    override fun onDestroy() {
        usbReceiver.disconnect()
        super.onDestroy()
    }

    private fun readUriText(uri: Uri): Result<String> = runCatching {
        val maxBytes = 2 * 1024 * 1024
        contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            if (bytes.size > maxBytes) {
                throw IllegalArgumentException("文件超过 2 MiB 上限")
            }
            String(bytes, Charsets.UTF_8)
        } ?: throw IllegalStateException("无法读取所选文件")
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
    onCreateTemplate: (String, DeviceType) -> IrDevice,
    onConnectUsb: ((CapturedIrFrame) -> Unit, (String) -> Unit) -> Boolean,
    onDisconnectUsb: () -> Unit,
    onTransmit: (SavedIrButton) -> Result<Unit>,
    onReadUriText: (Uri) -> Result<String>,
    onGetUriDisplayName: (Uri) -> String
) {
    var devices by remember { mutableStateOf(initialDevices) }
    var activeDeviceId by remember { mutableStateOf<String?>(null) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }
    var statusBanner by remember {
        mutableStateOf(
            if (hasIrEmitter) "红外发射器就绪 · 选一个设备即可遥控"
            else "⚠️ 当前设备未检测到红外发射器"
        )
    }

    val activeDevice = devices.firstOrNull { it.id == activeDeviceId }

    fun updateDevices(newList: List<IrDevice>) {
        devices = newList
        onSaveDevices(newList)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onReadUriText(uri).onSuccess { text ->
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
                activeDeviceId = newDev.id
                statusBanner = "已导入「$devName」共 ${parsed.buttons.size} 个按键（跳过 ${parsed.skippedUnsupported} 个）"
            }
        }.onFailure { err ->
            statusBanner = "导入失败：${err.message}"
        }
    }

    if (activeDevice == null) {
        DeviceListScreen(
            devices = devices,
            statusBanner = statusBanner,
            onOpenDevice = { activeDeviceId = it.id },
            onDeleteDevice = { target ->
                updateDevices(devices.filterNot { it.id == target.id })
                statusBanner = "已删除设备「${target.name}」"
            },
            onOpenAddDialog = { showAddDeviceDialog = true },
            onImportIr = { importLauncher.launch(arrayOf("*/*")) }
        )
    } else {
        BackHandler { activeDeviceId = null }
        DeviceRemoteScreen(
            device = activeDevice,
            statusBanner = statusBanner,
            onBack = { activeDeviceId = null },
            onUpdateDevice = { updated ->
                updateDevices(devices.map { if (it.id == updated.id) updated else it })
            },
            onConnectUsb = onConnectUsb,
            onDisconnectUsb = onDisconnectUsb,
            onTransmit = onTransmit,
            onStatusChange = { statusBanner = it }
        )
    }

    if (showAddDeviceDialog) {
        AddDeviceDialog(
            onDismiss = { showAddDeviceDialog = false },
            onConfirm = { name, type ->
                val newDev = onCreateTemplate(name, type)
                updateDevices(devices + newDev)
                showAddDeviceDialog = false
                activeDeviceId = newDev.id
                statusBanner = "已创建「${newDev.name}」，切换到录码模式即可逐个绑定按键"
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceListScreen(
    devices: List<IrDevice>,
    statusBanner: String,
    onOpenDevice: (IrDevice) -> Unit,
    onDeleteDevice: (IrDevice) -> Unit,
    onOpenAddDialog: () -> Unit,
    onImportIr: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的万能遥控器", fontWeight = FontWeight.Bold) },
                actions = {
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

            if (devices.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📱", fontSize = 48.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("还没有遥控器设备", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点右下角「+ 添加设备」，选好类型（如音箱/电视/空调）\n自动生成常用按键模板，插上学习头逐个录码即可",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF64748B),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)
                ) {
                    items(devices, key = { it.id }) { dev ->
                        val recorded = dev.buttons.count { it.isRecorded }
                        ElevatedCard(
                            shape = RoundedCornerShape(16.dp),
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
                                    Text(
                                        text = "删除",
                                        fontSize = 12.sp,
                                        color = Color(0xFF94A3B8),
                                        modifier = Modifier
                                            .clickable { onDeleteDevice(dev) }
                                            .padding(4.dp)
                                    )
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
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DeviceRemoteScreen(
    device: IrDevice,
    statusBanner: String,
    onBack: () -> Unit,
    onUpdateDevice: (IrDevice) -> Unit,
    onConnectUsb: ((CapturedIrFrame) -> Unit, (String) -> Unit) -> Boolean,
    onDisconnectUsb: () -> Unit,
    onTransmit: (SavedIrButton) -> Result<Unit>,
    onStatusChange: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var isRecordMode by remember { mutableStateOf(device.buttons.none { it.isRecorded }) }
    var usbConnected by remember { mutableStateOf(false) }
    var armedButtonId by remember { mutableStateOf<String?>(null) }
    var showAddButtonDialog by remember { mutableStateOf(false) }

    // 保证最新设备引用在 USB 回调里可用
    val currentDevice by rememberUpdatedState(device)
    val currentArmedId by rememberUpdatedState(armedButtonId)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(onClick = {
                        if (usbConnected) {
                            onDisconnectUsb()
                            usbConnected = false
                        }
                        onBack()
                    }) {
                        Text("← 返回")
                    }
                },
                title = {
                    Text(
                        "${device.type.badge} ${device.name}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    FilterChip(
                        selected = isRecordMode,
                        onClick = {
                            isRecordMode = !isRecordMode
                            if (!isRecordMode) armedButtonId = null
                        },
                        label = { Text(if (isRecordMode) "录码模式" else "遥控模式") },
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // 状态提示条
            Surface(
                color = if (armedButtonId != null) Color(0xFFFEF3C7) else Color(0xFFEFF6FF),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                Text(
                    text = statusBanner,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (armedButtonId != null) Color(0xFF92400E) else Color(0xFF1E3A8A)
                )
            }

            // 录码模式专属控制条
            if (isRecordMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (usbConnected) {
                                onDisconnectUsb()
                                usbConnected = false
                                armedButtonId = null
                                onStatusChange("已断开学习头，可切回遥控模式纯裸机发射")
                            } else {
                                val ok = onConnectUsb(
                                    { frame ->
                                        val decoded = NecProtocolDecoder.decode(frame.rawUs)
                                        if (decoded is NecProtocolDecoder.Repeat) {
                                            return@onConnectUsb
                                        }
                                        val targetId = currentArmedId
                                        if (targetId == null) {
                                            onStatusChange("收到红外信号（${frame.rawUs.size}段），请先点选下方一个按键再按遥控器")
                                            return@onConnectUsb
                                        }
                                        val code = decoded as? NecProtocolDecoder.Code
                                        val targetBtn = currentDevice.buttons.firstOrNull { it.id == targetId }
                                        val updatedBtns = currentDevice.buttons.map { b ->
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
                                        onUpdateDevice(currentDevice.copy(buttons = updatedBtns))
                                        armedButtonId = null
                                        val tag = code?.label ?: "${frame.rawUs.size}段 Raw"
                                        onStatusChange("✅ 已绑定「${targetBtn?.name ?: "按键"}」（$tag），可继续点下一个按键录码")
                                    },
                                    { msg -> onStatusChange(msg) }
                                )
                                usbConnected = ok
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (usbConnected) "断开学习头" else "连接 USB-C 学习头")
                    }

                    OutlinedButton(onClick = { showAddButtonDialog = true }) {
                        Text("+ 自定义按键")
                    }
                }
            }

            // 遥控器大按钮网格（3 列，耐用顺手）
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(device.buttons, key = { it.id }) { btn ->
                    val isArmed = armedButtonId == btn.id
                    val isPower = btn.name.contains("电源") || btn.name.contains("开关")
                    val containerColor = when {
                        isArmed -> Color(0xFFFEF08A)
                        !btn.isRecorded -> Color(0xFFF8FAFC)
                        isPower -> Color(0xFFDC2626)
                        else -> Color(0xFF1E293B)
                    }
                    val contentColor = when {
                        isArmed -> Color(0xFF854D0E)
                        !btn.isRecorded -> Color(0xFF64748B)
                        else -> Color.White
                    }
                    val border = when {
                        isArmed -> BorderStroke(2.dp, Color(0xFFD97706))
                        !btn.isRecorded -> BorderStroke(1.dp, Color(0xFFCBD5E1))
                        else -> null
                    }

                    Surface(
                        color = containerColor,
                        contentColor = contentColor,
                        shape = RoundedCornerShape(16.dp),
                        border = border,
                        shadowElevation = if (btn.isRecorded && !isArmed) 3.dp else 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .clickable {
                                if (isRecordMode) {
                                    if (!usbConnected) {
                                        onStatusChange("请先点上方「连接 USB-C 学习头」，再选按键录码")
                                    } else {
                                        armedButtonId = btn.id
                                        onStatusChange("📡 等待录入「${btn.name}」：请拿遥控器对准 VS1838B 按一下...")
                                    }
                                } else {
                                    if (!btn.isRecorded) {
                                        onStatusChange("「${btn.name}」尚未录码，请点右上角切换到「录码模式」绑定")
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val res = onTransmit(btn)
                                        onStatusChange(
                                            if (res.isSuccess) "已发射「${btn.name}」"
                                            else "发射失败：${res.exceptionOrNull()?.message}"
                                        )
                                    }
                                }
                            }
                    ) {
                        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            if (isRecordMode) {
                                Text(
                                    text = "×",
                                    fontSize = 14.sp,
                                    color = if (btn.isRecorded && !isArmed) Color(0xFFCBD5E1) else Color(0xFF94A3B8),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .clickable {
                                            if (armedButtonId == btn.id) armedButtonId = null
                                            onUpdateDevice(
                                                device.copy(buttons = device.buttons.filterNot { it.id == btn.id })
                                            )
                                        }
                                        .padding(horizontal = 4.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = btn.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        isArmed -> "等待按遥控器..."
                                        !btn.isRecorded -> "待录码"
                                        btn.protocol != null -> "${btn.protocol} ${btn.commandHex ?: ""}"
                                        else -> "已录 · ${btn.rawUs.size}段"
                                    },
                                    fontSize = 10.sp,
                                    color = if (btn.isRecorded && !isArmed) Color(0xFFE2E8F0) else Color(0xFF94A3B8),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddButtonDialog) {
        var customName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddButtonDialog = false },
            title = { Text("新增自定义按键") },
            text = {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("按键名称（如：同轴 / 动态音效）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = customName.trim()
                    if (trimmed.isNotEmpty()) {
                        val newBtn = SavedIrButton(id = UUID.randomUUID().toString(), name = trimmed)
                        onUpdateDevice(device.copy(buttons = device.buttons + newBtn))
                        showAddButtonDialog = false
                        onStatusChange("已添加按键「$trimmed」，点击它即可录码")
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
                Text("1. 选择设备类型（自动带常用按键模板）", style = MaterialTheme.typography.bodySmall)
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
