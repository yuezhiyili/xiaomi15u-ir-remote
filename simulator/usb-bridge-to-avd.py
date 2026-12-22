"""
电脑 USB ESP32-C3 -> Android 17 模拟器 (AVD) 本地串口桥接服务。

原理：
1. 自动扫描电脑 USB 口上的 ESP32-C3 SuperMini (VID=0x303A, PID=0x1001)，支持热插拔自动重连；
2. 自动执行 `adb -s emulator-5554 reverse tcp:18765 tcp:18765`；
3. 在 127.0.0.1:18765 启动 TCP 桥接，将 ESP32-C3 的 JSON 行原样实时转发给模拟器里的真 APK。
"""

import argparse
import json
import os
import shutil
import socket
import subprocess
import sys
import threading
import time
import serial
import serial.tools.list_ports

ESP32_VID = 0x303A
ESP32_PID = 0x1001


def resolve_adb() -> str:
    found = shutil.which("adb")
    if found:
        return found
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or ""
    if sdk:
        cand = os.path.join(sdk, "platform-tools", "adb.exe" if os.name == "nt" else "adb")
        if os.path.exists(cand):
            return cand
    return "adb"


ADB_EXE = resolve_adb()


class UsbToAvdBridge:
    def __init__(self, port_override: str | None, baud: int, tcp_port: int, avd_serial: str):
        self.port_override = port_override
        self.baud = baud
        self.tcp_port = tcp_port
        self.avd_serial = avd_serial

        self.clients_lock = threading.Lock()
        self.clients: list[socket.socket] = []

        self.ser_lock = threading.Lock()
        self.ser: serial.Serial | None = None
        self.ser_port_name: str | None = None
        self.running = True

    def setup_adb_reverse(self):
        try:
            cmd = [ADB_EXE, "-s", self.avd_serial, "reverse", f"tcp:{self.tcp_port}", f"tcp:{self.tcp_port}"]
            res = subprocess.run(cmd, capture_output=True, text=True, timeout=8)
            if res.returncode == 0:
                print(f"[BRIDGE] adb reverse tcp:{self.tcp_port} -> {self.avd_serial} OK", flush=True)
            else:
                print(f"[BRIDGE] adb reverse 提示: {(res.stderr or res.stdout).strip()}", flush=True)
        except Exception as e:
            print(f"[BRIDGE] adb reverse 跳过 ({e})", flush=True)

    def find_esp32_port(self) -> str | None:
        if self.port_override:
            return self.port_override
        ports = list(serial.tools.list_ports.comports())
        for p in ports:
            if p.vid == ESP32_VID and p.pid == ESP32_PID:
                return p.device
        for p in ports:
            desc = (p.description or "").lower()
            if "esp32" in desc or "usb jtag" in desc or ("usb" in desc and "serial" in desc and "com0com" not in desc):
                return p.device
        return None

    def broadcast_line(self, line: str):
        data = (line.rstrip("\r\n") + "\n").encode("utf-8")
        dead: list[socket.socket] = []
        with self.clients_lock:
            for c in self.clients:
                try:
                    c.sendall(data)
                except Exception:
                    dead.append(c)
            for c in dead:
                self.clients.remove(c)
                try:
                    c.close()
                except Exception:
                    pass

    def serial_worker(self):
        last_warn = 0.0
        while self.running:
            port_name = self.find_esp32_port()
            if not port_name:
                now = time.time()
                if now - last_warn > 10:
                    print("[USB] 等待插上 ESP32-C3 SuperMini 接收器 (VID=0x303A/PID=0x1001)...", flush=True)
                    last_warn = now
                time.sleep(1.0)
                continue

            try:
                print(f"[USB] 检测到接收器 {port_name}，正在打开 ({self.baud} 8N1)...", flush=True)
                ser = serial.Serial(port_name, self.baud, timeout=0.5)
                ser.dtr = True
                ser.rts = True
                with self.ser_lock:
                    self.ser = ser
                    self.ser_port_name = port_name
                self.broadcast_line(json.dumps({
                    "type": "ready",
                    "board": f"ESP32-C3-Bridge({port_name})",
                    "rx_gpio": 4
                }))
                print(f"[USB] 已连接 {port_name}，实时转发红外波形到 Android 17 模拟器", flush=True)

                while self.running:
                    raw = ser.readline()
                    if not raw:
                        continue
                    line = raw.decode("utf-8", errors="ignore").strip()
                    if not line:
                        continue
                    print(f"[ESP32 -> AVD] {line}", flush=True)
                    self.broadcast_line(line)
            except Exception as e:
                print(f"[USB] 串口断开 ({port_name}): {e}", flush=True)
            finally:
                with self.ser_lock:
                    if self.ser:
                        try:
                            self.ser.close()
                        except Exception:
                            pass
                    self.ser = None
                    self.ser_port_name = None
                time.sleep(1.0)

    def handle_client(self, conn: socket.socket, addr):
        print(f"[AVD] 模拟器 App 已连接桥接 ({addr})", flush=True)
        with self.clients_lock:
            self.clients.append(conn)
        buf = b""
        try:
            while self.running:
                chunk = conn.recv(1024)
                if not chunk:
                    break
                buf += chunk
                while b"\n" in buf:
                    raw_line, buf = buf.split(b"\n", 1)
                    cmd = raw_line.decode("utf-8", errors="ignore").strip()
                    if not cmd:
                        continue
                    with self.ser_lock:
                        ser = self.ser
                        pname = self.ser_port_name
                    if ser is not None:
                        try:
                            ser.write((cmd + "\n").encode("utf-8"))
                            print(f"[AVD -> ESP32] {cmd}", flush=True)
                        except Exception as e:
                            print(f"[AVD -> ESP32] 写入失败: {e}", flush=True)
                    else:
                        if cmd.upper() in ("PING", "STATUS"):
                            reply = json.dumps({
                                "type": "bridge_waiting",
                                "msg": "已连电脑桥接，请将 ESP32-C3 插到电脑 USB 口"
                            }) + "\n"
                            conn.sendall(reply.encode("utf-8"))
                        elif cmd.upper() == "SIM_NEC":
                            # 方便无硬件自测桥接链路
                            reply = json.dumps({
                                "type": "ir_raw",
                                "freq_hz": 38000,
                                "raw_us": [
                                    9000, 4500,
                                    560, 560, 560, 560, 560, 560, 560, 560,
                                    560, 560, 560, 560, 560, 560, 560, 560,
                                    560, 1690, 560, 1690, 560, 1690, 560, 1690,
                                    560, 1690, 560, 1690, 560, 1690, 560, 1690,
                                    560, 1690, 560, 560, 560, 1690, 560, 560,
                                    560, 560, 560, 560, 560, 1690, 560, 560,
                                    560, 560, 560, 1690, 560, 560, 560, 1690,
                                    560, 1690, 560, 1690, 560, 560, 560, 1690,
                                    560
                                ]
                            }) + "\n"
                            conn.sendall(reply.encode("utf-8"))
        except Exception:
            pass
        finally:
            with self.clients_lock:
                if conn in self.clients:
                    self.clients.remove(conn)
            try:
                conn.close()
            except Exception:
                pass
            print(f"[AVD] 模拟器 App 已断开桥接 ({addr})", flush=True)

    def run(self):
        self.setup_adb_reverse()
        threading.Thread(target=self.serial_worker, daemon=True).start()

        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind(("127.0.0.1", self.tcp_port))
        srv.listen(4)
        print(f"[BRIDGE] 已就绪：监听 127.0.0.1:{self.tcp_port} -> 转发给 {self.avd_serial}", flush=True)
        try:
            while self.running:
                conn, addr = srv.accept()
                threading.Thread(target=self.handle_client, args=(conn, addr), daemon=True).start()
        except KeyboardInterrupt:
            pass
        finally:
            self.running = False
            srv.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", default=None, help="指定 COM 口（默认自动识别 ESP32-C3）")
    parser.add_argument("--baud", type=int, default=115200)
    parser.add_argument("--tcp-port", type=int, default=19838)
    parser.add_argument("--avd", default="emulator-5554")
    args = parser.parse_args()
    UsbToAvdBridge(args.port, args.baud, args.tcp_port, args.avd).run()


if __name__ == "__main__":
    main()
