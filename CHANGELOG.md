# Changelog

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
