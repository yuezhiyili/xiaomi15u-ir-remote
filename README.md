# 小米 15 Ultra 红外学习与发射遥控系统

通过 **ESP32-C3 SuperMini + VS1838B 红外接收模块** 组成 ¥20 免焊 USB-C 学习头，录入新遥控器时插小米 15 Ultra 5 秒录下微秒级原始波形；平时拔掉外设，纯裸机使用小米 15 Ultra 原生 `ConsumerIrManager` 发射控制家电。

## 目录结构

```text
F:\AI\xiaomi15u-ir-remote\
├── PROJECT-STATE.md              # 实时硬件定型、引脚契约与进度锚点
├── hardware\                     # 双轨接线图与工程原理图
│   ├── wiring-guide.svg          # 易懂版高清矢量接线图（标准电气符号+防呆提示）
│   ├── wiring-guide.html         # 离线交互式预览页（含接线对照表）
│   └── xiaomi15u-ir-receiver.kicad_sch  # KiCad 工程版原理图
├── firmware\                     # ESP32-C3 录码固件（PlatformIO / Arduino）
│   ├── platformio.ini            # ESP32-C3 SuperMini 构建配置（USB-CDC）
│   ├── src\main.cpp              # 原生 RMT ±1μs 硬件捕获 + JSON 串口输出
│   └── README.md                 # 烧录与串口自测指南
└── android-app\                  # 小米 15 Ultra Android App 骨架（Kotlin + Compose）
    ├── settings.gradle.kts
    ├── build.gradle.kts
    └── app\                      # ConsumerIrManager 发射 + USB-C 串口录码 + 本地码库
```

## 3 根线快速接线（切记核对模块丝印！）

| 杜邦线建议色 | ESP32-C3 SuperMini 引脚 | VS1838B 模块丝印 | 注意事项 |
| :---: | :---: | :---: | :--- |
| **红线** | `3V3` | `VCC` / `+` | **必须接 3V3，不要接 5V** |
| **黑线** | `GND` | `GND` / `-` / `G` | 共地 |
| **黄/绿线** | `GPIO4` | `OUT` / `S` / `DAT` | 非启动脚，不影响开机与烧录 |

> ⚠️ 不同批次的 VS1838B 模块 3 根针排列顺序可能不同（有 `DAT-VCC-GND`，也有 `GND-VCC-S`），**务必以模块小板上的丝印字母为准**，不要盲目按左右顺序插！
