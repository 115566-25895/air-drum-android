package com.example.airdrum.logger

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.airdrum.model.DrumHitEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 任务书 B8 验收日志模块：
 * - 通过协程 Channel 异步落盘，绝不阻塞发声线程
 * - 每行固定格式：HIT,<槌编号>,<毫秒时间戳>,<velocity 0-127>,<音区/音色名>
 * - 支持按测试项命名文件并通过系统分享菜单一键导出给 Python 评分脚本
 */
class AcceptanceLogger(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeChannel = Channel<String>(Channel.UNLIMITED)

    private var writer: BufferedWriter? = null
    private var currentFile: File? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _loggedCount = MutableStateFlow(0)
    val loggedCount: StateFlow<Int> = _loggedCount.asStateFlow()

    private val _currentFileName = MutableStateFlow<String?>(null)
    val currentFileName: StateFlow<String?> = _currentFileName.asStateFlow()

    private val _recentLines = MutableStateFlow<List<String>>(emptyList())
    val recentLines: StateFlow<List<String>> = _recentLines.asStateFlow()

    init {
        scope.launch {
            for (line in writeChannel) {
                try {
                    writer?.apply {
                        write(line)
                        newLine()
                        flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun startSession(tag: String = "B8_test") {
        stopSession()
        val logDir = File(context.filesDir, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(logDir, "${tag}_${stamp}.txt")
        currentFile = file
        writer = BufferedWriter(FileWriter(file, true))
        _loggedCount.value = 0
        _recentLines.value = emptyList()
        _currentFileName.value = file.name
        _isRecording.value = true
    }

    fun stopSession() {
        _isRecording.value = false
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Exception) {
        } finally {
            writer = null
        }
    }

    fun record(event: DrumHitEvent) {
        if (!_isRecording.value) return
        val line = event.toLogLine()
        writeChannel.trySend(line)
        _loggedCount.value += 1
        _recentLines.value = (listOf(line) + _recentLines.value).take(8)
    }

    fun shareLatestLog(): Boolean {
        val file = currentFile ?: return false
        if (!file.exists()) return false
        try {
            writer?.flush()
        } catch (_: Exception) {
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "AirDrum 验收日志 - ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "导出 B8 验收日志").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return true
    }

    fun release() {
        stopSession()
        writeChannel.close()
        scope.cancel()
    }
}
