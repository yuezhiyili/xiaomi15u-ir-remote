# 模块契约与设计文档索引（UE / Contracts）

本目录集中维护 `xiaomi15u-ir-remote` 的硬件引脚契约、USB-CDC 串口协议与 Android App 交互规格。

## 1. 硬件引脚契约（ESP32-C3 SuperMini + VS1838B）

| ESP32-C3 SuperMini | VS1838B / HX1838 模块 | 说明与约束 |
| :---: | :---: | :--- |
| `3V3` | `VCC` / `+` | **严禁接 5V**，防止 GPIO 过压损坏 |
| `GND` | `GND` / `-` / `G` | 公共地线 |
| `GPIO4` | `OUT` / `S` / `DAT` | 非 Strapping 引脚（避开 `GPIO2/8/9`），RMT 硬件接收 |
| `GPIO8` | （板载蓝灯，Active LOW） | 捕获到有效红外帧时短闪 35ms |

## 2. USB-CDC 串口 JSON 协议（115200 8N1，`\n` 分隔）

- **上行（ESP32-C3 → Android App）**：
  - 设备就绪 / 心跳响应：`{"type":"ready|pong|status","board":"ESP32-C3-SuperMini","rx_gpio":4,"default_freq_hz":38000,"captures":0,"uptime_ms":12345}`
  - 红外原始波形：`{"type":"ir_raw","freq_hz":38000,"count":67,"ts_ms":103778,"raw_us":[8938,4535,520,607,...]}`
- **下行（Android App → ESP32-C3）**：
  - `PING\n` → 返回 `type="pong"`
  - `STATUS\n` → 返回 `type="status"`

## 3. Android App 交互与存储契约

- **发射**：调用 Android 标准 `ConsumerIrManager.transmit(freqHz, rawUs)`，单次总时长保护 ≤ 2,000,000 μs。
- **存储**：私有目录 `ir_devices_v2.json` 按「设备 → 按键」两级结构原子落盘（`.part` → `rename`），自动兼容迁移旧版 `ir_codes.json`。
- **子模块文档**：[android-app/docs/ue/README.md](../../android-app/docs/ue/README.md)
