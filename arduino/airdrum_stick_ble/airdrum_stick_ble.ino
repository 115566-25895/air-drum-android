// =============================================================================
//  空气鼓槌 · AirDrum 双槌协同 Arduino 固件（airdrum_stick_ble.ino）
//  目标板：ESP32-S3-N16R8 开发板（Arduino 里选 "ESP32S3 Dev Module"）
//  接线  ：MPU6050  SDA→GPIO8  SCL→GPIO9  VCC→5V0  GND→GND（若接 GPIO4/5 请改下方 PIN_SDA/PIN_SCL）
//  按键  ：板载 BOOT 键（GPIO0）短按触发两步方向校准（默认连上即用，无需强制校准）
//  指示灯：板载 WS2812，GPIO48（白/蓝/青=三种击打，绿=已连接，蓝=等连接）
//  依赖  ：仅使用 ESP32 Arduino 核心自带 BLE 库，无需额外第三方库
// =============================================================================

#include <Wire.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <Preferences.h>

// ---------------------------------------------------------------- 双槌切换（烧录两只槌只需改这一行）

#define STICK_SIDE_LEFT 1  // 1 = 左槌 (AirDrum_L)，0 = 右槌 (AirDrum_R)

#if STICK_SIDE_LEFT
  static const char*   BLE_DEVICE_NAME = "AirDrum_L";   // 默认名，可在 App 中修改（存 NVS）
  static const uint8_t NOTE_MAIN       = 38;   // 向下挥：38 = 军鼓 (Snare)
  static const uint8_t NOTE_SIDE       = 42;   // 向左挥：42 = 闭镲 (Closed Hi-Hat)
  static const uint8_t NOTE_CYMBAL     = 48;   // 向右挥：48 = 嗵鼓 (Tom)
#else
  static const char*   BLE_DEVICE_NAME = "AirDrum_R";   // 默认名，可在 App 中修改（存 NVS）
  static const uint8_t NOTE_MAIN       = 38;   // 向下挥：38 = 军鼓 (Snare)，与左槌同鼓
  static const uint8_t NOTE_SIDE       = 46;   // 向左挥：46 = 开镲 (Open Hi-Hat)
  static const uint8_t NOTE_CYMBAL     = 49;   // 向右挥：49 = 吊镲 (Crash)
#endif

// 三种击打（0=下 1=左 2=右）对应的 LED 颜色，与击打方向枚举一一对应
static const uint8_t STRIKE_LED[3][3] = {{32, 32, 32}, {0, 0, 64}, {0, 48, 48}};

// ---------------------------------------------------------------- 可调参数

static const int     PIN_SDA  = 8;             // 与实际杜邦线保持一致（8/9 或 4/5）
static const int     PIN_SCL  = 9;
static const int     PIN_BOOT = 0;             // 板载 BOOT 键：短按手动触发方向校准
static const uint8_t MPU_ADDR = 0x68;

static const float    ACC_LSB_PER_G     = 2048.0f;  // ±16 g（mpuSetup 0x1C=0x18）
static const float    GYRO_LSB_PER_DPS  = 16.4f;    // ±2000 °/s（mpuSetup 0x1B=0x18）
static const float    SWING_G           = 0.35f;    // 挥出：动态加速度幅值阈值
static const uint8_t  SWING_CONFIRM     = 2;        // 挥出连续帧数（500 Hz 下 2 帧 = 4 ms）
static const float    HIT_G             = 0.8f;     // 向下急停：沿竖直反向的加速度阈值
static const float    HIT_G_SIDE        = 0.55f;    // 左右急停：水平方向加速度阈值（比向下更灵敏）
static const uint8_t  BRAKE_CONFIRM     = 2;        // 急停连续帧数
static const float    FULL_G            = 6.0f;     // 急停峰值 6 g → velocity 127
static const float    DIR_DOT_V         = 0.50f;    // 向下挥平均方向余弦门限（≈60° 锥内）
static const float    DIR_DOT_H         = 0.35f;    // 左右挥平均方向余弦门限（≈70° 锥内，比向下宽松）
static const float    DIR_MIN_MAG       = 0.20f;    // 参与方向平均的最小动态加速度（过滤无效小抖动）
static const float    DZ_G              = 0.12f;    // 死区：小于它当没动
static const float    REARM_G           = 0.8f;     // 连打：竖直方向再次挥出的重新武装阈值
static const float    REARM_G_SIDE      = 0.50f;    // 连打：水平方向再次挥出的重新武装阈值
static const uint32_t REARM_MS          = 80;       // 连打：打完最多等 80 ms 自动重新武装
static const float    CAL_G             = 1.0f;     // 校准挥动幅度门限（g）
static const uint8_t  CAL_SAMPLES       = 12;       // 校准采样帧数（24 ms）
static const uint8_t  CAL_SETTLE        = 10;       // 校准两步间安静帧数

static const uint32_t REFRACT_US        = 50000;    // 不应期 50 ms（允许更密的滚奏 / 双槌交替）
static const uint32_t BRAKE_WINDOW_US   = 6000;     // 急停取峰窗口 6 ms（兼顾峰值准确度与低延迟）
static const uint32_t STROKE_TIMEOUT_US = 300000;   // 挥出后 300 ms 没急停则作废
static const uint32_t PERIOD_US         = 2000;     // 500 Hz 采样节拍
static const uint32_t I2C_HZ            = 100000;   // 100 kHz I2C（杜邦线最稳）

