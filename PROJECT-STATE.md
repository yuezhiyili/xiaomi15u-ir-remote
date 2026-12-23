# PROJECT-STATE: 小米 15 Ultra 红外学习与发射系统

- **仓库路径**：`xiaomi15u-ir-remote/`（公开仓：https://github.com/yuezhiyili/xiaomi15u-ir-remote ）
- **目标真机**：小米 15（`24129PN74C`，**Android 17 / API 37**，内置红外发射器 + USB-C OTG）
- **当前阶段**：`v0.3.0` 已就绪（已完成 **I1 跨设备一键场景宏**、**I2 离线多品牌码库试码 + 整机全量备份/还原**、**I3 Android 桌面小组件 + 动态快捷方式 + 侧边物理音量键盲操**，20/20 JVM 单测通过、T2 独立终审 PASS、Android 17 模拟器 `Xiaomi15_Sim` 无窗口冷装实测全链路零崩溃）
- **主控与硬件定型（已到货并实机验证）**：
  1. 主控板：`DZQJ ESP32-C3 SuperMini`（已焊排针，Type-C 原生 USB-CDC，`VID=0x303A / PID=0x1001`）
  2. 接收模块：`VS1838B / HX1838` 38kHz 红外遥控接收模块（2.7V–5.5V，3 针：`OUT/S`、`VCC/+`、`GND/-`）
  3. 连接线：`40P 母对母杜邦线`（2.54mm，实际用 3 根）
  4. 手机连接：`绿联 Type-C 公转 USB-A 母 OTG 转接头` + 常规 USB-A 转 Type-C 数据线
- **已核实引脚定型**：
  - `ESP32-C3 3V3` ↔ `VS1838B VCC (+)`（严禁接 5V，防止 IO 过压）
  - `ESP32-C3 GND` ↔ `VS1838B GND (-)`
  - `ESP32-C3 GPIO4` ↔ `VS1838B OUT (S/DAT)`（非 Strapping 引脚，避开 `GPIO2/8/9`）
  - `ESP32-C3 GPIO8`：板载蓝灯（Active LOW），用于录码状态闪烁指示
- **通讯协议契约（ESP32-C3 ↔ 小米 15 Ultra）**：
  - 物理层：USB-C OTG 串口（USB-CDC，115200 8N1，按行 `\n` 分隔）
  - 上行 JSON：`{"type":"ir_raw","freq_hz":38000,"raw_us":[...],"count":N,"ts_ms":T}`
  - 下行命令：`PING` → `{"type":"pong",...}`；`STATUS` → 设备状态 JSON
- **已完成实机验证项**：
  1. 已烧录 `firmware/` 至 ESP32-C3 SuperMini，串口实测成功捕获遥控器按键原始微秒波形 JSON（如 67 脉冲 NEC 帧）
  2. 已在小米 15 Ultra 上安装 `android-app/`，实测 USB-C 录码 + 拔掉外设后 `ConsumerIrManager` 裸机发射均已调通
  3. 已完成公开仓开源标准化并发布 GitHub Release `v0.1.0`
