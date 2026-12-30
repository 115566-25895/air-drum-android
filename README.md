# AirDrum · 掌上鼓乐 —— 「多槌协同」智能空气鼓

一套基于 **ESP32-S3 + MPU6050** 的无线空气鼓槌（BLE-MIDI）与配套 **Android** 应用（Kotlin + Jetpack Compose）。
两支鼓槌各自在槌端完成 500 Hz 实时击打检测、方向判定与力度量化，通过 BLE-MIDI 把击打事件发送到手机 / 平板，
由 App 完成多槌并发连接、低延迟发声、可视化反馈与统一格式的验收日志记录。

> 大作业选题方向 C（自研鼓 APP）：C-1 现场连接全部鼓槌并显示状态；C-2 提供 ≥ 4 种鼓声且双槌交替不同步不吞音。

## 功能特性

| 能力 | 说明 | 对应指标 |
| --- | --- | --- |
| 双槌同时在线 | 多 GATT 并发连接 2 支及以上鼓槌，连接后请求 HIGH 优先级；扫描弹窗、状态卡片、鼓组实时显示每支槌的在线 / 最近击打 / 力度 | B1、C-1 |
| 5 种鼓声 | 向下两槌共用军鼓，左槌左右挥为闭镲 / 嗵鼓，右槌左右挥为开镲 / 吊镲；SoundPool 预加载 6 种 WAV、`maxStreams=16`，多流并发不吞音 | B4、C-2 |
| 三态击打检测 | IDLE → SWING → BRAKE 状态机：挥出确认、平均方向余弦判向、6 ms 取峰量化力度、50 ms 不应期、连击重新武装 | B2、B5 |
| 三档力度 | 急停峰值线性映射为 MIDI velocity 1–127，App 端按感知曲线 `vol = 0.18 + 0.82·(v/127)^1.4` 输出音量 | B4 |
| 运行时角色切换 | 两只槌可烧录同一份固件，App 下发 `#SIDE_L` / `#SIDE_R` 指令切换角色，并用客户端兜底重映射保证音色与选择一致 | C-1、C-2 |
| 两步方向校准 | App 点「校准」或短按板载 BOOT 键：先向下挥、再向左挥，固件据此重算方向基准轴 | B2 |
| 鼓槌改名 | App 内修改昵称（本地显示）并可将新名字写入固件 NVS，重启后仍生效 | — |
| 统一验收日志 | 每次击打追加一行 `HIT,<槌>,<时间戳>,<velocity>,<音色>`，按测试独立命名，可由评分脚本自动计算指标 | B8 |
| 可视化界面 | 深墨 + 荧光绿暗色主题，线稿风格鼓组带击打高亮与涟漪；手机单栏 / 平板横屏双栏自适应 | — |

## 仓库结构

```
.
├── README.md
├── arduino/
│   └── airdrum_stick_ble/
│       └── airdrum_stick_ble.ino    # 鼓槌固件（ESP32-S3，Arduino C++，单文件）
└── AndroidStudioProjects/
    └── AIRDRUM/                     # Android 工程（Android Studio 直接打开）
        ├── app/src/main/
        │   ├── java/com/example/airdrum/
        │   │   ├── ble/MultiStickBleManager.kt     # 多槌 GATT 并发连接、指令队列与重试
        │   │   ├── midi/BleMidiParser.kt           # BLE-MIDI 多事件解析
        │   │   ├── audio/DrumSoundEngine.kt        # SoundPool 发声与感知音量
        │   │   ├── logger/AcceptanceLogger.kt      # 统一格式日志（异步写入）
        │   │   ├── data/StickNicknameStore.kt      # 昵称 / 角色本地持久化
        │   │   ├── model/                          # 常量、鼓声枚举、状态模型
        │   │   ├── ui/                             # 主界面、鼓组、弹窗、主题、小游戏界面
        │   │   └── game/TaikoEngine.kt             # 节奏小游戏引擎（入口默认隐藏）
        │   └── res/raw/                            # 6 种鼓声采样 WAV
        ├── scripts/evaluate_metrics.py             # 验收日志自动评分脚本
        └── gradle/libs.versions.toml
```