static const float    LP_ALPHA          = 0.85f;    // 一阶轻低通
static const float    GRAV_ALPHA        = 0.01f;    // 静止时重力互补修正系数
static const float    QUIET_DF          = 0.04f;    // 静止判据（g/帧）

static const uint8_t  MIDI_CHANNEL      = 10;       // GM 打击乐通道 10（状态字节 0x99）
static const uint32_t NOTE_OFF_MS       = 20;       // Note On 后 20 ms 补发 Note Off
static const uint32_t BOOT_DEBOUNCE_MS  = 600;      // BOOT 键防抖
static const uint32_t TELEMETRY_MS      = 500;      // 遥测打印周期

#define USE_LED 1          // 若编译提示 LED 函数未声明，改为 0
#define DEBUG   1          // 标定阶段设为 1；正式测 B7 延迟和演示时建议改为 0

// 标准 BLE-MIDI UUID，不可修改
#define MIDI_SERVICE_UUID "03b80e5a-ede8-4b33-a751-6ce34ec4c700"
#define MIDI_CHAR_UUID    "7772e5db-3868-4112-a1a9-f2669d106bf3"

// 自定义改名 / 校准控制特征 UUID（与 App 端 BleConstants.CTRL_CHARACTERISTIC_UUID 保持一致）
#define CTRL_CHAR_UUID    "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"
static const uint8_t  MAX_NAME_LEN = 16;   // 设备名最大字节数（UTF-8）
static const char*    CMD_CALIBRATE = "#CAL";
// 软件里选择「左槌 / 右槌」时下发的角色指令：两只槌可以烧录同一份固件
static const char*    CMD_ROLE_LEFT  = "#SIDE_L";
static const char*    CMD_ROLE_RIGHT = "#SIDE_R";

// NimBLE 核心下 BLEDevice 没有公开的改名接口，直接声明 NimBLE 的 GAP 名称设置函数
// （Bluedroid 核心下 esp_ble_gap_set_device_name 已由 BLEDevice.h 间接提供）
#if defined(CONFIG_NIMBLE_ENABLED)
extern "C" int ble_svc_gap_device_name_set(const char *name);
#endif

// ---------------------------------------------------------------- 类型定义

// 击打方向：同时作为音符表索引与 LED 颜色索引
enum StrikeClass : uint8_t { CLS_DOWN = 0, CLS_LEFT = 1, CLS_RIGHT = 2, CLS_NONE = 0xFF };
enum StrikeState : uint8_t { ST_IDLE, ST_SWING, ST_BRAKE };
enum CalStep     : uint8_t { CAL_DOWN, CAL_LEFT, CAL_DONE };

static const uint8_t NOTE_BY_CLASS[3] = {NOTE_MAIN, NOTE_SIDE, NOTE_CYMBAL};

// 运行时角色：由 App 下发指令切换，覆盖编译期的 STICK_SIDE_LEFT 默认音符
// 0 = 左槌（左挥闭镲 42 / 右挥嗵鼓 48），1 = 右槌（左挥开镲 46 / 右挥吊镲 49）
int8_t  roleSide       = STICK_SIDE_LEFT ? 0 : 1;
uint8_t noteByClass[3] = {NOTE_MAIN, NOTE_SIDE, NOTE_CYMBAL};

// ---------------------------------------------------------------- 全局状态

BLEServer         *bleServer    = nullptr;
BLECharacteristic *midiChar     = nullptr;
BLECharacteristic *ctrlChar     = nullptr;
char               deviceName[24] = {0};   // 当前生效的设备名（可用 App 修改并保存到 NVS）
portMUX_TYPE       bleMux       = portMUX_INITIALIZER_UNLOCKED;  // 保护 BLE 回调与主循环共享的标志
volatile bool      bleConnected   = false;
volatile bool      advRestart     = false;
volatile bool      calStartPending = false;

bool     pendingOff   = false;
uint32_t pendingOffAt = 0;

// 重力估计（指向"上"）与低通加速度
float gx = 0, gy = 0, gz = 1.0f;
float fx = 0, fy = 0, fz = 1.0f;
float pfx = 0, pfy = 0, pfz = 1.0f;

StrikeState strikeState  = ST_IDLE;
StrikeClass strikeClass  = CLS_DOWN;
uint8_t     swingCnt     = 0;
uint8_t     brakeCnt     = 0;
float       swingPeak    = 0;
float       brakePeak    = 0;
uint32_t    swingStartUs = 0;
uint32_t    brakeStartUs = 0;
uint32_t    lastHitUs    = 0;
uint32_t    hitCount     = 0;
uint8_t     pendingNote  = NOTE_MAIN;
bool        strikeArmed  = true;
uint32_t    lastHitMs    = 0;
float       dirSumV      = 0;
float       dirSumH      = 0;
float       dirSumM      = 0;

