package com.example.airdrum.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.airdrum.model.ScannedBleDevice

@Composable
fun ScanDialog(
    devices: List<ScannedBleDevice>,
    nicknames: Map<String, String>,
    isScanning: Boolean,
    onStartScan: (Boolean) -> Unit,
    onStopScan: () -> Unit,
    onConnect: (ScannedBleDevice, String) -> Unit,
    onRename: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var showAll by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ScannedBleDevice?>(null) }

    AlertDialog(
        onDismissRequest = {
            onStopScan()
            onDismiss()
        },
        title = { Text("扫描并连接 BLE-MIDI 鼓槌") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("显示所有蓝牙设备", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = showAll,
                        onCheckedChange = { checked ->
                            showAll = checked
                            onStartScan(checked)
                        }
                    )
                }

                if (isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (devices.isEmpty()) {
                    Text(
                        text = "未发现鼓槌设备。请确认 ESP32 已开机广播，或打开上方“显示所有蓝牙设备”。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(devices, key = { it.address }) { device ->
                            val nickname = nicknames[device.address]
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = nickname ?: device.name,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = "${device.rssi} dBm",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        val infoText = buildString {
                                            if (nickname != null) append("${device.name} · ")
                                            append(device.address)
                                            if (device.hasMidiService) append(" · 标准 BLE-MIDI")
                                        }
                                        Text(
                                            text = infoText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { renameTarget = device }) {
                                            Text("改名")
                                        }
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(bottom = 6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onConnect(device, "L") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("连为左槌 (L)")
                                        }
                                        OutlinedButton(
                                            onClick = { onConnect(device, "R") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("连为右槌 (R)")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (isScanning) onStopScan() else onStartScan(showAll)
            }) {
                Text(if (isScanning) "停止扫描" else "重新扫描")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onStopScan()
                onDismiss()
            }) {
                Text("关闭")
            }
        }
    )

    renameTarget?.let { target ->
        RenameStickDialog(
            title = "设置设备昵称",
            subtitle = "蓝牙名：${target.name}（${target.address}）",
            initialName = nicknames[target.address] ?: "",
            showWriteOption = false,
            onConfirm = { newName, _ ->
                onRename(target.address, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }
}
