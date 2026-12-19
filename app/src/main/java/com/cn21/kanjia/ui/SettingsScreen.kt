package com.cn21.kanjia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cn21.kanjia.ui.components.KanJiaDialog
import com.cn21.kanjia.ui.components.SectionTitle
import com.cn21.kanjia.ui.components.SettingRow

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    var dialog by remember { mutableStateOf<String?>(null) }
    var showLogout by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设置", style = MaterialTheme.typography.headlineMedium)

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("账号", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Text(
                    vm.prefs.mobile.ifBlank { "已登录" },
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "共 ${vm.devices.size} 台设备",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionTitle("解码设置")
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DecodeOption(
                    title = "实时视频解码",
                    description = "影响实时监控画面的解码方式，切换后重新取流生效",
                    hardware = vm.realtimeHardware,
                    onChange = vm::updateRealtimeHardware
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))
                DecodeOption(
                    title = "云回看解码",
                    description = "影响云端录像的解码方式",
                    hardware = vm.cloudHardware,
                    onChange = vm::updateCloudHardware
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "硬解：芯片解码，兼容性优秀，功耗一般\n软解：CPU解码，兼容性最佳，功耗较高",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionTitle("关于")
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                SettingRow(
                    title = "版本升级",
                    subtitle = "当前版本 v2.0.0",
                    onClick = { dialog = "version" }
                )
                HorizontalDivider()
                SettingRow(
                    title = "隐私政策",
                    onClick = { dialog = "privacy" }
                )
                HorizontalDivider()
                SettingRow(
                    title = "服务协议",
                    onClick = { dialog = "service" }
                )
                HorizontalDivider()
                SettingRow(
                    title = "上传日志",
                    subtitle = "遇到问题时可用于反馈",
                    onClick = { dialog = "logs" }
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { showLogout = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("退出登录")
        }

        Text(
            "天翼看家 Compose 重写版 · 非官方客户端",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
    }

    if (showLogout) {
        KanJiaDialog(
            title = "退出登录",
            text = "退出后将清除本机登录状态，需要重新扫码或短信登录。",
            confirmText = "退出",
            dismissText = "取消",
            onConfirm = {
                showLogout = false
                vm.logout()
            },
            onDismiss = { showLogout = false }
        )
    }

    dialog?.let { type ->
        val title: String
        val text: String
        when (type) {
            "version" -> {
                title = "版本升级"
                text = "当前已经是最新版本"
            }
            "privacy" -> {
                title = "隐私政策"
                text = PRIVACY_TEXT
            }
            "service" -> {
                title = "服务协议"
                text = SERVICE_TEXT
            }
            else -> {
                title = "上传日志"
                text = "日志上传功能暂未开放，问题反馈时请附带机型、网络和出现问题的操作步骤。"
            }
        }
        KanJiaDialog(
            title = title,
            text = text,
            confirmText = "我知道了",
            dismissText = "关闭",
            onConfirm = { dialog = null },
            onDismiss = { dialog = null }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DecodeOption(
    title: String,
    description: String,
    hardware: Boolean,
    onChange: (Boolean) -> Unit
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleButton(
                checked = hardware,
                onCheckedChange = { if (it) onChange(true) },
                content = { Text("硬解") }
            )
            ToggleButton(
                checked = !hardware,
                onCheckedChange = { if (it) onChange(false) },
                content = { Text("软解") }
            )
        }
    }
}