// 方向校准：默认 calDone = true（连上即可直接演奏），按板载 BOOT 键或 App 指令可随时重校准
CalStep       calStep         = CAL_DONE;
volatile bool calDone         = true;
float         calAxes[2][3]   = {{0.0f, 0.0f, 1.0f}, {1.0f, 0.0f, 0.0f}};
uint8_t       calN            = 0;
float         calSum[3]       = {0.0f, 0.0f, 0.0f};
uint8_t       calQuietCnt     = 0;
bool          calArmed        = false;
uint32_t      lastBootMs      = 0;

// 遥测统计
float curDyn = 0.0f, curVert = 0.0f, curHoriz = 0.0f;
float winPeak = 0.0f, winMinV = 0.0f, winMaxV = 0.0f;

// ---------------------------------------------------------------- 小工具

void led(uint8_t r, uint8_t g, uint8_t b) {
#if USE_LED
#if defined(ESP_ARDUINO_VERSION_MAJOR) && ESP_ARDUINO_VERSION_MAJOR >= 3
  rgbLedWrite(48, r, g, b);
#else
  neopixelWrite(48, r, g, b);
#endif
#endif
}

void ledStatus() {
  if (bleConnected) led(0, 32, 0);
  else led(0, 0, 32);
}

// ---------------------------------------------------------------- BLE 回调

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *s) override {
    portENTER_CRITICAL(&bleMux);
    bleConnected = true;
    portEXIT_CRITICAL(&bleMux);
    led(0, 32, 0);
#if DEBUG
    Serial.printf("[BLE] %s 已连接（直接可敲，可在 App 或按 BOOT 键重新校准左右方向）\n", deviceName);
#endif
  }
  void onDisconnect(BLEServer *s) override {
    portENTER_CRITICAL(&bleMux);
    bleConnected = false;
    advRestart   = true;
    portEXIT_CRITICAL(&bleMux);
    led(0, 0, 32);
#if DEBUG
    Serial.printf("[BLE] %s 断开，准备重新广播\n", deviceName);
#endif
  }
};

// ---------------------------------------------------------------- MPU6050

bool mpuWrite(uint8_t reg, uint8_t val) {
  for (int t = 0; t < 3; t++) {
    Wire.beginTransmission(MPU_ADDR);
    Wire.write(reg);
    Wire.write(val);
    if (Wire.endTransmission() == 0) return true;
    delay(2);
  }
  return false;
}

bool mpuReadBytes(uint8_t reg, uint8_t *buf, uint8_t n) {
  for (int t = 0; t < 3; t++) {
    Wire.beginTransmission(MPU_ADDR);
    Wire.write(reg);
    if (Wire.endTransmission(false) != 0) { delay(2); continue; }
    if (Wire.requestFrom((int)MPU_ADDR, (int)n) != n) { delay(2); continue; }
    for (uint8_t i = 0; i < n; i++) buf[i] = Wire.read();
    return true;
  }
  return false;
}

void busRecover() {
  pinMode(PIN_SDA, INPUT_PULLUP);
  pinMode(PIN_SCL, OUTPUT);
  for (int i = 0; i < 9; i++) {
    digitalWrite(PIN_SCL, LOW);
    delayMicroseconds(5);
    digitalWrite(PIN_SCL, HIGH);
    delayMicroseconds(5);
  }
  pinMode(PIN_SCL, INPUT_PULLUP);
}

bool mpuSetup() {
  uint8_t who = 0;
  if (!mpuReadBytes(0x75, &who, 1)) {
    Serial.println("[DIAG] 读 WHO_AM_I 失败：地址没 ACK，检查接线与供电");
    return false;
  }
  Serial.printf("[DIAG] WHO_AM_I = 0x%02X\n", who);
  if (who == 0x00 || who == 0xFF) {
    Serial.println("[DIAG] 读到 0x00/0xFF：模块未供电、未共地或数据线断开");
    return false;
  }
  if (who != 0x68) {
    Serial.println("[DIAG] 兼容芯片（如 MPU-6500/9250），继续初始化");
  }

  if (!mpuWrite(0x6B, 0x00)) { Serial.println("[DIAG] 写 PWR_MGMT_1 失败"); return false; }
  delay(100);
  mpuWrite(0x1C, 0x18);  // 加速度 ±16 g
  mpuWrite(0x1B, 0x18);  // 陀螺仪 ±2000 °/s
  mpuWrite(0x1A, 0x00);  // DLPF 260 Hz
  mpuWrite(0x19, 0x07);  // 采样分频
  return true;
}

bool mpuReadAccel(float &ax, float &ay, float &az) {
  uint8_t d[6];
  if (!mpuReadBytes(0x3B, d, 6)) return false;
  ax = (int16_t)((d[0] << 8) | d[1]) / ACC_LSB_PER_G;
  ay = (int16_t)((d[2] << 8) | d[3]) / ACC_LSB_PER_G;
  az = (int16_t)((d[4] << 8) | d[5]) / ACC_LSB_PER_G;
  return true;
}

