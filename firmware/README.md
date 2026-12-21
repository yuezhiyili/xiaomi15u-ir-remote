# ESP32-C3 SuperMini 红外录码固件

## 功能说明
- 使用 ESP32-C3 原生 **RMT 硬件接收外设（ESP-IDF 5.x `driver/rmt_rx.h`，GPIO4）**，时间分辨率 **1μs**，无需第三方红外库；
- 硬件滤波忽略 `< 1250ns` 纳秒级尖峰（ESP32-C3 RMT 硬件上限 `3187ns`），空闲 `> 15ms` 判帧结束，支持电视/音箱/风扇/空调长帧及 3 段 NEC 长按重复帧（`kMinPulses = 3`）；
- 通过原生 **USB-CDC 串口（115200 8N1）** 按行输出 JSON：
  ```json
  {"type":"ir_raw","freq_hz":38000,"count":67,"ts_ms":12345,"raw_us":[9020,4480,560,560,...]}
  ```
- 支持下行指令：`PING`（回 `pong`）、`STATUS`（回当前状态）。

## 烧录方式（任选其一）

### 方式 A：PlatformIO（推荐）
1. 在 VS Code 打开仓库的 `firmware/` 目录；
2. 用 USB-A 转 Type-C 数据线把 ESP32-C3 SuperMini 插到电脑；
3. 点击底部 **Upload（上传）**，烧录完成后打开串口监视器（115200）；
4. 用任意红外遥控器对着 VS1838B 按一下，看到蓝灯闪一下且串口输出 `{"type":"ir_raw",...}` 即成功。

### 方式 B：Arduino IDE
1. 开发板选择 `ESP32C3 Dev Module`；
2. 菜单 **工具 → USB CDC On Boot** 设为 **Enabled**；
3. 复制 `src/main.cpp` 内容到新建草图并上传。
