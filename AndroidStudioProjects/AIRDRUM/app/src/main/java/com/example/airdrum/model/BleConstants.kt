package com.example.airdrum.model

import java.util.UUID

object BleConstants {
    // 标准 BLE-MIDI GATT Service & Characteristic UUID
    val MIDI_SERVICE_UUID: UUID = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700")
    val MIDI_CHARACTERISTIC_UUID: UUID = UUID.fromString("7772E5DB-3868-4112-A1A9-F2669D106BF3")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    // 自定义改名控制特征 UUID（与固件 CTRL_CHAR_UUID 保持一致），写入 UTF-8 字符串修改鼓槌蓝牙名
    val CTRL_CHARACTERISTIC_UUID: UUID = UUID.fromString("A1B2C3D4-E5F6-4A7B-8C9D-0E1F2A3B4C5D")
    const val MAX_DEVICE_NAME_BYTES = 16

    // 控制指令：写入 CTRL 特征（与固件约定）
    const val CMD_CALIBRATE = "#CAL"
    /** 设置本槌在软件中的角色：左槌用其「左挥」音色（闭镲 42 / 嗵鼓 48），右槌用「左挥/右挥」换镲（开镲 46 / 吊镲 49） */
    const val CMD_ROLE_LEFT = "#SIDE_L"
    const val CMD_ROLE_RIGHT = "#SIDE_R"

    // 常用 GM 打击乐音符（通道 10，状态字节 0x99）
    const val NOTE_KICK = 36
    const val NOTE_SNARE = 38
    const val NOTE_HIHAT_CLOSED = 42
    const val NOTE_HIHAT_OPEN = 46
    const val NOTE_TOM_LOW = 45
    const val NOTE_TOM_MID = 48
    const val NOTE_CRASH = 49
    const val NOTE_TOM_HIGH = 50
}