bool mpuReadMotion(float &ax, float &ay, float &az,
                   float &wx, float &wy, float &wz) {
  uint8_t d[14];
  if (!mpuReadBytes(0x3B, d, 14)) return false;
  ax = (int16_t)((d[0] << 8) | d[1]) / ACC_LSB_PER_G;
  ay = (int16_t)((d[2] << 8) | d[3]) / ACC_LSB_PER_G;
  az = (int16_t)((d[4] << 8) | d[5]) / ACC_LSB_PER_G;
  wx = (int16_t)((d[8]  << 8) | d[9])  / GYRO_LSB_PER_DPS * DEG_TO_RAD;
  wy = (int16_t)((d[10] << 8) | d[11]) / GYRO_LSB_PER_DPS * DEG_TO_RAD;
  wz = (int16_t)((d[12] << 8) | d[13]) / GYRO_LSB_PER_DPS * DEG_TO_RAD;
  return true;
}

// ---------------------------------------------------------------- BLE-MIDI 发送

void midiSend3(uint8_t status, uint8_t d1, uint8_t d2) {
  if (midiChar == nullptr) return;
  uint8_t pkt[5] = {0x80, 0x80, status, d1, d2};
  midiChar->setValue(pkt, 5);
  midiChar->notify();
}

void sendNoteOn(uint8_t note, uint8_t vel) { midiSend3(0x90 | ((MIDI_CHANNEL - 1) & 0x0F), note, vel); }
void sendNoteOff(uint8_t note)             { midiSend3(0x80 | ((MIDI_CHANNEL - 1) & 0x0F), note, 0x00); }

// ---------------------------------------------------------------- 设备改名（App 写入 UTF-8 名称，存 NVS 持久化）

// 运行时角色：0 = 左槌（左挥闭镲 42 / 右挥嗵鼓 48），1 = 右槌（左挥开镲 46 / 右挥吊镲 49）
void applyRole(int8_t side) {
  roleSide = side;
  noteByClass[CLS_DOWN]  = NOTE_MAIN;
  noteByClass[CLS_LEFT]  = side ? 46 : NOTE_SIDE;
  noteByClass[CLS_RIGHT] = side ? 49 : NOTE_CYMBAL;
#if DEBUG
  Serial.printf("[ROLE] 切换为%s：下=%u 左=%u 右=%u\n", side ? "右槌" : "左槌",
                noteByClass[0], noteByClass[1], noteByClass[2]);
#endif
}

// 用指定名字重新配置广播（自定义广播数据兼容 Bluedroid 与 NimBLE 两种核心）
void startAdvWithName(const char *name) {
  BLEAdvertising *adv = BLEDevice::getAdvertising();
  adv->stop();

  // 广播包：Flags + 128 位 BLE-MIDI 服务 UUID
  BLEAdvertisementData advData;
  advData.setFlags(0x06);
  advData.setCompleteServices(BLEUUID(MIDI_SERVICE_UUID));
  adv->setAdvertisementData(advData);

  // 扫描响应：完整设备名（避免与 128 位 UUID 挤在同一个广播包内被截断）
  BLEAdvertisementData scanResp;
  scanResp.setName(String(name));
  adv->setScanResponseData(scanResp);

  adv->setScanResponse(true);
  adv->setMinPreferred(0x06);  // 7.5 ms
  adv->setMaxPreferred(0x0C);  // 15 ms
  BLEDevice::startAdvertising();
}

void applyDeviceName(const char *newName) {
  // 1) 更新 GAP 设备名（Generic Access 0x2A00）
#if defined(CONFIG_BLUEDROID_ENABLED)
  esp_ble_gap_set_device_name(newName);
#elif defined(CONFIG_NIMBLE_ENABLED)
  ble_svc_gap_device_name_set(newName);
#endif

  // 2) 重配广播数据；已连接时等断开后在 loop 中按新名字广播
  BLEDevice::getAdvertising()->stop();
  if (bleConnected) {
    advRestart = true;
  } else {
    startAdvWithName(newName);
  }
#if DEBUG
  Serial.printf("[NAME] 设备名已更新：%s\n", newName);
#endif
}

// 写入控制特征：以 '#' 开头的是指令，其余视为设备名
class CtrlCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    String value = c->getValue();
    value.trim();

    // 指令：App 请求触发两步方向校准（先向下挥、再向左挥）
    if (value == CMD_CALIBRATE) {
      calStartPending = true;
#if DEBUG
      Serial.println("[CAL] App 请求校准");
#endif
      return;
    }

    // 指令：App 里选择左槌 / 右槌
    if (value == CMD_ROLE_LEFT || value == CMD_ROLE_RIGHT) {
      applyRole(value == CMD_ROLE_RIGHT ? 1 : 0);
      return;
    }

    // 仅保留可打印字符（兼容 UTF-8 中文），并按字节数截断
    String clean;
    for (int i = 0; i < value.length() && clean.length() < MAX_NAME_LEN; i++) {
      uint8_t ch = (uint8_t)value[i];
      if (ch >= 0x20 && ch != 0x7F) clean += (char)ch;
    }
    clean.trim();
    if (clean.length() == 0) {
      Serial.println("[NAME] 收到空名称，已忽略");
      return;
    }

    Preferences prefs;
    prefs.begin("airdrum", false);
    prefs.putString("name", clean);
    prefs.end();

    strlcpy(deviceName, clean.c_str(), sizeof(deviceName));
    applyDeviceName(deviceName);
  }
};

// ---------------------------------------------------------------- 可选两步方向校准（按 BOOT 键或 App 指令触发）

