package com.cn21.kanjia.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.data.PtzDirection
import com.cn21.kanjia.player.StreamSurface
import com.cn21.kanjia.ui.components.ErrorView
import com.cn21.kanjia.ui.components.KanJiaCard
import com.cn21.kanjia.ui.components.KanJiaDialog
import com.cn21.kanjia.ui.components.LoadingView
import com.cn21.kanjia.ui.components.PillLabel
import com.cn21.kanjia.ui.components.QualitySwitch
import com.cn21.kanjia.ui.components.SectionTitle

@Composable
fun MonitorScreen(vm: AppViewModel, onFullscreen: (Device) -> Unit) {
    var pickerSlot by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        if (vm.devices.isEmpty() && !vm.devicesLoading) vm.loadDevices()
    }

    when {
        vm.devicesLoading && vm.devices.isEmpty() -> LoadingView("正在加载设备")
        vm.devicesError != null && vm.devices.isEmpty() -> ErrorView(
            message = vm.devicesError ?: "加载失败，刷新一下",
            onRetry = { vm.loadDevices() }
        )
        vm.devices.isEmpty() -> EmptyDevices(onRefresh = { vm.loadDevices() })
        else -> {
            val onlineCount = vm.devices.count { it.online }
            val occupied = vm.slots.count { it.isNotBlank() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("实时监控", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = "在线 $onlineCount / ${vm.devices.size} 台 · 还可添加 ${4 - occupied} 个画面",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    QualitySwitch(quality = vm.quality, onChange = vm::updateQuality)
                    IconButton(onClick = { vm.loadDevices() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                    }
                }

                if (vm.devicesError != null) {
                    Text(
                        text = vm.devicesError ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        // 2x2 四宫格
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (row in 0 until 2) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    for (col in 0 until 2) {
                                        val index = row * 2 + col
                                        val code = vm.slots.getOrNull(index) ?: ""
                                        val device = if (code.isNotBlank()) vm.deviceByCode(code) else null
                                        MonitorTile(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1.05f),
                                            index = index,
                                            device = device,
                                            vm = vm,
                                            onPick = { pickerSlot = index },
                                            onFullscreen = { device?.let(onFullscreen) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionTitle("全部设备", modifier = Modifier.weight(1f))
                            Text(
                                "点击设备进入画面",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(vm.devices, key = { it.code }) { device ->
                        DeviceListRow(device = device, onClick = { onFullscreen(device) })
                    }
                }
            }
        }
    }

    pickerSlot?.let { index ->
        DevicePickerDialog(
            vm = vm,
            title = if (vm.slots.getOrNull(index).isNullOrBlank()) "添加设备" else "更换画面",
            onDismiss = { pickerSlot = null },
            onSelect = { code ->
                vm.setSlot(index, code)
                pickerSlot = null
            }
        )
    }
}

@Composable
private fun DeviceListRow(device: Device, onClick: () -> Unit) {
    KanJiaCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    device.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    device.code,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PillLabel(if (device.online) "在线" else "离线")
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Fullscreen,
                contentDescription = "进入画面",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun EmptyDevices(onRefresh: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.Videocam,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(16.dp))
        Text("暂未绑定设备", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "请先在天翼看家 App 中绑定摄像机",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRefresh) { Text("刷新") }
    }
}

@Composable
private fun MonitorTile(
    index: Int,
    device: Device?,
    vm: AppViewModel,
    onPick: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val code = vm.slots.getOrNull(index) ?: ""
    if (device == null) {
        KanJiaCard(
            onClick = onPick,
            modifier = modifier,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (code.isBlank()) Icons.Filled.Add else Icons.Filled.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (code.isBlank()) "添加设备" else "设备已移除，点击更换",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(Color.Black)
            .clickable(onClick = onFullscreen)
    ) {
        StreamSurface(
            online = device.online,
            playKey = "${device.code}_${vm.quality}",
            hardware = vm.realtimeHardware,
            resolveUrl = { vm.resolveStream(device, vm.quality) },
            modifier = Modifier.fillMaxSize()
        )

        // 顶部信息
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = device.name,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            PillLabel(if (device.online) "在线" else "离线")
        }

        // 底部操作（更换 / 删除）；点击画面本身进入全屏
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalIconButton(
                onClick = onPick,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    Icons.Filled.SwapHoriz,
                    contentDescription = "更换画面",
                    modifier = Modifier.size(20.dp)
                )
            }
            FilledTonalIconButton(
                onClick = { vm.removeSlot(index) },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除画面",
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun DevicePickerDialog(
    vm: AppViewModel,
    title: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            if (vm.devices.isEmpty()) {
                Text("暂无可添加设备", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(vm.devices, key = { it.code }) { device ->
                        KanJiaCard(
                            onClick = { onSelect(device.code) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        device.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        device.code,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                PillLabel(if (device.online) "在线" else "离线")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}

@Composable
fun FullMonitorScreen(
    vm: AppViewModel,
    device: Device,
    onExit: () -> Unit
) {
    var showExitConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = context as? Activity
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 顶栏与控制区默认显示，点画面可隐藏；横屏也必须能隐藏，不能一直盖在画面上。
    var controlsVisible by rememberSaveable { mutableStateOf(true) }

    BackHandler {
        showExitConfirm = true
    }

    DisposableEffect(controlsVisible, isLandscape) {
        val window = activity?.window
        if (window != null) {
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            if (isLandscape || !controlsVisible) {
                insets.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                insets.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { controlsVisible = !controlsVisible }
        ) {
            StreamSurface(
                online = device.online,
                playKey = "full_${device.code}_${vm.quality}",
                hardware = vm.realtimeHardware,
                resolveUrl = { vm.resolveStream(device, vm.quality) },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (controlsVisible) {
            // 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        device.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        device.code,
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                QualitySwitch(quality = vm.quality, onChange = vm::updateQuality)
                Spacer(Modifier.width(6.dp))
                IconButton(onClick = {
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }
                }) {
                    Icon(
                        Icons.Filled.ScreenRotation,
                        contentDescription = if (isLandscape) "切换到竖屏" else "切换到横屏",
                        tint = Color.White
                    )
                }
                IconButton(onClick = { showExitConfirm = true }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "退出",
                        tint = Color.White
                    )
                }
            }

            // PTZ 方向键
            if (device.ptz) {
                PtzPad(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        )
                        .padding(16.dp),
                    onDirection = { vm.sendPtz(device, it) }
                )
            }
        }
    }

    if (showExitConfirm) {
        KanJiaDialog(
            title = "退出监控",
            text = "确定退出当前画面吗？",
            confirmText = "确定",
            dismissText = "取消",
            onConfirm = {
                showExitConfirm = false
                onExit()
            },
            onDismiss = { showExitConfirm = false }
        )
    }
}

@Composable
private fun PtzPad(
    onDirection: (PtzDirection) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = Color.Black.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PtzButton(Icons.Filled.KeyboardArrowUp, "向上") { onDirection(PtzDirection.UP) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PtzButton(Icons.Filled.KeyboardArrowLeft, "向左") { onDirection(PtzDirection.LEFT) }
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("PTZ", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(4.dp))
                PtzButton(Icons.Filled.KeyboardArrowRight, "向右") { onDirection(PtzDirection.RIGHT) }
            }
            PtzButton(Icons.Filled.KeyboardArrowDown, "向下") { onDirection(PtzDirection.DOWN) }
        }
    }
}

@Composable
private fun PtzButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp)
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
    }
}
