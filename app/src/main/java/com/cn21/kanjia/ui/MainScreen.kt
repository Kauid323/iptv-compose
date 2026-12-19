package com.cn21.kanjia.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cn21.kanjia.data.Device

@Composable
fun MainScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var fullDeviceCode by rememberSaveable { mutableStateOf<String?>(null) }
    var lastBackAt by remember { mutableLongStateOf(0L) }
    val context = LocalContext.current
    val activity = context as? Activity
    val firstFocus = remember { FocusRequester() }

    val fullDevice: Device? = fullDeviceCode?.let { vm.deviceByCode(it) }
    val cloudClip = vm.cloudPlayingClip
    val cloudDevice: Device? = cloudClip?.let {
        vm.deviceByCode(vm.cloudDeviceCode) ?: vm.devices.firstOrNull()
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    LaunchedEffect(fullDeviceCode, vm.devices) {
        if (fullDeviceCode != null && vm.devices.isNotEmpty() && fullDevice == null) {
            fullDeviceCode = null
        }
    }

    BackHandler(enabled = fullDevice == null && cloudClip == null) {
        if (tab != 0) {
            tab = 0
        } else {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBackAt <= 2000) {
                activity?.finish()
            } else {
                lastBackAt = now
                Toast.makeText(context, "再次点击返回键退出", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        NavigationRail(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            NavigationRailItem(
                selected = tab == 0,
                onClick = { tab = 0 },
                icon = { Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text("实时监控") },
                modifier = Modifier.focusRequester(firstFocus)
            )
            NavigationRailItem(
                selected = tab == 1,
                onClick = { tab = 1 },
                icon = { Icon(Icons.Filled.Cloud, contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text("云回看") }
            )
            NavigationRailItem(
                selected = tab == 2,
                onClick = { tab = 2 },
                icon = { Icon(Icons.Filled.Autorenew, contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text("设备轮巡") }
            )
            NavigationRailItem(
                selected = tab == 3,
                onClick = { tab = 3 },
                icon = { Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(24.dp)) },
                label = { Text("设置") }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            when (tab) {
                0 -> MonitorScreen(vm = vm, onFullscreen = { device -> fullDeviceCode = device.code })
                1 -> CloudScreen(vm = vm)
                2 -> PatrolScreen(vm = vm)
                else -> SettingsScreen(vm = vm)
            }
        }
    }

    if (fullDevice != null) {
        FullMonitorScreen(
            vm = vm,
            device = fullDevice,
            onExit = { fullDeviceCode = null }
        )
    }

    if (cloudClip != null && cloudDevice != null) {
        CloudPlayerOverlay(
            vm = vm,
            device = cloudDevice,
            clip = cloudClip,
            onClose = { vm.clearCloudPlayback() }
        )
    }
}
