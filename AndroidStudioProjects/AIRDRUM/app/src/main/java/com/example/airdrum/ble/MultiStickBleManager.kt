package com.example.airdrum.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.example.airdrum.data.StickNicknameStore
import com.example.airdrum.midi.BleMidiParser
import com.example.airdrum.model.BleConstants
import com.example.airdrum.model.DrumHitEvent
import com.example.airdrum.model.DrumSound
import com.example.airdrum.model.StickConnectionState
import com.example.airdrum.model.StickStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * 多槌并发 BLE-MIDI 连接管理器（对应 C-1 / B1 / B7）：
 * - 支持同时连接 2 只及以上鼓槌，独立维护每只鼓槌的 BluetoothGatt 与状态
 * - 连接后立即请求 CONNECTION_PRIORITY_HIGH 降低蓝牙传输延迟
 * - 收到 BLE-MIDI Notify 后直接在回调线程触发 onHit，避免线程切换延迟
 */
class MultiStickBleManager(
    private val context: Context,
    private val onHit: (DrumHitEvent) -> Unit,
    private val onNameWriteResult: (address: String, name: String, ok: Boolean) -> Unit = { _, _, _ -> }
) {
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private val nicknameStore = StickNicknameStore(context)

    private val gattMap = ConcurrentHashMap<String, BluetoothGatt>()
    private val statusMap = ConcurrentHashMap<String, StickStatus>()
    private val roleMap = ConcurrentHashMap<String, String>()   // address -> "L" / "R"，App 内选择
    private val roleLock = Any()
    private val rolePrefs by lazy {
        context.getSharedPreferences("airdrum_roles", Context.MODE_PRIVATE)
    }

    private fun loadRoles() {
        rolePrefs.all.forEach { (address, value) ->
            if (value is String && (value == "L" || value == "R")) roleMap[address] = value
        }
    }

    init {
        loadRoles()
    }
    private val ctrlCharMap = ConcurrentHashMap<String, BluetoothGattCharacteristic>()
    private val pendingNameWrites = ConcurrentHashMap<String, String>()
    /** 因 GATT 正忙（例如刚写完 CCCD）而尚未成功下发的角色指令 */
    private val pendingRoles = ConcurrentHashMap<String, String>()
    private val retryHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val _sticks = MutableStateFlow<List<StickStatus>>(emptyList())
    val sticks: StateFlow<List<StickStatus>> = _sticks.asStateFlow()

    private val _nicknames = MutableStateFlow(nicknameStore.all())
    val nicknames: StateFlow<Map<String, String>> = _nicknames.asStateFlow()

    private fun publishSticks() {
        _sticks.value = statusMap.values.sortedBy { it.stickId }
    }

    private fun inferStickId(deviceName: String, requestedId: String?, address: String = ""): String {
        if (!requestedId.isNullOrBlank()) return requestedId
        // 1) 之前在这个地址上手动选过的角色最优先
        roleMap[address]?.let { return it }
        // 2) 按设备名里的 _L / _R 推断
        val upper = deviceName.uppercase()
        if (upper.contains("_L") || upper.contains("LEFT")) return "L"
        if (upper.contains("_R") || upper.contains("RIGHT")) return "R"
        // 3) 否则取尚未占用的角色；都被占用时按已连接数量顺延
        return synchronized(roleLock) {
            when {
                statusMap.values.none { it.stickId == "L" } -> "L"
                statusMap.values.none { it.stickId == "R" } -> "R"
                else -> "S${statusMap.size + 1}"
            }
        }
    }

    /** 记住某个地址在 App 里选择的左/右角色（下次连接优先采用） */
    fun setPreferredRole(address: String, stickId: String) {
        if (stickId == "L" || stickId == "R") {
            roleMap[address] = stickId
            rolePrefs.edit().putString(address, stickId).apply()
        }
    }

    /** 已连接的鼓槌切换角色：更新内存/持久化选择并立刻下发指令给固件 */
    fun changeRole(address: String, stickId: String): Boolean {
        setPreferredRole(address, stickId)
        statusMap[address]?.let { current ->
            statusMap[address] = current.copy(stickId = stickId)
            publishSticks()
        }
        pendingRoles[address] = stickId
        return flushRole(address)
    }

    /** 尝试下发挂起的角色指令；GATT 忙时保留，待回调后重试 */
    private fun flushRole(address: String): Boolean {
        val role = pendingRoles[address] ?: return true
        val cmd = if (role == "R") BleConstants.CMD_ROLE_RIGHT else BleConstants.CMD_ROLE_LEFT
        val ok = writeCtrl(address, cmd.toByteArray(Charsets.UTF_8))
        if (ok) pendingRoles.remove(address)
        return ok
    }

    @SuppressLint("MissingPermission")
    fun connectStick(address: String, deviceName: String, preferredStickId: String? = null) {
        val adapter = bluetoothManager?.adapter ?: return
        val device = adapter.getRemoteDevice(address) ?: return

        // 若该地址已有旧连接，先清理
        gattMap.remove(address)?.close()

        val stickId = inferStickId(deviceName, preferredStickId, address)
        statusMap[address] = StickStatus(
            stickId = stickId,
            deviceName = deviceName,
            address = address,
            state = StickConnectionState.CONNECTING,
            nickname = nicknameStore.get(address)
        )
        publishSticks()

        val gatt = device.connectGatt(
            context,
            false,
            createGattCallback(address, stickId),
            BluetoothDevice.TRANSPORT_LE
        )
        gattMap[address] = gatt
    }

    @SuppressLint("MissingPermission")
    fun disconnectStick(address: String) {
        gattMap.remove(address)?.let { gatt ->
            gatt.disconnect()
            gatt.close()
        }
        ctrlCharMap.remove(address)
        pendingNameWrites.remove(address)
        pendingRoles.remove(address)
        statusMap.remove(address)
        publishSticks()
    }

    @SuppressLint("MissingPermission")
    fun disconnectAll() {
        gattMap.values.forEach { gatt ->
            gatt.disconnect()
            gatt.close()
        }
        gattMap.clear()
        ctrlCharMap.clear()
        pendingNameWrites.clear()
        pendingRoles.clear()
        statusMap.clear()
        publishSticks()
    }

    /** 设置本地昵称（仅 App 内显示；传空字符串则恢复默认名称） */
    fun setNickname(address: String, nickname: String) {
        nicknameStore.set(address, nickname)
        _nicknames.value = nicknameStore.all()
        statusMap[address]?.let { current ->
            statusMap[address] = current.copy(nickname = nickname.trim().ifEmpty { null })
            publishSticks()
        }
    }

    /** 把新名字写入 ESP32 鼓槌（修改真实蓝牙名并保存到其 NVS） */
    @SuppressLint("MissingPermission")
    fun writeDeviceName(address: String, newName: String): Boolean {
        val bytes = newName.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > BleConstants.MAX_DEVICE_NAME_BYTES) return false

        pendingNameWrites[address] = newName
        val ok = writeCtrl(address, bytes)
        if (!ok) pendingNameWrites.remove(address)
        return ok
    }

    /** 发送校准指令，触发鼓槌两步方向校准（先向下挥、再向左挥） */
    fun startCalibration(address: String): Boolean =
        writeCtrl(address, BleConstants.CMD_CALIBRATE.toByteArray(Charsets.UTF_8))

    /** 下发角色指令：让这只鼓槌在软件中充当左槌（closes hi-hat）或右槌（open hi-hat / crash） */
    fun setStickRole(address: String, stickId: String): Boolean {
        val cmd = if (stickId == "R") BleConstants.CMD_ROLE_RIGHT else BleConstants.CMD_ROLE_LEFT
        return writeCtrl(address, cmd.toByteArray(Charsets.UTF_8))
    }

    @SuppressLint("MissingPermission")
    private fun writeCtrl(address: String, bytes: ByteArray): Boolean {
        val gatt = gattMap[address] ?: return false
        val ctrlChar = ctrlCharMap[address] ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                ctrlChar,
                bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            ctrlChar.value = bytes
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(ctrlChar)
        }
    }

    private fun createGattCallback(address: String, stickId: String) = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                // 压低蓝牙连接间隔（约 7.5–15 ms），确保满足 B7 延迟 ≤ 60 ms
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                updateStatus(address) { it.copy(state = StickConnectionState.CONNECTED) }
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                updateStatus(address) { it.copy(state = StickConnectionState.DISCONNECTED) }
                gatt.close()
                gattMap.remove(address)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val midiService = gatt.getService(BleConstants.MIDI_SERVICE_UUID) ?: return
            val midiChar = midiService.getCharacteristic(BleConstants.MIDI_CHARACTERISTIC_UUID) ?: return

            // 取当前有效的左右角色（用户可能在服务发现前就改过）
            val role = statusMap[address]?.stickId ?: stickId
            pendingRoles[address] = role
            midiService.getCharacteristic(BleConstants.CTRL_CHARACTERISTIC_UUID)?.let { ctrl ->
                ctrlCharMap[address] = ctrl
            }

            gatt.setCharacteristicNotification(midiChar, true)
            val cccd = midiChar.getDescriptor(BleConstants.CCCD_UUID)
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(cccd)
                }
                // 等 onDescriptorWrite 回调后再下发角色指令，避免 GATT 忙导致写失败；
                // 万一回调没来，600ms 后再兜底重试一次
                retryHandler.postDelayed({ flushRole(address) }, 600)
            } else {
                flushRole(address)
            }
        }

        // CCCD 写完后 GATT 空闲了，此时再下发挂起的角色指令
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == BleConstants.CCCD_UUID) {
                flushRole(address)
            }
        }

        // Android 13+ (API 33+) 回调
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == BleConstants.MIDI_CHARACTERISTIC_UUID) {
                handleMidiBytes(address, currentStickId(address, stickId), value)
            }
        }

        // Android 8–12 (API 26–32) 兼容回调
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == BleConstants.MIDI_CHARACTERISTIC_UUID
            ) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                handleMidiBytes(address, currentStickId(address, stickId), bytes)
            }
        }

        // 改名写入结果回调；顺便在 GATT 空闲后继续补发挂起的角色指令
        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (characteristic.uuid == BleConstants.CTRL_CHARACTERISTIC_UUID) {
                val name = pendingNameWrites.remove(address)
                if (name != null) {
                    onNameWriteResult(address, name, status == BluetoothGatt.GATT_SUCCESS)
                }
                flushRole(address)
            }
        }
    }

    private fun currentStickId(address: String, fallback: String): String =
        statusMap[address]?.stickId ?: roleMap[address] ?: fallback

    /** 软件角色兜底映射：即使固件尚未收到角色指令，也按 App 里选的左/右纠正音符 */
    private fun remapForRole(stickId: String, note: Int): Int = when (stickId) {
        "R" -> when (note) {
            42 -> 46
            48 -> 49
            else -> note
        }
        "L" -> when (note) {
            46 -> 42
            49 -> 48
            else -> note
        }
        else -> note
    }

    private fun handleMidiBytes(address: String, stickId: String, bytes: ByteArray) {
        val events = BleMidiParser.parse(stickId, bytes)
        for (event in events) {
            val mappedNote = remapForRole(stickId, event.note)
            val mapped = if (mappedNote != event.note) {
                event.copy(note = mappedNote, drumName = DrumSound.fromMidiNote(mappedNote).logName)
            } else {
                event
            }
            // 优先发声与记录
            onHit(mapped)
            updateStatus(address) { prev ->
                prev.copy(
                    lastHitTimeMs = mapped.timestampMs,
                    lastVelocity = mapped.velocity,
                    lastDrumName = mapped.drumName,
                    hitCount = prev.hitCount + 1
                )
            }
        }
    }

    private fun updateStatus(address: String, transform: (StickStatus) -> StickStatus) {
        val current = statusMap[address] ?: return
        statusMap[address] = transform(current)
        publishSticks()
    }
}
