package com.example.airdrum.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.example.airdrum.model.DrumSound
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

/**
 * 基于 SoundPool 的低延迟多路混音鼓声引擎：
 * - maxStreams = 16，支持双槌高速交替与单槌滚奏不吞音（C-2 / B5）
 * - 使用感知力度曲线映射 0–127 力度，使轻/中/重三档听感清晰可分（B4）
 * - play() 非阻塞且线程安全，可直接在 BLE 回调线程触发，将端到端延迟降至最低（B7）
 */
class DrumSoundEngine(context: Context) {

    private val soundPool: SoundPool
    private val soundIds = ConcurrentHashMap<DrumSound, Int>()
    private val loadedSounds = ConcurrentHashMap<Int, Boolean>()

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(16)
            .setAudioAttributes(attrs)
            .build()

        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                loadedSounds[sampleId] = true
            }
        }

        // 启动时将全部 6 种无静音头 WAV 预加载到内存
        DrumSound.entries.forEach { drum ->
            val id = soundPool.load(context, drum.rawResId, 1)
            soundIds[drum] = id
        }
    }

    fun play(note: Int, velocity: Int) {
        val drum = DrumSound.fromMidiNote(note)
        playDrum(drum, velocity)
    }

    fun playDrum(drum: DrumSound, velocity: Int) {
        val soundId = soundIds[drum] ?: return
        if (loadedSounds[soundId] != true) return

        val norm = (velocity.coerceIn(1, 127) / 127f)
        // 感知非线性映射：保留轻击细节，同时让轻/中/重三档音量区分明显
        val volume = (0.18f + 0.82f * norm.pow(1.4f)).coerceIn(0.18f, 1.0f)

        soundPool.play(soundId, volume, volume, 1, 0, 1.0f)
    }

    fun release() {
        soundPool.release()
        soundIds.clear()
        loadedSounds.clear()
    }
}
