package com.example.airdrum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.airdrum.model.DrumSound
import com.example.airdrum.model.StickConnectionState
import com.example.airdrum.model.StickStatus
import com.example.airdrum.ui.theme.Amber
import com.example.airdrum.ui.theme.CymbalCyan
import com.example.airdrum.ui.theme.InkBg
import com.example.airdrum.ui.theme.InkBgTop
import com.example.airdrum.ui.theme.InkError
import com.example.airdrum.ui.theme.InkMuted
import com.example.airdrum.ui.theme.InkOutline
import com.example.airdrum.ui.theme.InkSurface
import com.example.airdrum.ui.theme.InkText
import com.example.airdrum.ui.theme.Lime

private val LOG_PRESETS = listOf(
    "B2_detect" to "B2 检出率",
    "B3_false" to "B3 误触发",
    "B4_light" to "B4 轻击",
    "B4_med" to "B4 中击",
    "B4_heavy" to "B4 重击",
    "B5_roll" to "B5 滚奏",
    "B6_sync" to "B6 双槌同步"
)

/** 宽度达到该阈值即视为宽屏（平板横竖屏、手机横屏），使用左右两栏布局 */
private val TWO_PANE_MIN_WIDTH = 600.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: DrumViewModel,
    onRequestPermissionsAndScan: () -> Unit
) {
    val sticks by viewModel.sticks.collectAsState()
    val nicknames by viewModel.nicknames.collectAsState()
    val scannedDevices by viewModel.scannedDevices.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val loggedCount by viewModel.loggedCount.collectAsState()
    val currentLogFile by viewModel.currentLogFile.collectAsState()
    val recentLogLines by viewModel.recentLogLines.collectAsState()
    val activeDrum by viewModel.activeDrum.collectAsState()
    val hitSequence by viewModel.hitSequence.collectAsState()
    val lastVelocity by viewModel.lastVelocity.collectAsState()
    val selectedTag by viewModel.selectedTag.collectAsState()
    val statusToast by viewModel.statusToast.collectAsState()
    val inGame by viewModel.inGame.collectAsState()
    val taikoState by viewModel.taikoState.collectAsState()

    var showScanDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<StickStatus?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusToast) {
        statusToast?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    if (inGame) {
        TaikoGameScreen(
            state = taikoState,
            onStart = { viewModel.startGame() },
            onExit = { viewModel.closeGame() },
            onScreenHit = { viewModel.gameScreenHit(it) },
            onTick = { viewModel.tickGame() }
        )
        return
    }

    AppBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        titleContentColor = InkText,
                        actionIconContentColor = InkText
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Lime)
                            )
                            Spacer(modifier = Modifier.width(9.dp))
                            Column {
                                Text(
                                    text = "掌上鼓乐",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = InkText
                                )
                                Text(
                                    text = "AIRDRUM · 挥槌即奏",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkMuted,
                                    letterSpacing = 1.2.sp
                                )
                            }
                        }
                    },
                    actions = {
                        // 小游戏入口暂时隐藏；需要时恢复下面这个按钮即可
                        // TextButton(onClick = { viewModel.openGame() }) { Text("小游戏") }
                        Button(
                            onClick = {
                                onRequestPermissionsAndScan()
                                showScanDialog = true
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Lime,
                                contentColor = Color(0xFF10160A)
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            modifier = Modifier.padding(end = 14.dp)
                        ) {
                            Text("连接鼓槌", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (maxWidth >= TWO_PANE_MIN_WIDTH) {
                    // 宽屏（平板横竖屏/手机横屏）：左侧鼓组，右侧状态 + 日志
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = 1280.dp)
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            DrumSection(
                                activeDrum = activeDrum,
                                velocity = lastVelocity,
                                hitSequence = hitSequence,
                                onDrumClick = { viewModel.triggerManualHit(it) }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            StatusSection(
                                sticks = sticks,
                                onRename = { renameTarget = it },
                                onCalibrate = { viewModel.calibrateStick(it) },
                                onSetRole = { address, role -> viewModel.setStickRole(address, role) },
                                onDisconnect = { viewModel.disconnectStick(it) }
                            )
                            LogSection(
                                isRecording = isRecording,
                                loggedCount = loggedCount,
                                currentLogFile = currentLogFile,
                                recentLogLines = recentLogLines,
                                selectedTag = selectedTag,
                                onToggleRecording = { viewModel.toggleRecording() },
                                onSelectTag = { viewModel.selectLogTag(it) },
                                onExport = { viewModel.exportLatestLog() }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                } else {
                    // 窄屏（手机竖屏）：单列滚动，内容限制最大宽度并居中
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = 560.dp)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        StatusSection(
                            sticks = sticks,
                            onRename = { renameTarget = it },
                            onCalibrate = { viewModel.calibrateStick(it) },
                            onSetRole = { address, role -> viewModel.setStickRole(address, role) },
                            onDisconnect = { viewModel.disconnectStick(it) }
                        )
                        DrumSection(
                            activeDrum = activeDrum,
                            velocity = lastVelocity,
                            hitSequence = hitSequence,
                            onDrumClick = { viewModel.triggerManualHit(it) }
                        )
                        LogSection(
                            isRecording = isRecording,
                            loggedCount = loggedCount,
                            currentLogFile = currentLogFile,
                            recentLogLines = recentLogLines,
                            selectedTag = selectedTag,
                            onToggleRecording = { viewModel.toggleRecording() },
                            onSelectTag = { viewModel.selectLogTag(it) },
                            onExport = { viewModel.exportLatestLog() }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showScanDialog) {
        ScanDialog(
            devices = scannedDevices,
            nicknames = nicknames,
            isScanning = isScanning,
            onStartScan = { showAll -> viewModel.startScan(showAll) },
            onStopScan = { viewModel.stopScan() },
            onConnect = { device, slot -> viewModel.connectDevice(device, slot) },
            onRename = { address, name -> viewModel.setStickNickname(address, name) },
            onDismiss = { showScanDialog = false }
        )
    }

    renameTarget?.let { target ->
        RenameStickDialog(
            title = "给鼓槌改名",
            subtitle = "[${target.stickId}] 蓝牙名：${target.deviceName}（${target.address}）",
            initialName = target.nickname ?: target.deviceName,
            showWriteOption = target.state == StickConnectionState.CONNECTED,
            onConfirm = { newName, writeToDevice ->
                viewModel.renameStick(target.address, newName, writeToDevice)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }
}

// ---------------------------------------------------------------- 视觉基础组件

/** 深墨底 + 两团柔和品牌光晕 */
@Composable
private fun AppBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(InkBgTop, InkBg)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r1 = size.width * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Lime.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.02f),
                    radius = r1
                ),
                radius = r1,
                center = Offset(size.width * 0.95f, size.height * 0.02f)
            )
            val r2 = size.width * 0.56f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(CymbalCyan.copy(alpha = 0.07f), Color.Transparent),
                    center = Offset(size.width * 0.02f, size.height * 0.96f),
                    radius = r2
                ),
                radius = r2,
                center = Offset(size.width * 0.02f, size.height * 0.96f)
            )
        }
        content()
    }
}

