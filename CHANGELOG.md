# Changelog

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