void calBeginStep() {
  calArmed    = false;
  calN        = 0;
  calQuietCnt = 0;
  calSum[0] = calSum[1] = calSum[2] = 0.0f;
  if (calStep == CAL_DOWN) {
    Serial.println("[CAL] 1/2 请向下挥一下");
    led(48, 48, 48);
  } else if (calStep == CAL_LEFT) {
    Serial.println("[CAL] 2/2 请向左挥一下");
    led(0, 0, 48);
  }
}

void calRun(float dx, float dy, float dz) {
  float mag = sqrtf(dx * dx + dy * dy + dz * dz);

  if (!calArmed) {
    if (calQuietCnt < CAL_SETTLE) {
      if (mag < 0.3f) calQuietCnt++; else calQuietCnt = 0;
      return;
    }
    if (mag < CAL_G) return;
    calArmed = true;
    calN     = 0;
    calSum[0] = calSum[1] = calSum[2] = 0.0f;
  }

  calSum[0] += dx; calSum[1] += dy; calSum[2] += dz;
  calN++;
  if (calN < CAL_SAMPLES) return;

  float vx = calSum[0], vy = calSum[1], vz = calSum[2];
  float vm = sqrtf(vx * vx + vy * vy + vz * vz);
  if (vm < 1.0f) { calBeginStep(); return; }
  vx /= vm; vy /= vm; vz /= vm;

  if (calStep == CAL_DOWN) {
    float dvn = vx * gx + vy * gy + vz * gz;
    if (dvn > -0.55f) {
      Serial.println("[CAL] 不够向下，请再向下挥一次");
      calBeginStep();
      return;
    }
    calAxes[0][0] = vx; calAxes[0][1] = vy; calAxes[0][2] = vz;
    calStep = CAL_LEFT;
    calBeginStep();
    return;
  }

  float proj = vx * gx + vy * gy + vz * gz;
  vx -= proj * gx;
  vy -= proj * gy;
  vz -= proj * gz;
  vm = sqrtf(vx * vx + vy * vy + vz * vz);
  if (vm < 0.45f) {
    Serial.println("[CAL] 偏上/偏下，请水平向左再挥一次");
    calBeginStep();
    return;
  }
  calAxes[1][0] = vx / vm; calAxes[1][1] = vy / vm; calAxes[1][2] = vz / vm;
  calStep     = CAL_DONE;
  calDone     = true;
  strikeState = ST_IDLE;
  strikeArmed = false;
  lastHitMs   = millis();

  Serial.printf("[CAL] 完成：左轴=(%+.2f,%+.2f,%+.2f)\n",
                calAxes[1][0], calAxes[1][1], calAxes[1][2]);
  led(0, 48, 0);
  delay(200);
  ledStatus();
}

// ---------------------------------------------------------------- 初始化

bool initSensor() {
  static const uint32_t hzList[2] = {I2C_HZ, 50000};
  for (int i = 0; i < 2; i++) {
    busRecover();
    Wire.end();
    Wire.begin(PIN_SDA, PIN_SCL, hzList[i]);
    Wire.setTimeOut(50);
    delay(20);
    if (mpuSetup()) {
      Serial.printf("[OK] 传感器就绪（I2C %lu Hz）\n", (unsigned long)hzList[i]);
      return true;
    }
    Wire.beginTransmission(MPU_ADDR);
    uint8_t err = Wire.endTransmission();
    Serial.printf("[DIAG] %lu Hz 下地址 0x%02X 探测 err=%u\n",
                  (unsigned long)hzList[i], (unsigned)MPU_ADDR, err);
  }
  return false;
}

// 读取 NVS 中保存的设备名，无效则使用默认名
void loadDeviceName() {
  Preferences prefs;
  prefs.begin("airdrum", true);
  String saved = prefs.getString("name", "");
  prefs.end();
  bool ok = saved.length() > 0 && saved.length() <= MAX_NAME_LEN;
  strlcpy(deviceName, ok ? saved.c_str() : BLE_DEVICE_NAME, sizeof(deviceName));
}

