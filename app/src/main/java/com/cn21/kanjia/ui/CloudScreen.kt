package com.cn21.kanjia.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cn21.kanjia.data.CloudClip
import com.cn21.kanjia.ui.components.ErrorView
import com.cn21.kanjia.ui.components.KanJiaCard
import com.cn21.kanjia.ui.components.LoadingView
import com.cn21.kanjia.ui.components.PillLabel

private fun clipKey(clip: CloudClip): String = clip.id + clip.startTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudScreen(vm: AppViewModel) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (vm.cloudDeviceCode.isBlank() && vm.devices.isNotEmpty()) {
            vm.setCloudDevice(vm.devices.first().code)
        } else {
            vm.loadCloudFiles()
        }
    }

    if (vm.devices.isEmpty()) {
        EmptyDevices(onRefresh = { vm.loadDevices() })
        return
    }

    val device = vm.deviceByCode(vm.cloudDeviceCode) ?: vm.devices.first()
    val dates = remember { AppViewModel.recentDays(14) }

    var selectionMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    val legacyPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingDownload
        pendingDownload = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(context, "未授予存储权限，无法保存到下载目录", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(vm.cloudDeviceCode, vm.cloudDate) {
        selectionMode = false
        selected = emptySet()
    }
    LaunchedEffect(vm.cloudClips) {
        val keys = vm.cloudClips.map { clipKey(it) }.toSet()
        selected = selected.filter { it in keys }.toSet()
    }

    fun runDownload(clips: List<CloudClip>) {
        if (clips.isEmpty()) return
        val action = { vm.downloadCloudClips(device, clips) }
        if (legacyPermission && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = action
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    val batch = vm.cloudBatchDownload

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
                Text("云回看", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "查看或下载云端录像",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectionMode) {
                TextButton(
                    onClick = {
                        selectionMode = false
                        selected = emptySet()
                    },
                    enabled = batch == null
                ) { Text("取消") }
            } else {
                FilledTonalButton(
                    onClick = { selectionMode = true },
                    enabled = batch == null
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("多选")
                }
            }
            Spacer(Modifier.width(6.dp))
            FilledTonalButton(onClick = { vm.loadCloudFiles() }) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("刷新")
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("设备", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(40.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.devices, key = { it.code }) { item ->
                    FilterChip(
                        selected = item.code == device.code,
                        onClick = { vm.setCloudDevice(item.code) },
                        label = { Text(item.name, maxLines = 1) }
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("日期", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(40.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(dates, key = { it }) { date ->
                    FilterChip(
                        selected = date == vm.cloudDate,
                        onClick = { vm.updateCloudDate(date) },
                        label = {
                            Text(
                                when (date) {
                                    dates.first() -> "今天"
                                    else -> AppViewModel.formatDate(date)
                                }
                            )
                        }
                    )
                }
            }
        }

        if (selectionMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (batch != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "下载中 ${batch.done}/${batch.total}",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Text(
                            batch.currentName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("已选 ${selected.size} 项", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.width(4.dp))
                            TextButton(
                                onClick = { selected = vm.cloudClips.map { clipKey(it) }.toSet() },
                                enabled = vm.cloudClips.isNotEmpty()
                            ) { Text("全选") }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        runDownload(vm.cloudClips.filter { clipKey(it) in selected })
                    },
                    enabled = selected.isNotEmpty() && batch == null
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("下载")
                }
            }
        }

        when {
            vm.cloudLoading -> LoadingView("正在加载录像")
            vm.cloudError != null -> ErrorView(
                message = vm.cloudError ?: "加载失败，刷新一下",
                onRetry = { vm.loadCloudFiles() }
            )
            vm.cloudClips.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Filled.Cloud,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(12.dp))
                Text("暂无历史回看", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    "暂无录像上传到云端或未购买云端录像服务",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(vm.cloudClips, key = { it.id + it.startTime }) { item ->
                    val key = clipKey(item)
                    CloudClipRow(
                        clip = item,
                        selectionMode = selectionMode,
                        selected = key in selected,
                        onClick = {
                            if (selectionMode) {
                                selected = if (key in selected) selected - key else selected + key
                            } else {
                                CloudPlayerActivity.launch(context, device, item)
                            }
                        },
                        onLongClick = {
                            if (!selectionMode) {
                                selectionMode = true
                                selected = setOf(key)
                            } else {
                                selected = if (key in selected) selected - key else selected + key
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudClipRow(
    clip: CloudClip,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    KanJiaCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${AppViewModel.formatTime(clip.startTime)} - ${AppViewModel.formatTime(clip.endTime)}",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = clip.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PillLabel(if (clip.hx) "云端" else "录像")
        }
    }
}