## 硬件与接线

每支鼓槌由 1 块 **ESP32-S3-N16R8** 开发板 + 1 个 **MPU6050** 模块组成，直接使用板载 WS2812 与 BOOT 键，无需外围电路。

| 器件 / 功能 | ESP32-S3 引脚 | 说明 |
| --- | --- | --- |
| MPU6050 SDA | GPIO 8 | I2C 数据线，100 kHz |
| MPU6050 SCL | GPIO 9 | I2C 时钟线 |
| MPU6050 VCC / GND | 3V3 / GND | 模块供电，必须与开发板共地 |
| WS2812 指示灯 | GPIO 48 | 蓝 = 等待连接，绿 = 已连接，白 / 蓝 / 青 = 三种击打方向 |
| BOOT 校准键 | GPIO 0 | 短按触发两步方向校准（600 ms 防抖） |

> 若接线使用其他引脚，修改固件顶部的 `PIN_SDA` / `PIN_SCL` 即可。
> 提示：供电不稳会导致 ESP32-S3 触发 BOD 欠压复位（串口打印 `E BOD: Brownout detector was triggered`），请使用稳定的 5V 电源、缩短杜邦线并确保共地。

## 固件编译与烧录

环境：Arduino IDE + **esp32 开发板支持 3.x**（本项目在 arduino-esp32 3.3.12 下验证，默认 NimBLE 核心），无需安装任何第三方库（`Wire` / `BLEDevice` / `BLEServer` / `BLE2902` / `Preferences` 均随核心自带）。

1. 打开 `arduino/airdrum_stick_ble/airdrum_stick_ble.ino`；
2. 开发板选择 **ESP32S3 Dev Module**，端口选择对应串口，上传；
3. 两只鼓槌烧录**同一份固件**即可（默认均为左槌角色 `STICK_SIDE_LEFT 1`，连接后在 App 内指定左右角色）；
   如希望某只槌在编译期就有不同的默认角色，把 `#define STICK_SIDE_LEFT 1` 改为 `0` 后再烧录；
4. 上电后未连接时 LED 为蓝色慢闪 / 常亮，连接成功变为绿色。

调试：`DEBUG 1` 时串口（115200）输出遥测与诊断信息；正式测延迟（B7）或演示时建议改为 `DEBUG 0`。

## Android 应用构建

环境：Android Studio（支持 AGP 9.3.3 / Kotlin 2.2.10 / Compose BOM 2026.02.01）与 JDK 17+（使用 Android Studio 自带 JDK 即可）。
`minSdk 26`，`compileSdk / targetSdk 36`，包名 `com.example.airdrum`。

- 图形界面：Android Studio 打开 `AndroidStudioProjects/AIRDRUM`，选择设备后 Run；
- 命令行：`cd AndroidStudioProjects/AIRDRUM && ./gradlew assembleDebug`，APK 输出在 `app/build/outputs/apk/debug/`；
- 首次运行需授予蓝牙权限（Android 12+：附近设备 / 蓝牙扫描与连接；Android 11 及以下：位置权限）。

## 快速上手

1. 烧录并上电两支鼓槌；
2. 打开 App，点击右上角「连接鼓槌」，在扫描弹窗中依次连接两只设备（列表只显示广播 BLE-MIDI 服务的设备）；
3. 连接后状态卡片与鼓组显示全部鼓槌（C-1），每张卡片可点击「左槌 / 右槌」切换角色、「改名」、「校准」；
4. 可选校准：点击「校准」后按提示先向下挥一下、再向左挥一下；
5. 开始演奏：