void setup() {
  Serial.begin(115200);
  pinMode(PIN_BOOT, INPUT_PULLUP);

  led(0, 0, 32);

  Wire.begin(PIN_SDA, PIN_SCL, I2C_HZ);
  Wire.setTimeOut(50);

  if (!initSensor()) {
    Serial.printf("[ERR] 找不到 MPU6050 —— 请检查 SDA→GPIO%d  SCL→GPIO%d  VCC→5V0  GND→GND\n",
                  PIN_SDA, PIN_SCL);
    while (!initSensor()) {
      led(32, 0, 0);
      delay(200);
      led(0, 0, 0);
      delay(800);
    }
    Serial.println("[OK] 传感器重连成功");
  }

  // 静止采基线 500 点
  float sx = 0, sy = 0, sz = 0;
  int n = 0;
  for (int i = 0; i < 500; i++) {
    float ax, ay, az;
    if (mpuReadAccel(ax, ay, az)) { sx += ax; sy += ay; sz += az; n++; }
    delay(2);
  }
  if (n == 0) n = 1;
  gx = sx / n; gy = sy / n; gz = sz / n;
  fx = gx; fy = gy; fz = gz;
  pfx = fx; pfy = fy; pfz = fz;
  float g0 = sqrtf(gx * gx + gy * gy + gz * gz);
  Serial.printf("[OK] 重力基线 %.2f %.2f %.2f  合力 %.2f g\n", gx, gy, gz, g0);
  chooseDefaultHorizontalAxis();

  loadDeviceName();

  // 初始化 BLE-MIDI（低延迟连接间隔 7.5–15 ms）
  BLEDevice::init(deviceName);
  bleServer = BLEDevice::createServer();
  bleServer->setCallbacks(new ServerCallbacks());

  BLEService *svc = bleServer->createService(MIDI_SERVICE_UUID);
  midiChar = svc->createCharacteristic(
      MIDI_CHAR_UUID,
      BLECharacteristic::PROPERTY_READ |
          BLECharacteristic::PROPERTY_WRITE_NR |
          BLECharacteristic::PROPERTY_NOTIFY);
  midiChar->addDescriptor(new BLE2902());

  // 改名 / 校准控制特征：App 写入 UTF-8 名称或 "#CAL" 指令
  ctrlChar = svc->createCharacteristic(
      CTRL_CHAR_UUID,
      BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_WRITE);
  ctrlChar->setCallbacks(new CtrlCallbacks());
  svc->start();

  startAdvWithName(deviceName);

  Serial.printf("[OK] 广播中，设备名：%s（音符：下=%u 左=%u 右=%u）\n",
                deviceName, NOTE_MAIN, NOTE_SIDE, NOTE_CYMBAL);
  ledStatus();
  lastHitUs = micros() - REFRACT_US;
}

// ---------------------------------------------------------------- 状态机辅助

void enterCalibration() {
  calDone     = false;
  strikeState = ST_IDLE;
  swingCnt    = 0;
  brakeCnt    = 0;
  strikeArmed = true;
  lastHitMs   = 0;
  calStep     = CAL_DOWN;
  Serial.println("[CAL] 开始手动方向校准：先向下挥，再向左挥");
  calBeginStep();
}

// 急停峰值 → MIDI 力度（1..127）；不同方向使用各自的急停下限
uint8_t peakToVelocity(float g, float floorG) {
  float k = (g - floorG) / (FULL_G - floorG);
  int   v = 1 + (int)(k * 126.0f);
  if (v < 1)   v = 1;
  if (v > 127) v = 127;
  return (uint8_t)v;
}

// 三个方向中取反向急停最强的一路；无达标方向时返回 CLS_NONE
StrikeClass pickBrakeClass(float rV, float rH, float &bk) {
  float bk0 = (rV <= -DIR_DOT_V) ?  curVert  : -9.0f;
  float bk1 = (rH >=  DIR_DOT_H) ? -curHoriz : -9.0f;
  float bk2 = (rH <= -DIR_DOT_H) ?  curHoriz : -9.0f;
  if (bk0 >= bk1 && bk0 >= bk2) { bk = bk0; return bk0 > 0 ? CLS_DOWN : CLS_NONE; }
  if (bk1 >= bk2)               { bk = bk1; return bk1 > 0 ? CLS_LEFT : CLS_NONE; }
  bk = bk2;
  return bk2 > 0 ? CLS_RIGHT : CLS_NONE;
}

// 判断上一次击打后是否已重新武装：
// 任意方向出现新的挥出加速度（不限于上一次的方向）、或超过等待时间都算重新武装，
// 这样左/右/下快速交替和快速连打都不会被上一次的方向锁住
bool checkRearm(uint32_t nowMs) {
  if (curVert <= -REARM_G) return true;                                // 再次向下挥出
  if (curHoriz >= REARM_G_SIDE || curHoriz <= -REARM_G_SIDE) return true; // 向左或向右挥出
  return (uint32_t)(nowMs - lastHitMs) >= REARM_MS;
}

// 命中：发送 MIDI、记录统计并触发 LED 反馈
void onHit(uint32_t nowUs) {
  uint8_t vel  = peakToVelocity(brakePeak, strikeClass == CLS_DOWN ? HIT_G : HIT_G_SIDE);
  uint8_t note = noteByClass[strikeClass];
  if (bleConnected) sendNoteOn(note, vel);

  pendingNote  = note;
  pendingOff   = true;
  pendingOffAt = millis();
  hitCount++;
  lastHitUs    = nowUs;
  lastHitMs    = pendingOffAt;
  strikeArmed  = false;
  strikeState  = ST_IDLE;

#if DEBUG
  static const char* const DIR_NAME[3] = {"DOWN", "LEFT", "RIGHT"};
  Serial.printf("[%s] #%lu HIT %-5s note=%u v=%u peak=%.2fg\n",
                deviceName, (unsigned long)hitCount,
                DIR_NAME[strikeClass], note, (unsigned)vel, brakePeak);
#endif
  led(STRIKE_LED[strikeClass][0], STRIKE_LED[strikeClass][1], STRIKE_LED[strikeClass][2]);
}

