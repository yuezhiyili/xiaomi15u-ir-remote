# PROJECT-STATE: 小米 15 Ultra 红外学习与发射系统

- **仓库路径**：`xiaomi15u-ir-remote/`（公开仓：https://github.com/yuezhiyili/xiaomi15u-ir-remote ）
- **当前阶段**：硬件已下单，完成双轨接线图 + ESP32-C3 固件 + 小米 15 Ultra Android App（含 NEC 协议自动识别/反向编码 + Flipper `.ir` 码库导入，纯 Kotlin 核心单测 7/7 通过）
- **主控与硬件定型（已下单 4 件套）**：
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
- **待实机验证项（货到后）**：
  1. 烧录 `firmware/` 至 ESP32-C3 SuperMini，串口验证遥控器按键原始微秒波形输出
  2. Android Studio 编译 `android-app/` 安装至小米 15 Ultra，实测 USB-C 录码 + `ConsumerIrManager` 发射
