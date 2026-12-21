#include <Arduino.h>
#include "driver/rmt_rx.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"

#ifndef IR_RX_GPIO
#define IR_RX_GPIO 4
#endif

#ifndef STATUS_LED_GPIO
#define STATUS_LED_GPIO 8
#endif

// 1 MHz 分辨率 -> 1 tick = 1 us（±1us 硬件级精度）
static constexpr uint32_t kRmtResolutionHz = 1000000;
// 硬件滤波：ESP32-C3 RMT 硬件滤波上限 3187ns，设为 1250ns 过滤纳秒级尖峰
static constexpr uint32_t kMinPulseNs = 1250;
// 超过 15ms 无电平跳变则判定一帧红外信号结束（15000000 ns）
static constexpr uint32_t kMaxPulseNs = 15000000;
// 单帧最少有效脉冲数（设为 3 以支持 NEC 长按重复帧 9000+2250+560us）
static constexpr size_t kMinPulses = 3;
static constexpr size_t kMaxSymbols = 256;

static rmt_channel_handle_t s_rxChannel = nullptr;
static QueueHandle_t s_rxQueue = nullptr;
static rmt_symbol_word_t s_rawSymbols[kMaxSymbols];
static rmt_receive_config_t s_rxCfg = {
    .signal_range_min_ns = kMinPulseNs,
    .signal_range_max_ns = kMaxPulseNs,
};

static String s_cmdBuf;
static uint32_t s_captureCount = 0;

static bool IRAM_ATTR onRmtRxDone(rmt_channel_handle_t channel,
                                  const rmt_rx_done_event_data_t* edata,
                                  void* userData) {
  BaseType_t highTaskWakeup = pdFALSE;
  QueueHandle_t queue = static_cast<QueueHandle_t>(userData);
  xQueueSendFromISR(queue, edata, &highTaskWakeup);
  return highTaskWakeup == pdTRUE;
}

static void blinkLedOnce() {
  // ESP32-C3 SuperMini 板载蓝灯为低电平点亮（Active LOW）
  digitalWrite(STATUS_LED_GPIO, LOW);
  delay(35);
  digitalWrite(STATUS_LED_GPIO, HIGH);
}

static void initRmtRx() {
  s_rxQueue = xQueueCreate(2, sizeof(rmt_rx_done_event_data_t));

  rmt_rx_channel_config_t rxChanCfg = {};
  rxChanCfg.clk_src = RMT_CLK_SRC_DEFAULT;
  rxChanCfg.resolution_hz = kRmtResolutionHz;
  rxChanCfg.mem_block_symbols = 64;
  rxChanCfg.gpio_num = static_cast<gpio_num_t>(IR_RX_GPIO);
  rxChanCfg.flags.invert_in = false;
  rxChanCfg.flags.with_dma = false;

  ESP_ERROR_CHECK(rmt_new_rx_channel(&rxChanCfg, &s_rxChannel));

  rmt_rx_event_callbacks_t cbs = {};
  cbs.on_recv_done = onRmtRxDone;
  ESP_ERROR_CHECK(rmt_rx_register_event_callbacks(s_rxChannel, &cbs, s_rxQueue));
  ESP_ERROR_CHECK(rmt_enable(s_rxChannel));
  ESP_ERROR_CHECK(rmt_receive(s_rxChannel, s_rawSymbols, sizeof(s_rawSymbols), &s_rxCfg));
}

static void sendStatusJson(const char* type) {
  Serial.print("{\"type\":\"");
  Serial.print(type);
  Serial.print("\",\"board\":\"ESP32-C3-SuperMini\",\"rx_gpio\":");
  Serial.print(IR_RX_GPIO);
  Serial.print(",\"default_freq_hz\":38000,\"captures\":");
  Serial.print(s_captureCount);
  Serial.print(",\"uptime_ms\":");
  Serial.print(millis());
  Serial.println("}");
}

static void handleSerialCommands() {
  while (Serial.available() > 0) {
    char c = static_cast<char>(Serial.read());
    if (c == '\r') continue;
    if (c == '\n') {
      s_cmdBuf.trim();
      if (s_cmdBuf.equalsIgnoreCase("PING")) {
        sendStatusJson("pong");
      } else if (s_cmdBuf.equalsIgnoreCase("STATUS")) {
        sendStatusJson("status");
      } else if (s_cmdBuf.length() > 0) {
        Serial.print("{\"type\":\"error\",\"msg\":\"unknown_cmd\",\"cmd\":\"");
        Serial.print(s_cmdBuf);
        Serial.println("\"}");
      }
      s_cmdBuf = "";
    } else if (s_cmdBuf.length() < 64) {
      s_cmdBuf += c;
    }
  }
}

static void pollRmtFrames() {
  if (!s_rxQueue) return;

  rmt_rx_done_event_data_t rxData = {};
  if (xQueueReceive(s_rxQueue, &rxData, pdMS_TO_TICKS(10)) != pdPASS) {
    return;
  }

  uint32_t rawBuf[kMaxSymbols * 2];
  size_t rawLen = 0;

  for (size_t i = 0; i < rxData.num_symbols && rawLen < (kMaxSymbols * 2); ++i) {
    const rmt_symbol_word_t& sym = rxData.received_symbols[i];
    if (sym.duration0 > 0 && rawLen < (kMaxSymbols * 2)) {
      rawBuf[rawLen++] = sym.duration0;
    }
    if (sym.duration1 > 0 && rawLen < (kMaxSymbols * 2)) {
      rawBuf[rawLen++] = sym.duration1;
    }
  }

  // 立即重新开启下一帧硬件接收
  ESP_ERROR_CHECK(rmt_receive(s_rxChannel, s_rawSymbols, sizeof(s_rawSymbols), &s_rxCfg));

  if (rawLen >= kMinPulses) {
    ++s_captureCount;
    blinkLedOnce();

    Serial.print("{\"type\":\"ir_raw\",\"freq_hz\":38000,\"count\":");
    Serial.print(rawLen);
    Serial.print(",\"ts_ms\":");
    Serial.print(millis());
    Serial.print(",\"raw_us\":[");
    for (size_t i = 0; i < rawLen; ++i) {
      if (i > 0) Serial.print(',');
      Serial.print(rawBuf[i]);
    }
    Serial.println("]}");
  }
}

void setup() {
  pinMode(STATUS_LED_GPIO, OUTPUT);
  digitalWrite(STATUS_LED_GPIO, HIGH);

  Serial.begin(115200);
  uint32_t t0 = millis();
  while (!Serial && (millis() - t0 < 1500)) {
    delay(10);
  }

  initRmtRx();
  blinkLedOnce();
  sendStatusJson("ready");
}

void loop() {
  handleSerialCommands();
  pollRmtFrames();
}