// 击打状态机：IDLE（等待挥出）→ SWING（挥出中）→ BRAKE（急停取峰）
void strikeStep(float dmag, float dv, float hv, uint32_t nowUs, uint32_t nowMs) {
  switch (strikeState) {
    case ST_IDLE: {
      if (!strikeArmed) {
        if (!checkRearm(nowMs)) { swingCnt = 0; break; }
        strikeArmed = true;
      }
      if (dmag > SWING_G) {
        if (swingCnt < 255) swingCnt++;
      } else {
        swingCnt = 0;
      }
      if (swingCnt >= SWING_CONFIRM && (uint32_t)(nowUs - lastHitUs) > REFRACT_US) {
        strikeState  = ST_SWING;
        swingPeak    = dmag;
        swingStartUs = nowUs;
        swingCnt     = 0;
        brakeCnt     = 0;
        dirSumV = 0.0f; dirSumH = 0.0f; dirSumM = 0.0f;
      }
      break;
    }

    case ST_SWING: {
      if (dmag > swingPeak) swingPeak = dmag;
      // 只用能量足够的帧累计挥动方向，避免起手小抖动稀释水平方向的占比
      if (dmag >= DIR_MIN_MAG) {
        dirSumV += dv; dirSumH += hv; dirSumM += dmag;
      }
      float rV = (dirSumM > 0.1f) ? dirSumV / dirSumM : 0.0f;
      float rH = (dirSumM > 0.1f) ? dirSumH / dirSumM : 0.0f;

      if (rV > 0.5f && (uint32_t)(nowUs - swingStartUs) > 80000) {
        strikeState = ST_IDLE;
        break;
      }

      float bk;
      StrikeClass c = pickBrakeClass(rV, rH, bk);
      float thr = (c == CLS_DOWN) ? HIT_G : HIT_G_SIDE;
      if (c != CLS_NONE && bk > thr) {
        if (brakeCnt == 0 || c != strikeClass) {
          strikeClass  = c;
          brakeStartUs = nowUs;
          brakePeak    = dmag;
          brakeCnt     = 1;
        } else {
          if (dmag > brakePeak) brakePeak = dmag;
          if (brakeCnt < BRAKE_CONFIRM) brakeCnt++;
        }
        if (brakeCnt >= BRAKE_CONFIRM) {
          strikeState = ST_BRAKE;
          brakeCnt    = 0;
        }
      } else {
        brakeCnt = 0;
        if ((uint32_t)(nowUs - swingStartUs) > STROKE_TIMEOUT_US) {
          strikeState = ST_IDLE;
        }
      }
      break;
    }

    case ST_BRAKE:
      if (dmag > brakePeak) brakePeak = dmag;
      if ((uint32_t)(nowUs - brakeStartUs) >= BRAKE_WINDOW_US) {
        onHit(nowUs);
      }
      break;
  }
}

// 默认水平参考轴：选用与重力最垂直的传感器轴（避免默认 (1,0,0) 恰好竖直导致左右挥不出方向）
void chooseDefaultHorizontalAxis() {
  const float axes[3][3] = {{1.0f, 0.0f, 0.0f}, {0.0f, 1.0f, 0.0f}, {0.0f, 0.0f, 1.0f}};
  int best = 0;
  float bestPerp = -1.0f;
  for (int i = 0; i < 3; i++) {
    float d = axes[i][0] * gx + axes[i][1] * gy + axes[i][2] * gz;
    float perp = 1.0f - d * d;
    if (perp > bestPerp) { bestPerp = perp; best = i; }
  }
  calAxes[1][0] = axes[best][0];
  calAxes[1][1] = axes[best][1];
  calAxes[1][2] = axes[best][2];
#if DEBUG
  Serial.printf("[CAL] 默认水平轴：轴%d (%.0f,%.0f,%.0f)，可随时重新校准\n",
                best + 1, calAxes[1][0], calAxes[1][1], calAxes[1][2]);
#endif
}

// 运行时兜底：若校准轴几乎与重力平行（水平分量太小），自动改用最垂直的传感器轴
void horizontalFallbackAxis(float &hx, float &hy, float &hz) {
  const float axes[3][3] = {{1.0f, 0.0f, 0.0f}, {0.0f, 1.0f, 0.0f}, {0.0f, 0.0f, 1.0f}};
  int best = 0;
  float bestPerp = -1.0f;
  for (int i = 0; i < 3; i++) {
    float d = axes[i][0] * gx + axes[i][1] * gy + axes[i][2] * gz;
    float perp = 1.0f - d * d;
    if (perp > bestPerp) { bestPerp = perp; best = i; }
  }
  float ax = axes[best][0], ay = axes[best][1], az = axes[best][2];
  float d = ax * gx + ay * gy + az * gz;
  hx = ax - d * gx; hy = ay - d * gy; hz = az - d * gz;
}

