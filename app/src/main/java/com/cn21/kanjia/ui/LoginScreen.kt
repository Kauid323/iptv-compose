package com.cn21.kanjia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
    val qrFocus = remember { FocusRequester() }

    LaunchedEffect(mode) {
        if (mode == "qr" && vm.qrImage == null) {
            vm.startQrLogin()
        }
    }

    LaunchedEffect(vm.qrImage) {
        if (vm.qrImage != null) {
            withFrameNanos { }
            runCatching { qrFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // 左侧品牌区
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.app_icon),
                    contentDescription = null,
                    modifier = Modifier.size(112.dp)
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "天翼看家",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "看家护院 · 实时监控 · 云端回看",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(28.dp))
                FeatureLine("实时视频", "多画面监控，随时掌握家中动态")
                FeatureLine("云回看", "按日期查找录像，不错过重要时刻")
                FeatureLine("设备轮巡", "多台摄像机自动轮播，一台电视全掌握")
                Spacer(Modifier.height(32.dp))
                Text(
                    text = "客户端版本 v2.0.0",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            // 右侧登录卡片
            Surface(
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToggleButton(
                            checked = mode == "qr",
                            onCheckedChange = { if (it) mode = "qr" },
                            content = { Text("扫码登录") }
                        )
                        ToggleButton(
                            checked = mode == "sms",
                            onCheckedChange = { if (it) mode = "sms" },
                            content = { Text("短信登录") }
                        )
                    }
                    Spacer(Modifier.height(24.dp))

                    if (mode == "qr") {
                        QrSection(
                            vm = vm,
                            qrFocus = qrFocus,
                            onZoom = { showZoom = true }
                        )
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

        // 底部法律入口
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { legalDialog = "privacy" }) { Text("隐私政策") }
                TextButton(onClick = { legalDialog = "service" }) { Text("服务协议") }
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
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        bitmap = vm.qrImage!!,
                        contentDescription = "登录二维码",
                        modifier = Modifier.size(420.dp)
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
private fun FeatureLine(title: String, subtitle: String) {
    Row(
        modifier = Modifier.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun QrSection(
    vm: AppViewModel,
    qrFocus: FocusRequester,
    onZoom: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .clip(MaterialTheme.shapes.large)
                .background(Color.White)
                .focusRequester(qrFocus)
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
        Spacer(Modifier.height(16.dp))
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
        Spacer(Modifier.height(4.dp))
        Text(
            text = "按“确认键”放大二维码",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(20.dp))
        FilledTonalButton(onClick = { vm.startQrLogin() }) {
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
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { vm.sendSmsCode(mobile) },
                enabled = vm.smsCountdown == 0,
                modifier = Modifier.padding(top = 6.dp)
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
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { vm.smsLogin(mobile, smsCode) },
            enabled = mobile.length == 11 && smsCode.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("登录")
        }
        if (!vm.loginError.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                vm.loginError ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }
    }
}
