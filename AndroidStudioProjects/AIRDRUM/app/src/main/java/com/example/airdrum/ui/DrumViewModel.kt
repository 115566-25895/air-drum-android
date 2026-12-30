package com.example.airdrum.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import com.example.airdrum.game.TaikoEngine
import com.example.airdrum.game.TaikoGameState
import com.example.airdrum.game.TaikoNoteType
import com.example.airdrum.game.TaikoPhase
import com.example.airdrum.audio.DrumSoundEngine
import com.example.airdrum.ble.BleScanner
import com.example.airdrum.ble.MultiStickBleManager
import com.example.airdrum.logger.AcceptanceLogger
import com.example.airdrum.model.DrumHitEvent
import com.example.airdrum.model.DrumSound
import com.example.airdrum.model.ScannedBleDevice
import com.example.airdrum.model.StickStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class DrumViewModel(application: Application) : AndroidViewModel(application) {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val soundEngine = DrumSoundEngine(application)
    private val logger = AcceptanceLogger(application)
    private val scanner = BleScanner(application)
    private val bleManager = MultiStickBleManager(application, { event ->
        handleHitEvent(event)
    }, { _, name, ok ->
        _statusToast.value = if (ok) {
            "已写入鼓槌设备名「$name」，断开重连/重新扫描后显示新蓝牙名"
        } else {
            "写入鼓槌设备名失败，请重试"
        }
    })

    val sticks: StateFlow<List<StickStatus>> = bleManager.sticks
    val nicknames: StateFlow<Map<String, String>> = bleManager.nicknames
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = scanner.devices
    val isScanning: StateFlow<Boolean> = scanner.isScanning

    val isRecording: StateFlow<Boolean> = logger.isRecording
    val loggedCount: StateFlow<Int> = logger.loggedCount
    val currentLogFile: StateFlow<String?> = logger.currentFileName
    val recentLogLines: StateFlow<List<String>> = logger.recentLines

    private val _activeDrum = MutableStateFlow<DrumSound?>(null)
    val activeDrum: StateFlow<DrumSound?> = _activeDrum.asStateFlow()

    private val _hitSequence = MutableStateFlow(0)
    val hitSequence: StateFlow<Int> = _hitSequence.asStateFlow()

    private val _lastVelocity = MutableStateFlow(0)
    val lastVelocity: StateFlow<Int> = _lastVelocity.asStateFlow()

    private val _selectedTag = MutableStateFlow("B2_detect")
    val selectedTag: StateFlow<String> = _selectedTag.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    // ---- 太鼓小游戏 ----
    private val taikoEngine = TaikoEngine()
    private var taikoFrameJob: Job? = null
    private var taikoLoopRunning = false

    private val _taikoState = MutableStateFlow(TaikoGameState())
    val taikoState: StateFlow<TaikoGameState> = _taikoState.asStateFlow()

    private val _inGame = MutableStateFlow(false)
    val inGame: StateFlow<Boolean> = _inGame.asStateFlow()

    fun openGame() {
        taikoEngine.reset()
        _taikoState.value = taikoEngine.snapshot(SystemClock.elapsedRealtime())
        _inGame.value = true
    }

    fun closeGame() {
        stopGameLoop()
        taikoEngine.reset()
        _taikoState.value = TaikoGameState()
        _inGame.value = false
    }

    fun startGame() {
        val now = SystemClock.elapsedRealtime()
        taikoEngine.start(now)
        _taikoState.value = taikoEngine.snapshot(now)
        stopGameLoop()
        taikoLoopRunning = true
        taikoFrameJob = uiScope.launch {
            while (taikoLoopRunning) {
                tickGame()
                if (taikoEngine.snapshot(SystemClock.elapsedRealtime()).phase != TaikoPhase.PLAYING) break
                delay(16)
            }
            taikoLoopRunning = false
        }
    }

    /** 由界面每帧调用，把游戏时钟推进到当前时刻（防止后台协程被系统节流） */
    fun tickGame() {
        if (!_inGame.value || !taikoLoopRunning) return
        val now = SystemClock.elapsedRealtime()
        val changed = taikoEngine.update(now)
        val snap = taikoEngine.snapshot(now)
        if (changed || snap.phase == TaikoPhase.FINISHED) {
            _taikoState.value = snap
        }
    }

    private fun stopGameLoop() {
        taikoLoopRunning = false
        taikoFrameJob?.cancel()
        taikoFrameJob = null
    }

    /** 游戏内敲击：由鼓槌事件或屏幕点击触发 */
    private fun taikoHit(type: TaikoNoteType) {
        val now = SystemClock.elapsedRealtime()
        taikoEngine.onHit(type, now)
        _taikoState.value = taikoEngine.snapshot(now)
    }

    private fun handleHitEvent(event: DrumHitEvent) {
        // 1. 最高优先级：立即在当前线程触发低延迟发声
        soundEngine.play(event.note, event.velocity)

        // 1.5 若身处小游戏，同时把这次击打映射成游戏输入：
        //     向下挥（军鼓 / 底鼓）→ 咚；向左或向右挥（镲 / 嗵鼓）→ 咔
        if (_inGame.value) {
            val drumInGame = DrumSound.fromMidiNote(event.note)
            val type = when (drumInGame) {
                DrumSound.SNARE, DrumSound.KICK -> TaikoNoteType.DON
                else -> TaikoNoteType.KA
            }
            taikoHit(type)
        }

        // 2. 异步写入 B8 验收日志（非阻塞）
        logger.record(event)

        // 3. 轻量 UI 击打动效（hitSequence 每次自增，保证连击同一鼓也能重新触发动画）
        //    游戏界面打开时不更新鼓组高亮，避免无用重组
        if (!_inGame.value) {
            val drum = DrumSound.fromMidiNote(event.note)
            val seq = _hitSequence.value + 1
            _hitSequence.value = seq
            _activeDrum.value = drum
            _lastVelocity.value = event.velocity
            uiScope.launch {
                delay(120)
                if (_hitSequence.value == seq) {
                    _activeDrum.value = null
                }
            }
        }
    }

    /** 点击虚拟鼓垫试音（可用于离线测试多路混音与日志格式） */
    fun triggerManualHit(drum: DrumSound, velocity: Int = 100) {
        val event = DrumHitEvent(
            stickId = "PAD",
            timestampMs = SystemClock.elapsedRealtime(),
            note = drum.note,
            velocity = velocity,
            drumName = drum.logName
        )
        handleHitEvent(event)
    }

    /** 小游戏屏幕鼓面点击 */
    fun gameScreenHit(type: TaikoNoteType) {
        if (!_inGame.value) return
        soundEngine.playDrum(
            if (type == TaikoNoteType.DON) DrumSound.SNARE else DrumSound.HIHAT_CLOSED,
            110
        )
        taikoHit(type)
    }

    fun startScan(showAll: Boolean = false) {
        val ok = scanner.startScan(includeAll = showAll)
        if (!ok) {
            _statusToast.value = "请先打开手机蓝牙并授予蓝牙权限"
        }
    }

    fun stopScan() {
        scanner.stopScan()
    }

    fun connectDevice(device: ScannedBleDevice, preferredStickId: String? = null) {
        bleManager.connectStick(device.address, device.name, preferredStickId)
    }

    /** 已连接的鼓槌：在软件里切换左槌 / 右槌（重新下发角色指令，并记住该地址的选择） */
    fun setStickRole(address: String, stickId: String) {
        val ok = bleManager.changeRole(address, stickId)
        _statusToast.value = if (ok) {
            if (stickId == "R") "已设为右槌：左挥=开镲，右挥=吊镲"
            else "已设为左槌：左挥=闭镲，右挥=嗵鼓"
        } else {
            "角色指令发送失败，请稍后重试"
        }
    }

    fun disconnectStick(address: String) {
        bleManager.disconnectStick(address)
    }

    /** 扫描弹窗中设置本地昵称 */
    fun setStickNickname(address: String, nickname: String) {
        bleManager.setNickname(address, nickname)
    }

    /** 状态卡片改名：保存本地昵称；writeToDevice 为 true 时同时写入鼓槌真实蓝牙名 */
    fun renameStick(address: String, nickname: String, writeToDevice: Boolean) {
        val trimmed = nickname.trim()
        if (writeToDevice && trimmed.isEmpty()) {
            _statusToast.value = "写入设备的名字不能为空"
            return
        }
        bleManager.setNickname(address, trimmed)
        if (writeToDevice) {
            val started = bleManager.writeDeviceName(address, trimmed)
            if (!started) {
                _statusToast.value = "已保存本地昵称，但写入鼓槌失败，请重新连接后再试"
            }
        }
    }

    /** 发送校准指令：先向下挥一下，再向左挥一下 */
    fun calibrateStick(address: String) {
        val ok = bleManager.startCalibration(address)
        _statusToast.value = if (ok) {
            "已启动校准：请先向下挥一下，再向左挥一下（完成后即可正常击打）"
        } else {
            "校准指令发送失败，请确认鼓槌已连接后重试"
        }
    }

    fun selectLogTag(tag: String) {
        _selectedTag.value = tag
    }

    fun toggleRecording() {
        if (logger.isRecording.value) {
            logger.stopSession()
            _statusToast.value = "已停止录制，可点击导出日志"
        } else {
            logger.startSession(_selectedTag.value)
            _statusToast.value = "开始验收录制：${_selectedTag.value}"
        }
    }

    fun exportLatestLog() {
        val shared = logger.shareLatestLog()
        if (!shared) {
            _statusToast.value = "暂无可导出的日志，请先开启验收模式录制"
        }
    }

    fun clearToast() {
        _statusToast.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopGameLoop()
        scanner.stopScan()
        bleManager.disconnectAll()
        logger.release()
        soundEngine.release()
        uiScope.cancel()
    }
}