/** 磨砂质感卡片：深色面 + 1dp 细描边 + 顶部微高光渐变 */
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    paddingValues: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = InkSurface,
        border = BorderStroke(1.dp, accent?.copy(alpha = 0.42f) ?: InkOutline),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.04f), Color.Transparent)
                    )
                )
                .padding(paddingValues),
            content = content
        )
    }
}

@Composable
private fun SectionTitle(title: String, hint: String? = null) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Lime)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = InkText
            )
        }
        if (hint != null) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = InkMuted,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}

// ---------------------------------------------------------------- 各功能区块

@Composable
private fun StatusSection(
    sticks: List<StickStatus>,
    onRename: (StickStatus) -> Unit,
    onCalibrate: (String) -> Unit,
    onSetRole: (String, String) -> Unit,
    onDisconnect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(
            title = "鼓槌连接状态 (${sticks.count { it.state == StickConnectionState.CONNECTED }} / ${sticks.size})",
            hint = "软件内选择左槌 / 右槌，连接后立即可敲"
        )

        if (sticks.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Lime.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("＋", color = Lime, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "还没有连接鼓槌",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkText
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "点右上角「连接鼓槌」，把左槌 (L) 和右槌 (R) 一起接入",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            sticks.forEach { stick ->
                StickStatusCard(
                    stick = stick,
                    onRename = { onRename(stick) },
                    onCalibrate = { onCalibrate(stick.address) },
                    onSetRole = { role -> onSetRole(stick.address, role) },
                    onDisconnect = { onDisconnect(stick.address) }
                )
            }
        }
    }
}