// 单帧融合：低通滤波 → 重力估计 → 动态加速度分解到竖直/水平轴
void processSample(float ax, float ay, float az,
                   float wx, float wy, float wz, uint32_t nowUs) {
  static uint32_t lastSampleUs = 0;

  float dt = (nowUs - lastSampleUs) * 1e-6f;
  if (lastSampleUs == 0 || dt <= 0.0f || dt > 0.02f) dt = PERIOD_US * 1e-6f;
  lastSampleUs = nowUs;

  // 1) 一阶低通
  fx += LP_ALPHA * (ax - fx);
  fy += LP_ALPHA * (ay - fy);
  fz += LP_ALPHA * (az - fz);

  // 2) 陀螺跟随重力方向 + 静止互补滤波
  float fmag  = sqrtf(fx * fx + fy * fy + fz * fz);
  float dfx   = fx - pfx, dfy = fy - pfy, dfz = fz - pfz;
  float dfmag = sqrtf(dfx * dfx + dfy * dfy + dfz * dfz);

  gx -= (wy * gz - wz * gy) * dt;
  gy -= (wz * gx - wx * gz) * dt;
  gz -= (wx * gy - wy * gx) * dt;

  if (strikeState == ST_IDLE && fabsf(fmag - 1.0f) < 0.2f && dfmag < QUIET_DF) {
    gx += GRAV_ALPHA * (fx - gx);
    gy += GRAV_ALPHA * (fy - gy);
    gz += GRAV_ALPHA * (fz - gz);
  }
  pfx = fx; pfy = fy; pfz = fz;

  float gmag = sqrtf(gx * gx + gy * gy + gz * gz);
  if (gmag < 0.1f) { gx = 0.0f; gy = 0.0f; gz = 1.0f; gmag = 1.0f; }
  gx /= gmag; gy /= gmag; gz /= gmag;

  // 3) 动态加速度在竖直/水平轴上的投影
  float dx   = fx - gx, dy = fy - gy, dz = fz - gz;
  float dmag = sqrtf(dx * dx + dy * dy + dz * dz);
  float dv   = dx * gx + dy * gy + dz * gz;

  // 水平参考轴 = 校准得到的左方向在水平面上的投影
  float hd = calAxes[1][0] * gx + calAxes[1][1] * gy + calAxes[1][2] * gz;
  float hx = calAxes[1][0] - hd * gx;
  float hy = calAxes[1][1] - hd * gy;
  float hz = calAxes[1][2] - hd * gz;
  float hm = sqrtf(hx * hx + hy * hy + hz * hz);
  if (hm < 0.3f) {
    horizontalFallbackAxis(hx, hy, hz);
    hm = sqrtf(hx * hx + hy * hy + hz * hz);
    if (hm < 0.05f) { hx = 1.0f; hy = 0.0f; hz = 0.0f; hm = 1.0f; }
  }
  hx /= hm; hy /= hm; hz /= hm;
  float hv = dx * hx + dy * hy + dz * hz;

  if (dmag < DZ_G) {
    dmag = 0.0f; dv = 0.0f; hv = 0.0f;
  }

  curDyn = dmag; curVert = dv; curHoriz = hv;
  if (dmag > winPeak) winPeak = dmag;
  if (dv < winMinV) winMinV = dv;
  if (dv > winMaxV) winMaxV = dv;

  // 4) 校准或击打检测状态机
  if (calStep != CAL_DONE) {
    calRun(dx, dy, dz);
  } else if (calDone && bleConnected) {
    strikeStep(dmag, dv, hv, nowUs, millis());
  }
}

// ---------------------------------------------------------------- 主循环

void loop() {
  static uint32_t nextUs     = micros();
  static uint32_t lastTeleMs = 0;

  uint32_t nowUs = micros();

  // 短按板载 BOOT 键可随时触发两步方向校准（防抖）
  if (digitalRead(PIN_BOOT) == LOW && (uint32_t)(millis() - lastBootMs) > BOOT_DEBOUNCE_MS) {
    lastBootMs      = millis();
    calStartPending = true;
  }

  // 处理 BLE 回调置位的待办标志：校准请求 / 断线后重开广播
  portENTER_CRITICAL(&bleMux);
  bool calReq  = calStartPending;
  bool advReq  = advRestart && !bleConnected;
  calStartPending = false;
  if (advReq) advRestart = false;
  portEXIT_CRITICAL(&bleMux);

  if (calReq) enterCalibration();
  if (advReq) {
    startAdvWithName(deviceName);
#if DEBUG
    Serial.printf("[BLE] %s 重新广播中\n", deviceName);
#endif
  }

  float ax, ay, az, wx, wy, wz;
  if (mpuReadMotion(ax, ay, az, wx, wy, wz)) {
    processSample(ax, ay, az, wx, wy, wz, nowUs);
  }

  // 5) 补发 Note Off
  if (pendingOff && (uint32_t)(millis() - pendingOffAt) >= NOTE_OFF_MS) {
    if (bleConnected) sendNoteOff(pendingNote);
    pendingOff = false;
    ledStatus();
  }

  // 6) 每 500 ms 打印一次遥测（正式演示时将 DEBUG 设为 0 关闭）
  if ((uint32_t)(millis() - lastTeleMs) >= TELEMETRY_MS) {
    lastTeleMs = millis();
#if DEBUG
    Serial.printf("   d=%.2f  dv=%+.2f  hv=%+.2f  max=%.2f  %s\n",
                  curDyn, curVert, curHoriz, winPeak,
                  bleConnected ? "已连接" : "未连接");
#endif
    winPeak = 0.0f; winMinV = 0.0f; winMaxV = 0.0f;
  }

  // 7) 固定 500 Hz 节拍
  nextUs += PERIOD_US;
  int32_t wait = (int32_t)(nextUs - micros());
  if (wait > 0) {
    delayMicroseconds(wait);
  } else {
    nextUs = micros();
  }
}
