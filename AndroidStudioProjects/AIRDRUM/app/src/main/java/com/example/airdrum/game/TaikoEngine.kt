package com.example.airdrum.game

import kotlin.random.Random

/** 太鼓达人式音符类型：咚（红）/ 咔（蓝） */
enum class TaikoNoteType { DON, KA }

/** 一次敲击的判定结果 */
enum class TaikoJudge(val label: String) {
    PERFECT("良"),
    GOOD("可"),
    MISS("不可")
}

/** 谱面中的一个音符（timeMs 为相对乐曲开始的毫秒） */
data class TaikoNote(
    val id: Int,
    val timeMs: Long,
    val type: TaikoNoteType
)

/** 一次判定产生的反馈（供界面做飘字与震动） */
data class TaikoHitFeedback(
    val judge: TaikoJudge,
    val type: TaikoNoteType,
    val combo: Int,
    val gainedScore: Int,
    val atMs: Long
)

/** 游戏运行阶段 */
enum class TaikoPhase { READY, PLAYING, FINISHED }

/** 一局游戏的完整快照（不可变，驱动 Compose 重绘） */
data class TaikoGameState(
    val phase: TaikoPhase = TaikoPhase.READY,
    val notes: List<TaikoNote> = emptyList(),
    /** 已判定音符的判定结果，按音符 id 索引；null 表示尚未判定 */
    val judged: Map<Int, TaikoJudge> = emptyMap(),
    val score: Int = 0,
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val perfectCount: Int = 0,
    val goodCount: Int = 0,
    val missCount: Int = 0,
    /** 游戏时钟：从开始玩起到当前经过的毫秒数 */
    val elapsedMs: Long = 0L,
    /** 乐曲总时长（最后一个音符之后再多留一点缓冲） */
    val durationMs: Long = 0L,
    /** 最近一次判定的反馈，用于飘字动画 */
    val lastFeedback: TaikoHitFeedback? = null,
    /** 最近一次敲击类型与序号，用于鼓面按压动效（即使没打中音符也要有反馈） */
    val pressType: TaikoNoteType? = null,
    val pressSequence: Int = 0
) {
    val totalNotes: Int get() = notes.size
    val judgedCount: Int get() = perfectCount + goodCount + missCount
}

/**
 * 太鼓达人式玩法引擎（纯 Kotlin，无 Android 依赖，便于测试）：
 * - 谱面自动生成：BPM 与音符密度递增，咚/咔交替，偶尔穿插连打
 * - 判定窗口：良 ±45ms、可 ±110ms、漏打超过 +110ms 记为不可
 * - 计分：良 100 分、可 50 分，连击 ≥10 时按连击数加成（最多 3 倍）
 */
class TaikoEngine(private val random: Random = Random.Default) {

    companion object {
        /** 音符从屏幕右侧出现到抵达判定线所走的距离对应时长（即滚动时间） */
        const val APPROACH_MS = 1600L
        const val PERFECT_WINDOW_MS = 45L
        const val GOOD_WINDOW_MS = 110L
        const val BASE_BPM = 100

        private const val SCORE_PERFECT = 100
        private const val SCORE_GOOD = 50
    }

    private var notes: List<TaikoNote> = emptyList()
    private var judged: MutableMap<Int, TaikoJudge> = mutableMapOf()
    private var startAtMs: Long = 0L
    private var gameDurationMs: Long = 0L
    private var phase: TaikoPhase = TaikoPhase.READY

    private var score = 0
    private var combo = 0
    private var maxCombo = 0
    private var perfectCount = 0
    private var goodCount = 0
    private var missCount = 0
    private var lastFeedback: TaikoHitFeedback? = null
    private var pressType: TaikoNoteType? = null
    private var pressColor: Int = 0
    private var nextUnjudgedIndex = 0

    /** 生成一曲谱面：约 45 秒，节奏逐渐加快、由简到难 */
    private fun chart(): List<TaikoNote> {
        val list = ArrayList<TaikoNote>()
        var time = 1800L          // 开头留一点准备时间
        var id = 0
        val endMs = 42000L

        while (time < endMs) {
            val progress = (time / endMs.toFloat()).coerceIn(0f, 1f)
            // BPM 从 100 逐渐提升到 140，节拍间隔逐步缩短
            val bpm = BASE_BPM + (40f * progress).toInt()
            val beat = 60_000L / bpm
            val step = when {
                progress < 0.2f -> beat * 2   // 前半段：每两拍一个
                progress < 0.5f -> beat       // 中段：每拍一个
                else -> beat / 2              // 后段：八分音符，少量十六分冲刺
            }
            val type = if ((id % 4) == 1 || (id % 4) == 3) TaikoNoteType.KA else TaikoNoteType.DON
            list.add(TaikoNote(id++, time, type))

            // 后段偶尔插入一个十六分音符的“咚”作变化
            if (progress > 0.6f && id % 9 == 0) {
                list.add(TaikoNote(id++, time + step / 2, TaikoNoteType.DON))
            }
            time += step
        }
        return list
    }