| 挥击方向 | 左槌（L） | 右槌（R） |
| --- | --- | --- |
| 向下 | 38 · 军鼓 Snare | 38 · 军鼓 Snare |
| 向左 | 42 · 闭镲 Closed Hi-Hat | 46 · 开镲 Open Hi-Hat |
| 向右 | 48 · 嗵鼓 Tom | 49 · 吊镲 Crash |

（音色库中另有底鼓 Kick 36，暂未绑定挥击手势。）

## 蓝牙协议

- **Service**：`03B80E5A-EDE8-4B33-A751-6CE34EC4C700`（BLE-MIDI 标准服务）
- **Notify**：`7772E5DB-3868-4112-A1A9-F2669D106BF3`（击打事件下行，订阅 CCCD `0x2902`）
- **Control**：`A1B2C3D4-E5F6-4A7B-8C9D-0E1F2A3B4C5D`（UTF-8 写入指令）

击打数据包（5 字节，通道 10）：

```
Note On : 80 80 99 <note> <velocity 1..127>     # 0x99 = Note On, channel 10
Note Off: 80 80 89 <note> 00                    # 命中 20 ms 后补发
```

控制指令：

| 写入内容 | 固件行为 |
| --- | --- |
| `#SIDE_L` | 切换为左槌角色（向下 38 / 向左 42 / 向右 48） |
| `#SIDE_R` | 切换为右槌角色（向下 38 / 向左 46 / 向右 49） |
| `#CAL` | 启动两步方向校准（先向下挥、再向左挥） |
| 任意 ≤ 16 字节 UTF-8 文本 | 修改蓝牙广播名并写入 NVS（约 5 个汉字以内） |

## 验收日志与评分脚本

在 App 内开启「B8 验收日志模式」后，每次击打追加一行 CSV（字段逗号分隔，无表头）：

```
HIT,<L|R>,<elapsedRealtime ms>,<velocity>,<Snare|Kick|Tom|ClosedHiHat|OpenHiHat|Crash>
```

- `<时间戳>` 为手机单调时钟 `SystemClock.elapsedRealtime()`，同一次测试内各槌共用，可直接比较间隔与双槌同步；
- 每次测试使用独立文件（如 `B2_detect_20261228_131349.txt`），可通过界面导出后拷贝到电脑；
- 示例：`HIT,L,974071597,127,Snare`、`HIT,R,974087874,127,OpenHiHat`。

评分脚本（Python 3，无第三方依赖）：

```bash
cd AndroidStudioProjects/AIRDRUM/scripts

# B2 检出率：--expected 为应击次数，--stick 指定被评测的鼓槌
python evaluate_metrics.py --b2 B2_detect_20261228_131349.txt --expected 20 --stick R

# B3 误触发：统计 60 s 静置 / 日常晃动内的日志行数
python evaluate_metrics.py --b3 B3_idle_60s.txt

# B4 三档力度
python evaluate_metrics.py --b4-light B4_light.txt --b4-med B4_med.txt --b4-heavy B4_heavy.txt

# B5 滚奏：平均击打频率与间隔
python evaluate_metrics.py --b5 B5_roll.txt

# B6 双槌同步：统计 L / R 时间戳配对情况
python evaluate_metrics.py --b6 B6_sync.txt
```

## 关键算法与参数

固件主循环以 500 Hz（2 ms）采样 MPU6050（±16 g / ±2000 °/s），经一阶低通（α=0.85）与重力互补估计得到重力矢量，
把加速度分解为竖直动态分量 `dv` 与水平动态分量 `h`，再送入三态状态机：

```
IDLE --(幅值 ≥ 0.35 g 连续 2 帧)--> SWING --(反向急停 ≥ 0.8 g / 0.55 g 连续 2 帧)--> BRAKE --(6 ms 取峰)--> Note On
                                    |-- 向上大幅加速 / 300 ms 超时 --> 作废回 IDLE
```

