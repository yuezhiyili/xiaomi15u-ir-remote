# Changelog

## [v0.3.1] - 2026-12-23

### Changed & Added
- **拍照 / 选图识键全面升级为「真离线 OCR + AI 1:1 原印字复刻」**（`OcrButtonPostProcessor.kt` + `RemotePhotoRecognizer.kt` + `MainActivity.kt`）：
  - 彻底移除旧版“看像素颜色套死模板、误塞方向键”的离线假识别逻辑；
  - 接入 **Google ML Kit Bundled 端侧中英文离线 OCR**（`text-recognition-chinese:16.0.1`，模型随 APK 打包、免 GMS、国行小米 15 纯离线直出），真实提取遥控器上的 `POWER / MUTE / BT / OPT / COAX / AUX / VOL+ / BASS+ / LINE IN` 等原始印字，按实体从上到下、从左到右物理排布，中文单字无缝拼接、英文词间保留空格，**严禁凭空脑补方向键或不存在按键**；
  - 拍照入口从 `TakePicturePreview` 微型缩略图升级为 `TakePicture + FileProvider` 高清原图，解码升级为 Android 原生 `ImageDecoder`（自动扶正 EXIF 竖拍旋转 + ≤1600px 等比清晰降采样）；
  - 识别预览弹窗顶部新增**遥控器原图缩略对照**，下方新增「**快捷补纯图标键**」芯片区（一键追加无字图标键如电源/静音/音量±/播放暂停）；
  - 在线 AI 视觉识图 Prompt 重写为**严格 1:1 原印字复刻、零脑补**，并提供「1:1 保留原印字（不自动翻译）」独立开关。
- **电脑端 Web 仿真调试台升级**（`simulator/index.html`）：
  - 新增「📚 离线品牌码库 & `.ir` 导出」标签页（同步 6 大品牌 80 个标准 NEC/NECext 按键，一键导出兼容 Android App 的 Flipper `.ir` 文件或直接导入仿真手机）；
  - 新增「⚡ 跨设备场景宏编排器」标签页（支持多步编排、模拟演练进度条与停止、一键导出 `schemaVersion: 1` 整机备份 JSON 直接导入手机 App）；
  - 全面加固导入 JSON 校验与 XSS 转义防线。
- **公开仓文档同步**（`README.md` + `android-app/docs/ue/README.md`）：同步补全 `v0.3.0 / v0.3.1` 全部功能说明与上手指南。

### Verified
- 纯 JVM JUnit 单测 **25/25 PASS**（含 5 条新增 OCR 物理排序/中英拼接/零方向键测试）；
- Android 17 模拟器（`Xiaomi15_Sim`）无窗实测真走相册选图 → ML Kit 离线 OCR 识别模拟音箱遥控器，真实抠出全部原印字且零方向键、`logcat` 零崩溃；
- Web 调试台无头 Chrome CDP 1440×900 / 390×844 双视口渲染与安全边界断言全部通过（0 consoleError / 0 pageError）。

## [v0.3.0] - 2026-12-23

### Added
- **I1 · 跨设备一键场景宏（多步组合连发）**（`IrMacro.kt` + `MacroRunner.kt` + `MainActivity.kt`）：
  - 支持将跨设备的多个已录按键与自定义步间等待（`0.3s–5s` 快捷档位或 `0–10000ms` 自定义）编排成一键场景宏（6 种图标徽章、步骤上移/下移/删除、失效/未录码红标提示、删除二次确认）；
  - 独立原子落盘 `ir_macros_v1.json`，零改动既有 `ir_devices_v2.json`；
  - 后台 IO 线程顺序发射不阻塞主线程，运行中实时显示步骤进度条与红色「⏹ 停止」按钮，进入设备页/退出 App 自动中止宏任务防止并发抢占红外通道。
- **I2 · 离线多品牌码库试码 + 整机全量备份/还原**（`OfflineIrCatalog.kt` + `FullBackupManager.kt` + `IrCodeRepository.kt`）：
  - 内置 6 套公开标准 NEC / NECext 离线码库（LG OLED / 海信 / 创维 / TCL / 小米电视与盒子 / 美的及通用落地扇），首页「📚 码库试码」弹窗支持实机点按试发后一键建机；
  - 首页「💾 整机备份 / 还原」支持将全部设备与场景宏打包导出为单个 JSON，还原支持预览摘要后选择「合并追加（自动防 ID 冲突并重映射宏引用）」或「覆盖还原（二次确认）」。
- **I3 · Android 桌面小组件 + 动态快捷方式 + 侧边物理音量键盲操**（`IrRemoteWidgetProvider.kt` + `IrWidgetActionReceiver.kt` + `MainActivity.kt`）：
  - 新增桌面遥控小组件（展示绑定设备前 4 个核心已录键 + 顶部切换设备按钮），免开 App 一点即发；发射接收器采用 `exported="false"` 安全隔离与后台单线程串行执行；
  - 自动维护 `ShortcutManager` 动态快捷方式（最多 3 个常用设备），长按 App 图标直达目标遥控页（`singleTop` + `onNewIntent` 防双实例）；
  - 遥控模式下支持手机侧边物理音量键直接发射红外音量 ±（`DOWN/UP` 成对消费 + 长按 `220ms` 节流连发 + 震动/红灯反馈 + 独立开关持久化），退出遥控模式/弹窗打开时自动放行系统音量。

