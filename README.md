# Xiaomi 15 / 15 Ultra 万能红外学习与发射遥控系统

[![Release](https://img.shields.io/github/v/release/yuezhiyili/xiaomi15u-ir-remote?style=flat-square)](https://github.com/yuezhiyili/xiaomi15u-ir-remote/releases)
[![Platform](https://img.shields.io/badge/Android-10%2B%20(ConsumerIrManager)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/yuezhiyili/xiaomi15u-ir-remote/releases)
[![MCU](https://img.shields.io/badge/ESP32--C3-SuperMini%20RMT%20%C2%B11%CE%BCs-E7352C?style=flat-square&logo=espressif&logoColor=white)](firmware/)
[![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

> **¥20 免焊 DIY 的 USB-C 红外学习头 + 原生 Material 3 万能遥控器 App**：录新遥控器时插手机 5 秒录下微秒级原始波形；平时拔掉外设，纯裸机调用小米 15 / 15 Ultra 自带红外发射器控制家里所有红外家电。

[📥 下载最新 Release](https://github.com/yuezhiyili/xiaomi15u-ir-remote/releases) · [🔌 3 线免焊接线图](#-免焊-3-线接线图) · [⚡ 快速上手](#-快速上手) · [📑 协议与契约文档](docs/ue/README.md) · [📝 更新日志](CHANGELOG.md)

---

## ✨ 核心特性

- **硬件零焊接、¥20 搞定**：`ESP32-C3 SuperMini（已焊排针）` + `VS1838B 模块` + 3 根母对母杜邦线，10 秒对插即用。
- **±1μs 硬件级精准捕获**：基于 ESP-IDF 5.x 原生 `driver/rmt_rx.h`，支持电视、音箱、风扇、灯光及空调长帧，并支持 NEC 长按重复帧。
- **即插即录、平时裸机发射**：录码时通过 Type-C OTG 串口连接；录完拔掉学习头，纯裸机使用手机原生 `ConsumerIrManager` 发射。
- **像真实遥控器一样耐用顺手**：拟物深色磨砂机身 + 顶部 IR 发射灯 + 纯矢量实体图标（电源/静音大圆键、可折叠数字键盘、音量/频道大胶囊按住连发、圆形十字方向盘、四色白点键），遥控/录码双模式吸顶强区分，删除操作全程二次确认。
- **拍照 / 选图自动识键 + 协议生态兼容**：支持拍照或相册选图自动识别键位（可选 AI 视觉 API + 本地离线兜底）；内置 **NEC / NECext** 自动识别与反向编码，支持导入/导出标准 **Flipper Zero `.ir`** 码库（内置 `codes/LG_OLED_TV.ir` 38 键完整码库）。
- **电脑端免插手机调试台**：提供 Web 仿真调试台（支持 Chrome Web Serial 直连 ESP32-C3）及 Android 模拟器 USB 串口桥接脚本。

---

## 🔌 免焊 3 线接线图

![ESP32-C3 SuperMini + VS1838B 免焊 3 线接线图](hardware/wiring-guide.svg)

| 杜邦线建议色 | ESP32-C3 SuperMini 引脚 | VS1838B / HX1838 丝印 | 注意事项 |
| :---: | :---: | :---: | :--- |
| **红色** | `3V3` | `VCC` / `+` | ⚠️ **必须接 3V3，严禁接 5V** |
| **黑色** | `GND` | `GND` / `-` / `G` | 公共地线 |
| **黄/绿色** | `GPIO4` | `OUT` / `S` / `DAT` | 非 Strapping 引脚，不影响开机与烧录 |

> ⚠️ **防呆提醒**：不同批次的 VS1838B 小板 3 根针左右排列顺序可能不同，**务必以小板丝印字母为准**，不要盲目按左右顺序插！  
> 工程原理图（KiCad 8，ERC 0 Error）：[hardware/xiaomi15u-ir-receiver.kicad_sch](hardware/xiaomi15u-ir-receiver.kicad_sch)

---

## 🛒 硬件 BOM 清单（总价约 ¥20–28）

1. **主控板**：`ESP32-C3 SuperMini`（选**已焊排针**版，原生 USB-CDC，免装 CH340 驱动）
2. **红外接收模块**：`VS1838B / HX1838` 38kHz 3 针接收模块（带小电路板，切勿买成红外避障模块）
3. **连接线**：`2.54mm 母对母杜邦线`（实际仅用 3 根）
4. **手机连接**：`Type-C 公转 USB-A 母 OTG 转接头` + 常规支持数据传输的 USB-A 转 Type-C 数据线

---

## ⚡ 快速上手

### 1. 烧录 ESP32-C3 固件
- **直接下载固件**：前往 [Releases](https://github.com/yuezhiyili/xiaomi15u-ir-remote/releases) 下载 `esp32c3-ir-receiver-v0.1.0.bin`（附 `SHA256SUMS.txt` 校验）；
- **从源码编译烧录**：用 PlatformIO 打开 [`firmware/`](firmware/) 目录并执行 `pio run -t upload`（详见 [firmware/README.md](firmware/README.md)）。
- 首次空片插电脑若反复重启，按住板载 `BOOT` 键再插线即可安静进入下载模式。

### 2. 安装小米 15 / 15 Ultra App
- 前往 [Releases](https://github.com/yuezhiyili/xiaomi15u-ir-remote/releases) 下载 `xiaomi15u-ir-remote-v0.2.0-debug.apk` 安装（兼容所有带红外发射器与 USB OTG 的 Android 10–17 手机）；
- 打开 App → 点 **「+ 添加设备」** → 切换右上角 **「录码模式」** → 插上 ESP32-C3 点 **「连接 USB-C 学习头」** → 点选按键并对着 VS1838B 按实体遥控器即可完成绑定；
- 录完拔掉外设，拿小米 15 **背面相机模组**朝向家电点按键即可发射。

> 💡 **排雷小贴士**：手机红外无法录制蓝牙/2.4G 遥控器（背面带 `CMIIT ID` 的多为蓝牙/射频）。用手机前置摄像头对着遥控器头部按键，屏幕能看到淡紫/白色闪光的才是红外遥控器。

---

## 📂 仓库结构

```text
xiaomi15u-ir-remote/
├── hardware/                     # 双轨接线图（SVG / HTML）与 KiCad 8 工程原理图
├── firmware/                     # ESP32-C3 SuperMini 原生 RMT 硬件捕获固件（PlatformIO）
├── android-app/                  # 小米 15 / 15 Ultra 万能遥控器 App（Kotlin + Compose）
├── codes/                        # 标准 Flipper .ir 红外码库（含 LG OLED 电视 38 键完整版）
├── simulator/                    # 电脑端 Web 仿真调试台与 Android 模拟器 USB 串口桥接
├── docs/ue/                      # 引脚契约、USB-CDC JSON 协议与 App 交互规格
├── LICENSE                       # MIT License
├── THIRD_PARTY_NOTICES.md        # 第三方开源组件归属声明
└── CHANGELOG.md                  # 版本更新记录
```

---

## 📄 许可与致谢

- 本项目采用标准 **[MIT License](LICENSE)** 开源。
- 第三方依赖与许可归属详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