@Composable
private fun DrumSection(
    activeDrum: DrumSound?,
    velocity: Int,
    hitSequence: Int,
    onDrumClick: (DrumSound) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(
            title = "可视鼓组",
            hint = "点击图标可试音 · 挥槌实时反馈"
        )
        DrumKitPanel(
            activeDrum = activeDrum,
            velocity = velocity,
            hitSequence = hitSequence,
            onDrumClick = onDrumClick
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogSection(
    isRecording: Boolean,
    loggedCount: Int,
    currentLogFile: String?,
    recentLogLines: List<String>,
    selectedTag: String,
    onToggleRecording: () -> Unit,
    onSelectTag: (String) -> Unit,
    onExport: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accent = if (isRecording) Lime else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isRecording) Lime else InkMuted.copy(alpha = 0.5f))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "B8 验收日志",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = InkText
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (isRecording) "正在录制 · 已记录 $loggedCount 击" else "开启后按固定格式记录统一时钟日志",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isRecording) Lime else InkMuted
                )
            }
            Switch(
                checked = isRecording,
                onCheckedChange = { onToggleRecording() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF10160A),
                    checkedTrackColor = Lime,
                    uncheckedThumbColor = InkMuted,
                    uncheckedTrackColor = InkOutline,
                    uncheckedBorderColor = InkOutline
                )
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LOG_PRESETS.forEach { (tag, label) ->
                val selected = selectedTag == tag
                FilterChip(
                    selected = selected,
                    onClick = { if (!isRecording) onSelectTag(tag) },
                    shape = RoundedCornerShape(10.dp),
                    label = { Text(label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Transparent,
                        labelColor = InkMuted,
                        selectedContainerColor = Lime.copy(alpha = 0.16f),
                        selectedLabelColor = Lime
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = !isRecording,
                        selected = selected,
                        borderColor = InkOutline,
                        selectedBorderColor = Lime.copy(alpha = 0.55f),
                        disabledBorderColor = InkOutline.copy(alpha = 0.4f)
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = currentLogFile?.let { "当前文件：$it" } ?: "尚未生成日志文件",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = InkMuted,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onExport,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Lime.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Lime),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("导出日志", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (recentLogLines.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF070A0F),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    recentLogLines.forEachIndexed { index, line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (index == recentLogLines.lastIndex) Lime else Lime.copy(alpha = 0.62f)
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 鼓槌状态卡片

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickStatusCard(
    stick: StickStatus,
    onRename: () -> Unit,
    onCalibrate: () -> Unit,
    onSetRole: (String) -> Unit,
    onDisconnect: () -> Unit
) {
    val statusColor = when (stick.state) {
        StickConnectionState.CONNECTED -> Lime
        StickConnectionState.CONNECTING -> Amber
        StickConnectionState.DISCONNECTED -> InkError
    }
    val connected = stick.state == StickConnectionState.CONNECTED
    val velocityFraction by animateFloatAsState(
        targetValue = (stick.lastVelocity / 127f).coerceIn(0f, 1f),
        animationSpec = tween(120),
        label = "stickVelocity"
    )

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accent = statusColor,
        paddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "[${stick.stickId}] ${stick.displayName}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = InkText
                )
                if (stick.nickname != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stick.deviceName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = InkMuted
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stick.state.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniStat(modifier = Modifier.weight(1f), label = "总计", value = "${stick.hitCount} 击")
            MiniStat(modifier = Modifier.weight(1f), label = "最近", value = stick.lastDrumName)
            MiniStat(
                modifier = Modifier.weight(1f),
                label = "力度",
                value = if (stick.lastVelocity > 0) "${stick.lastVelocity}" else "—",
                valueColor = if (stick.lastVelocity > 0) Lime else InkText
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.07f))
        ) {
            if (velocityFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(velocityFraction)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Brush.horizontalGradient(listOf(Lime, Amber)))
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 软件内指定这只鼓槌充当左槌（闭镲 42 / 嗵鼓 48）还是右槌（开镲 46 / 吊镲 49）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "软件角色",
                style = MaterialTheme.typography.labelSmall,
                color = InkMuted,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            RoleChip(
                label = "左槌 · 闭镲/嗵鼓",
                selected = stick.stickId == "L",
                enabled = connected,
                accent = CymbalCyan,
                onClick = { onSetRole("L") }
            )
            RoleChip(
                label = "右槌 · 开镲/吊镲",
                selected = stick.stickId == "R",
                enabled = connected,
                accent = Lime,
                onClick = { onSetRole("R") }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onRename,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Text("改名", color = InkText, fontWeight = FontWeight.Medium)
            }
            TextButton(
                onClick = onCalibrate,
                enabled = connected,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Text(
                    "校准",
                    color = if (connected) CymbalCyan else InkMuted.copy(alpha = 0.45f),
                    fontWeight = FontWeight.Medium
                )
            }
            TextButton(
                onClick = onDisconnect,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Text("断开", color = InkError, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun MiniStat(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    valueColor: Color = InkText
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.045f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.05f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = InkMuted
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RoleChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        label = { Text(label, fontSize = 12.sp) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = InkMuted,
            selectedContainerColor = accent.copy(alpha = 0.16f),
            selectedLabelColor = accent,
            disabledLabelColor = InkMuted.copy(alpha = 0.4f),
            disabledContainerColor = Color.Transparent
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = InkOutline,
            selectedBorderColor = accent.copy(alpha = 0.55f),
            disabledBorderColor = InkOutline.copy(alpha = 0.4f)
        )
    )
}
