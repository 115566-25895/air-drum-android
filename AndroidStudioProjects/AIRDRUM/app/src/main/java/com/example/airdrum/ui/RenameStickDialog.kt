package com.example.airdrum.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.airdrum.model.BleConstants

/**
 * 鼓槌改名弹窗：
 * - 名称保存在本机作为显示昵称，留空保存可恢复默认名称
 * - showWriteOption 为 true（已连接）时可选同时写入鼓槌设备，修改真实蓝牙名
 */
@Composable
fun RenameStickDialog(
    title: String,
    subtitle: String,
    initialName: String,
    showWriteOption: Boolean,
    onConfirm: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var writeToDevice by remember { mutableStateOf(false) }

    val trimmed = name.trim()
    val byteLen = trimmed.toByteArray(Charsets.UTF_8).size
    val tooLong = writeToDevice && byteLen > BleConstants.MAX_DEVICE_NAME_BYTES
    val invalid = tooLong || (writeToDevice && trimmed.isEmpty())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("名称") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (showWriteOption) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = writeToDevice,
                            onCheckedChange = { writeToDevice = it }
                        )
                        Text(
                            text = "同时写入鼓槌设备（修改真实蓝牙名）",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    Text(
                        text = if (tooLong) {
                            "设备蓝牙名最多 ${BleConstants.MAX_DEVICE_NAME_BYTES} 字节（约 5 个汉字）"
                        } else {
                            "仅保存在本机，连接后优先显示；留空保存可恢复默认名称"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tooLong) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                } else {
                    Text(
                        text = "仅保存在本机，连接后优先显示；留空保存可恢复默认名称",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed, showWriteOption && writeToDevice) },
                enabled = !invalid
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
