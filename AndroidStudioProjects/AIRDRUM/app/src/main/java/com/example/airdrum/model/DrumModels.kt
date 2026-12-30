package com.example.airdrum.model

import androidx.annotation.RawRes
import com.example.airdrum.R

enum class DrumSound(
    val note: Int,
    val displayNameCn: String,
    val logName: String,
    @RawRes val rawResId: Int
) {
    KICK(BleConstants.NOTE_KICK, "底鼓", "Kick", R.raw.kick_36),
    SNARE(BleConstants.NOTE_SNARE, "军鼓", "Snare", R.raw.snare_38),
    HIHAT_CLOSED(BleConstants.NOTE_HIHAT_CLOSED, "闭镲", "ClosedHiHat", R.raw.hihat_closed_42),
    HIHAT_OPEN(BleConstants.NOTE_HIHAT_OPEN, "开镲", "OpenHiHat", R.raw.hihat_open_46),
    CRASH(BleConstants.NOTE_CRASH, "吊镲", "Crash", R.raw.crash_49),
    TOM(BleConstants.NOTE_TOM_MID, "嗵鼓", "Tom", R.raw.tom_48);

    companion object {
        fun fromMidiNote(note: Int): DrumSound {
            return when (note) {
                35, 36 -> KICK
                38, 40 -> SNARE
                42, 44 -> HIHAT_CLOSED
                46 -> HIHAT_OPEN
                49, 51, 57 -> CRASH
                45, 47, 48, 50 -> TOM
                else -> SNARE
            }
        }
    }
}

enum class StickConnectionState(val label: String) {
    DISCONNECTED("未连接"),
    CONNECTING("连接中"),
    CONNECTED("已连接")
}

data class DrumHitEvent(
    val stickId: String,
    val timestampMs: Long,
    val note: Int,
    val velocity: Int,
    val drumName: String
) {
    // 严格符合任务书 B8 固定日志格式
    fun toLogLine(): String = "HIT,$stickId,$timestampMs,$velocity,$drumName"
}

data class StickStatus(
    val stickId: String,
    val deviceName: String,
    val address: String,
    val state: StickConnectionState,
    val lastHitTimeMs: Long = 0L,
    val lastVelocity: Int = 0,
    val lastDrumName: String = "-",
    val hitCount: Int = 0,
    val nickname: String? = null
) {
    /** 界面优先显示本地昵称，没有则显示设备蓝牙名 */
    val displayName: String
        get() = nickname?.takeIf { it.isNotBlank() } ?: deviceName
}

data class ScannedBleDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val hasMidiService: Boolean
)