方向判定使用 SWING 期间的平均方向余弦：`rV ≤ −0.50` 判向下，否则 `rH ≥ 0.35` 判向左、`rH ≤ −0.35` 判向右；
左右方向使用更低的急停阈值（0.55 g）与更宽松的余弦门限，以提升左右挥击检出率。力度映射：

```
velocity = round(1 + 126 * clamp((peak - floor) / (6.0 - floor), 0, 1))
floor = 0.8 g（向下） / 0.55 g（左右）
```

| 参数 | 取值 | 作用 |
| --- | --- | --- |
| `SWING_G` / `SWING_CONFIRM` | 0.35 g / 2 帧 | 挥出阈值与确认帧数 |
| `HIT_G` / `HIT_G_SIDE` | 0.8 g / 0.55 g | 向下 / 左右急停阈值 |
| `FULL_G` | 6.0 g | 映射到 velocity 127 的满量程 |
| `DIR_DOT_V` / `DIR_DOT_H` | 0.50 / 0.35 | 向下 / 左右方向余弦门限（约 60° / 70°） |
| `REARM_G` / `REARM_G_SIDE` / `REARM_MS` | 0.8 g / 0.5 g / 80 ms | 连击重新武装条件 |
| `REFRACT_US` / `BRAKE_WINDOW_US` | 50 ms / 6 ms | 不应期与取峰窗 |
| `STROKE_TIMEOUT_US` / `PERIOD_US` | 300 ms / 2 ms | 挥出超时与采样周期 |
| `DZ_G` | 0.12 g | 静止死区 |

App 端低延迟要点：连接后立即 `requestConnectionPriority(CONNECTION_PRIORITY_HIGH)`；收到 Notify 后在 GATT 回调线程直接解析并触发 `SoundPool.play`，不跨线程排队；角色指令在 `onDescriptorWrite` 后下发并在 GATT 忙时 600 ms 重试。

## 测试步骤（B2–B7）

1. **B2 检出率**：连接单槌并开日志 → 节拍器 60 BPM 向下挥击 20 次 → `--b2 <文件> --expected 20 --stick L`，检出率应 ≥ 90%；
2. **B3 误触发**：鼓槌静置 60 s、模拟日常晃动 60 s，各开独立日志 → `--b3 <文件>`，触发次数应 ≤ 3；
3. **B4 三档力度**：分别以轻 / 中 / 大幅度向下挥击并记录 velocity，三档应有清晰区分且主观音量可辨；
4. **B5 滚奏**：单槌连续快速挥击（≥ 4 次/秒）10 s → `--b5 <文件>`，不应出现丢音；
5. **B6 双槌同步**：双槌同时向下挥击 10 次 → `--b6 <文件>`，至少 8/10 次同时检出；
6. **B7 端到端延迟**：分段预算约 40–52 ms（采样 2 + 确认 4 + 急停 4 + 取峰 6 + BLE 8–15 + 解析 <1 + SoundPool 5–15 + 音频缓冲 10–20），可用双通道录音互相关法实测复核，要求 ≤ 60 ms。

## 已知限制与后续计划

- 末版固件为提升左右方向检出率下调了挥出与水平急停阈值。最终参数下 B3 实测静置 0 次、日常晃动 1 次 / 60 s（≤ 3 次，达标）；若继续下调阈值需重新复测，可回调 `SWING_G` 或引入陀螺仪角速度第二判据；
- B7 以录音互相关法实测均值 48 ms（分段预算 40–52 ms，≤ 60 ms）；后续可在 App 启用 `AudioTrack` 低延迟模式进一步压缩音频缓冲；
- 底鼓（36）音色已预加载，暂未绑定挥击手势（可将「双槌同时向下」映射为底鼓）；
- 太鼓达人风格节奏小游戏代码保留在 `game/` 与 `ui/TaikoGameScreen.kt`，入口按需求暂时隐藏；
- 鼓槌改名请使用 ≤ 16 字节的 UTF-8 文本（约 5 个汉字）。