    /** 开始新一局 */
    fun start(nowMs: Long) {
        notes = chart()
        judged = mutableMapOf()
        startAtMs = nowMs
        gameDurationMs = (notes.lastOrNull()?.timeMs ?: 0L) + 1500L
        phase = TaikoPhase.PLAYING
        score = 0; combo = 0; maxCombo = 0
        perfectCount = 0; goodCount = 0; missCount = 0
        nextUnjudgedIndex = 0
        lastFeedback = null
        pressType = null
        pressColor = 0
    }

    fun reset() {
        phase = TaikoPhase.READY
        lastFeedback = null
        pressType = null
    }

    fun nowElapsed(nowMs: Long): Long = (nowMs - startAtMs).coerceAtLeast(0L)

    /** 每帧推进：检测漏打的音符并更新游戏时长进度，返回是否需要刷新界面 */
    fun update(nowMs: Long): Boolean {
        if (phase != TaikoPhase.PLAYING) return false
        val elapsed = nowElapsed(nowMs)
        var changed = false

        // 超过判定窗口仍未击打的音符记为不可
        while (nextUnjudgedIndex < notes.size) {
            val note = notes[nextUnjudgedIndex]
            if (elapsed > note.timeMs + GOOD_WINDOW_MS) {
                judged[note.id] = TaikoJudge.MISS
                missCount++
                combo = 0
                nextUnjudgedIndex++
                changed = true
            } else {
                break
            }
        }

        if (elapsed >= gameDurationMs) {
            phase = TaikoPhase.FINISHED
            changed = true
        }
        return changed
    }

    /**
     * 玩家敲击（来自鼓槌事件或屏幕左右点击）：
     * 在判定窗口内找最近的未判定音符；窗口内没有音符则只做鼓面动画，不计分也不断连。
     */
    fun onHit(type: TaikoNoteType, nowMs: Long): Boolean {
        pressType = type
        pressColor++
        if (phase != TaikoPhase.PLAYING) return true

        val elapsed = nowElapsed(nowMs)
        var bestIndex = -1
        var bestDelta = Long.MAX_VALUE
        for (i in nextUnjudgedIndex until notes.size) {
            val note = notes[i]
            val delta = kotlin.math.abs(note.timeMs - elapsed)
            if (delta > GOOD_WINDOW_MS) {
                if (note.timeMs > elapsed) break // 后面的音符更远
                continue
            }
            if (delta < bestDelta) {
                bestDelta = delta
                bestIndex = i
            }
        }
        if (bestIndex < 0) return true

        val note = notes[bestIndex]
        // 类型不同：咚打成了咔 → 记为不可
        val judge = when {
            note.type != type -> TaikoJudge.MISS
            bestDelta <= PERFECT_WINDOW_MS -> TaikoJudge.PERFECT
            else -> TaikoJudge.GOOD
        }
        judged[note.id] = judge
        // 顺带把更早的、已经超过窗口的音符判为不可
        while (nextUnjudgedIndex < bestIndex) {
            val skipped = notes[nextUnjudgedIndex]
            if (!judged.containsKey(skipped.id)) {
                judged[skipped.id] = TaikoJudge.MISS
                missCount++
                combo = 0
            }
            nextUnjudgedIndex++
        }
        nextUnjudgedIndex = bestIndex + 1

        var gained = 0
        when (judge) {
            TaikoJudge.PERFECT -> {
                perfectCount++
                combo++
                gained = SCORE_PERFECT * comboBonus(combo)
            }
            TaikoJudge.GOOD -> {
                goodCount++
                combo++
                gained = SCORE_GOOD * comboBonus(combo)
            }
            TaikoJudge.MISS -> {
                missCount++
                combo = 0
            }
        }
        if (combo > maxCombo) maxCombo = combo
        score += gained
        lastFeedback = TaikoHitFeedback(judge, type, combo, gained, elapsed)
        return true
    }

    /** 连击加成：10 连起 2 倍，25 连起 3 倍 */
    private fun comboBonus(combo: Int): Int = when {
        combo >= 25 -> 3
        combo >= 10 -> 2
        else -> 1
    }

    fun snapshot(nowMs: Long): TaikoGameState {
        val elapsed = if (phase == TaikoPhase.PLAYING) nowElapsed(nowMs) else 0L
        return TaikoGameState(
            phase = phase,
            notes = notes,
            judged = judged,
            score = score,
            combo = combo,
            maxCombo = maxCombo,
            perfectCount = perfectCount,
            goodCount = goodCount,
            missCount = missCount,
            elapsedMs = elapsed,
            durationMs = gameDurationMs,
            lastFeedback = lastFeedback,
            pressType = pressType,
            pressSequence = pressColor
        )
    }

    fun hasNotes(): Boolean = notes.isNotEmpty()
}
