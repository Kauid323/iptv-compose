package com.cn21.kanjia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.cn21.kanjia.R
import com.cn21.kanjia.ui.components.KanJiaDialog

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoginScreen(vm: AppViewModel) {
    var mode by remember { mutableStateOf("qr") }
    var showZoom by remember { mutableStateOf(false) }
    var legalDialog by remember { mutableStateOf<String?>(null) }
    var mobile by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }

    LaunchedEffect(mode) {
        if (mode == "qr" && vm.qrImage == null) {
            vm.startQrLogin()
        }
    }

    // 输入满 6 位验证码后自动提交（与原客户端一致）
    LaunchedEffect(smsCode, mobile) {
        if (mode == "sms" && smsCode.length == 6 && mobile.length == 11 && !vm.loginBusy) {
            vm.smsLogin(mobile, smsCode)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))
            Image(
                painter = painterResource(R.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier.size(76.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "天翼看家",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "手机看家 · 实时监控 · 云端回看",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ToggleButton(
                            checked = mode == "qr",
                            onCheckedChange = { if (it) mode = "qr" },
                            modifier = Modifier.weight(1f),
                            content = { Text("扫码登录") }
                        )
                        ToggleButton(
                            checked = mode == "sms",
                            onCheckedChange = { if (it) mode = "sms" },
                            modifier = Modifier.weight(1f),
                            content = { Text("短信登录") }
                        )
                    }
                    Spacer(Modifier.height(22.dp))

                    if (mode == "qr") {
                        QrSection(vm = vm, onZoom = { showZoom = true })
                    } else {
                        SmsSection(
                            vm = vm,
                            mobile = mobile,
                            onMobile = { mobile = it.filter { ch -> ch.isDigit() }.take(11) },
                            smsCode = smsCode,
                            onSmsCode = { smsCode = it.filter { ch -> ch.isDigit() }.take(6) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "实时视频 · 云回看 · 设备轮巡",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "客户端版本 v2.1.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { legalDialog = "privacy" }) { Text("隐私政策") }
                Text(
                    "·",
                    color = MaterialTheme.colorScheme.outline
                )
                TextButton(onClick = { legalDialog = "service" }) { Text("服务协议") }
            }
            Spacer(Modifier.height(16.dp))
        }

        // 登录中遮罩
        if (vm.loginBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator(
                        modifier = Modifier.size(64.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("正在登录…", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    if (showZoom && vm.qrImage != null) {
        Dialog(onDismissRequest = { showZoom = false }) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = Color.White
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        bitmap = vm.qrImage!!,
                        contentDescription = "登录二维码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(300.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("请使用天翼看家 App 扫码登录", color = Color.Black)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { showZoom = false }) { Text("关闭") }
                }
            }
        }
    }

    legalDialog?.let { type ->
        val (title, content) = if (type == "privacy") {
            "隐私政策" to PRIVACY_TEXT
        } else {
            "服务协议" to SERVICE_TEXT
        }
        KanJiaDialog(
            title = title,
            text = content,
            confirmText = "我知道了",
            dismissText = "关闭",
            onConfirm = { legalDialog = null },
            onDismiss = { legalDialog = null }
        )
    }
}

@Composable
private fun QrSection(
    vm: AppViewModel,
    onZoom: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(230.dp)
                .clip(MaterialTheme.shapes.large)
                .background(Color.White)
                .clickable(enabled = vm.qrImage != null) { onZoom() },
            contentAlignment = Alignment.Center
        ) {
            val image = vm.qrImage
            when {
                image != null -> Image(
                    bitmap = image,
                    contentDescription = "登录二维码",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.padding(12.dp).fillMaxSize()
                )
                vm.qrLoading -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                else -> Text(
                    text = vm.loginError ?: "二维码加载失败",
                    color = Color.DarkGray,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = when {
                vm.qrExpired -> "二维码已失效，请刷新"
                vm.loginError != null -> vm.loginError ?: ""
                else -> "请使用天翼看家 App 扫码登录"
            },
            style = MaterialTheme.typography.bodyLarge,
            color = if (vm.qrExpired || vm.loginError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center
        )
        if (vm.qrImage != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "点击二维码可放大",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = { vm.startQrLogin() }) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("刷新二维码")
        }
    }
}

@Composable
private fun SmsSection(
    vm: AppViewModel,
    mobile: String,
    onMobile: (String) -> Unit,
    smsCode: String,
    onSmsCode: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = mobile,
            onValueChange = onMobile,
            label = { Text("手机号") },
            placeholder = { Text("请输入 11 位手机号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = smsCode,
                onValueChange = onSmsCode,
                label = { Text("验证码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = { vm.sendSmsCode(mobile) },
                enabled = vm.smsCountdown == 0 && !vm.loginBusy,
                modifier = Modifier.height(56.dp)
            ) {
                Text(if (vm.smsCountdown > 0) "${vm.smsCountdown}s" else "获取验证码")
            }
        }
        Spacer(Modifier.height(8.dp))
        val message = vm.smsMessage
        if (!message.isNullOrBlank()) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = { vm.smsLogin(mobile, smsCode) },
            enabled = mobile.length == 11 && smsCode.isNotBlank() && !vm.loginBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("登录")
        }
        if (!vm.loginError.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                vm.loginError ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
