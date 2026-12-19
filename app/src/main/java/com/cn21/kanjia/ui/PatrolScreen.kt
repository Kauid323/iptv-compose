package com.cn21.kanjia.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.player.StreamSurface
import com.cn21.kanjia.ui.components.KanJiaCard
import com.cn21.kanjia.ui.components.KanJiaDialog
import com.cn21.kanjia.ui.components.PillLabel

private val INTERVAL_OPTIONS = listOf(30, 60, 120, 300)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatrolScreen(vm: AppViewModel) {
    var running by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    if (running) {
        PatrolRunning(vm = vm, onStop = { running = false })
        return
    }

    if (vm.devices.isEmpty()) {
        EmptyDevices(onRefresh = { vm.loadDevices() })
        return
    }

    val selected = vm.patrolDevices.toSet()
    LaunchedEffect(vm.devices) {
        val valid = vm.devices.map { it.code }.toSet()
        val filtered = vm.patrolDevices.filter { it in valid }
        if (filtered.size != vm.patrolDevices.size) vm.updatePatrolDevices(filtered)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设备轮巡", style = MaterialTheme.typography.headlineMedium)
        Text(
            "最少添加5个设备，最多支持添加100个设备；每页显示4路画面",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "轮巡间隔",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                "已选 ${selected.size} 台",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            INTERVAL_OPTIONS.forEach { seconds ->
                FilterChip(
                    selected = vm.patrolInterval == seconds,
                    onClick = { vm.updatePatrolInterval(seconds) },
                    label = { Text("${seconds}秒", maxLines = 1) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("添加轮巡设备", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (selected.size < 5) "还需添加${5 - selected.size}台设备" else "点击设备可取消选择",
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected.size < 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)
        ) {
            items(vm.devices, key = { it.code }) { device ->
                val checked = device.code in selected
                KanJiaCard(
                    onClick = {
                        val next = selected.toMutableList()
                        if (checked) next.remove(device.code) else if (next.size < 100) next.add(device.code)
                        vm.updatePatrolDevices(vm.devices.mapNotNull { d -> d.code.takeIf { it in next } })
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp,
                        vertical = 12.dp
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (checked) "已选择" else "未选择",
                            tint = if (checked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(14.dp))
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

        Button(
            onClick = { running = true },
            enabled = selected.size >= 5,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("开始轮巡")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "每${vm.patrolInterval}秒切换一组画面",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { showGuide = true }) { Text("轮巡操作指引") }
        }
    }

    if (showGuide) {
        KanJiaDialog(
            title = "轮巡操作指引",
            text = "1. 至少选择 5 台摄像机，最多 100 台。\n\n" +
                "2. 选择轮巡间隔（30 秒起），每页显示 4 路画面。\n\n" +
                "3. 开始轮巡后会按间隔自动切换画面；按返回键可停止轮巡。",
            confirmText = "我知道了",
            dismissText = "关闭",
            onConfirm = { showGuide = false },
            onDismiss = { showGuide = false }
        )
    }
}

@Composable
private fun PatrolRunning(vm: AppViewModel, onStop: () -> Unit) {
    var showStopConfirm by remember { mutableStateOf(false) }
    val devices = remember(vm.patrolDevices, vm.devices) {
        vm.devices.filter { it.code in vm.patrolDevices }
    }
    val pages = remember(devices) { devices.chunked(4) }
    var pageIndex by remember { mutableIntStateOf(0) }

    BackHandler { showStopConfirm = true }

    LaunchedEffect(pages.size, vm.patrolInterval) {
        if (pages.size <= 1) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(vm.patrolInterval * 1000L)
            pageIndex = (pageIndex + 1) % pages.size
        }
    }

    LaunchedEffect(pages.size) {
        if (pages.isEmpty()) onStop()
    }
    if (pages.isEmpty()) return

    val page = pages[pageIndex.coerceIn(0, pages.lastIndex)]
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            for (row in 0 until 2) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    for (col in 0 until 2) {
                        val device = page.getOrNull(row * 2 + col)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(MaterialTheme.shapes.large)
                                .background(Color.Black)
                        ) {
                            if (device != null) {
                                StreamSurface(
                                    online = device.online,
                                    playKey = "patrol_${device.code}_${vm.quality}",
                                    hardware = vm.realtimeHardware,
                                    resolveUrl = { vm.resolveStream(device, vm.quality) },
                                    quality = vm.quality,
                                    onCodecFallback = { failed -> vm.fallbackQualityForCodec(device.code, failed) },
                                    modifier = Modifier.fillMaxSize()
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        device.name,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PillLabel(if (device.online) "在线" else "离线")
                                }
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("暂无设备画面", color = Color.White.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "轮巡中  ·  ${pageIndex + 1}/${pages.size} 组  ·  每${vm.patrolInterval}秒",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = { showStopConfirm = true }) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("停止轮巡")
            }
        }
    }

    if (showStopConfirm) {
        KanJiaDialog(
            title = "结束轮巡",
            text = "确定要停止设备轮巡吗？",
            confirmText = "停止",
            dismissText = "继续轮巡",
            onConfirm = {
                showStopConfirm = false
                onStop()
            },
            onDismiss = { showStopConfirm = false }
        )
    }
}
