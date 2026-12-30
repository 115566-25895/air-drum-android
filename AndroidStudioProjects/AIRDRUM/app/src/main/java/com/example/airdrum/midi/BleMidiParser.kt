package com.example.airdrum.midi

import android.os.SystemClock
import com.example.airdrum.model.DrumHitEvent
import com.example.airdrum.model.DrumSound

/**
 * 解析标准 BLE-MIDI 数据包（支持单包 5 字节如 80 80 99 26 63 及多事件合并包）。
 * 统一使用手机端 SystemClock.elapsedRealtime() 打戳，满足任务书 B6 双槌同步与 B8 统一时钟要求。
 */
object BleMidiParser {

    fun parse(stickId: String, packet: ByteArray): List<DrumHitEvent> {
        if (packet.size < 3) return emptyList()
        val nowMs = SystemClock.elapsedRealtime()
        val events = mutableListOf<DrumHitEvent>()

        // 第 0 字节是 BLE-MIDI Header（高两位 10xxxxxx）
        var idx = 1
        var runningStatus = 0

        while (idx < packet.size) {
            val b = packet[idx].toInt() and 0xFF

            // 跳过 BLE-MIDI 时间戳字节（最高位为 1，通常 0x80..0xFF）
            if ((b and 0x80) != 0) {
                // 如果紧接着下一个字节也是 >= 0x80，则当前字节为时间戳，下一字节为 MIDI 状态字节
                if (idx + 1 < packet.size && (packet[idx + 1].toInt() and 0x80) != 0) {
                    idx++
                    runningStatus = packet[idx].toInt() and 0xFF
                    idx++
                } else {
                    // 仅有一个 >= 0x80 字节时，若处于数据流开头则视为时间戳，继续沿用 runningStatus
                    idx++
                }
            }

            if (runningStatus == 0) break

            val command = runningStatus and 0xF0
            when (command) {
                0x90 -> { // Note On (含 GM 打击乐通道 10 的 0x99)
                    if (idx + 1 >= packet.size) break
                    val note = packet[idx].toInt() and 0x7F
                    val velocity = packet[idx + 1].toInt() and 0x7F
                    idx += 2

                    // velocity == 0 在 MIDI 规范中等价于 Note Off，忽略避免重复触发
                    if (velocity > 0) {
                        val sound = DrumSound.fromMidiNote(note)
                        events.add(
                            DrumHitEvent(
                                stickId = stickId,
                                timestampMs = nowMs,
                                note = note,
                                velocity = velocity,
                                drumName = sound.logName
                            )
                        )
                    }
                }
                0x80, 0xA0, 0xB0, 0xE0 -> {
                    // Note Off / Poly Pressure / Control Change / Pitch Bend：跳过 2 个数据字节
                    idx += 2
                }
                0xC0, 0xD0 -> {
                    // Program Change / Channel Pressure：跳过 1 个数据字节
                    idx += 1
                }
                else -> {
                    idx++
                }
            }
        }
        return events
    }
}