### Verified
- 纯 JVM JUnit 单元测试 **20/20 PASS**（覆盖协议编解码、场景宏执行与取消、6 套离线码库往返校验、整机备份合并与 ID 重映射）；
- Android 17 模拟器（`Xiaomi15_Sim`，1080×2400）无窗口冷装实测通过，首页、码库试码建机、遥控页与侧边音量键拦截、场景宏编辑、整机备份、动态快捷方式及小组件注册全链路验证 `logcat` 零崩溃。

## [v0.2.1] - 2026-12-22

### Changed
- **首屏单手人体工学布局重构**（`RemoteLayoutEngine.kt` + `MainActivity.kt`）：
  - 顶部一行合并为「电源 + `123 ▾` 折叠数字键盘开关 + 静音」，释放首屏高度；
  - 中上高频区支持在「音量 ±」与「频道 ±」双胶囊中间自动嵌入「麦克风 / 语音」圆键；
  - 圆形十字方向盘升级为 `RemoteDPadCluster`，四角环绕最高频导航圆键（左上主页、右上信号源、左下返回、右下设置/菜单），一进页面零滚动单手直达全部 14 个核心高频按键；
  - 红绿黄蓝四色键、媒体控制与低频功能键自然下沉至下方扩展区。

## [v0.2.0] - 2026-12-22

### Added
- **拟物实体遥控器面板重构**（`RemoteLayoutEngine.kt` + `RemoteIcons.kt`）：
  - 居中深色磨砂机身 + 顶部红外发射 LED 呼吸指示灯（发射时红灯闪烁）；
  - 智能分区排布：电源/静音大圆键、可折叠 3×4 数字拨号盘、竖向双头大胶囊 Rocker（音量/频道/温度/亮度，支持按住 220ms 连发）、圆形十字方向盘 D-Pad（上下左右 + 中心 OK）、红/绿/黄/蓝 1/2/3/4 颗白点四色条、媒体双联/三联胶囊及底部自适应对称功能网格；
  - 纯 Compose `Canvas` 矢量图标 1:1 对齐实体按键（电源、静音、LG 横向单针 AV 信号源插头、8 齿齿轮设置、标准圆环 `?` 帮助、麦克风、电影胶片、圆圈小房子家居等），彻底杜绝系统字体缺字豆腐块。
- **双模式视觉强区分与安全防护**：
  - 顶部吸顶固定双段切换栏（「📡 遥控模式」深邃暗色 vs 「🔧 录码编辑」琥珀橙色工作台），状态栏深浅图标自适应；
  - 删除设备与删除按键全部增加红色警示二次确认弹窗；支持按键改名、清空红外码、设备改名与导出 Flipper `.ir` 码库。
- **📷 拍照 / 相册选图自动识键**（`RemotePhotoRecognizer.kt`）：
  - 支持拍照或相册选图（IO 线程两段降采样防 OOM），可选配置 OpenAI 兼容视觉 API 精准识图，未配置或断网自动降级纯本地离线特征识别，预览剔除/补加后一键生成遥控器。
- **电脑端仿真调试台与 USB 串口桥接**（`simulator/`）：
  - 新增零硬件 Web 仿真调试台（支持 Chrome Web Serial 直连 ESP32-C3）与 Android 模拟器本地 TCP 串口桥接脚本（`adb reverse tcp:19838`）。
- **国行 LG OLED 电视 38 键完整码库**（`codes/LG_OLED_TV.ir`）：涵盖实测抓获的 `movies (0x81)`、`麦克风 (0xDE)`、`家居 (0x3E)` 等全部 38 个实体键。

### Fixed
- **彻底修复连续录码失效问题**：`UsbIrReceiver` 引入连接代际 `sessionSeq` 防旧线程反杀与状态覆写，主动申请 Android 14+ USB 权限；`MainActivity` 改为 `SideEffect` 实时刷新回调 + `onMutateDevice` 原子状态更新 + 自动顺延下一键 550ms 防串录冷却。
- 升级 `targetSdk` 至 `37`（适配小米 15 / Android 17）。

## [v0.1.0] - 2026-12-21

### Added
- **硬件双轨接线图**：新增免焊 3 线接线指南（`hardware/wiring-guide.svg` / `.html`）与 KiCad 8 工程原理图（`hardware/xiaomi15u-ir-receiver.kicad_sch`，ERC 0 Error）。
- **ESP32-C3 RMT 录码固件**：基于 ESP-IDF 5.x 原生 `driver/rmt_rx.h`（GPIO4，±1μs 硬件精度，`kMinPulses=3` 支持 NEC 长按重复帧），经原生 USB-CDC 串口（115200 8N1）输出结构化 JSON，板载蓝灯（GPIO8）同步闪烁反馈。
- **小米 15 / 15 Ultra 万能遥控器 App**：
  - Material 3 双页网格 UI：先建设备（自动带音箱/电视/空调/风扇/灯光/投影/自定义常用按键模板），再逐个点按录码；
  - 遥控/录码双模式一键切换，点击发射带震动反馈；
  - 内置 NEC / NECext 协议自动识别与反向编码；
  - 支持导入与导出 Flipper Zero `.ir` 码库（raw + parsed NEC/NECext）；
  - 完整纯 Kotlin 单元测试（7/7 通过，覆盖 65,536 组标准 NEC 往返校验）。
