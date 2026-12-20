package com.cn21.kanjia.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cn21.kanjia.data.Device

private data class TabSpec(
    val label: String,
    val filledIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val outlinedIcon: androidx.compose.ui.graphics.vector.ImageVector
)

private val TABS = listOf(
    TabSpec("监控", Icons.Filled.Videocam, Icons.Outlined.Videocam),
    TabSpec("回看", Icons.Filled.Cloud, Icons.Outlined.Cloud),
    TabSpec("轮巡", Icons.Filled.Autorenew, Icons.Outlined.Autorenew),
    TabSpec("我的", Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
fun MainScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var lastBackAt by remember { mutableLongStateOf(0L) }
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    val cloudClip = vm.cloudPlayingClip
    val cloudDevice: Device? = cloudClip?.let {
        vm.deviceByCode(vm.cloudDeviceCode) ?: vm.devices.firstOrNull()
    }

    // 全屏播放页可能修改了清晰度，回到主界面时同步到 ViewModel，宫格会用新设置重连
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.syncSettingsFromPrefs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = cloudClip == null) {
        if (tab != 0) {
            tab = 0
        } else {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBackAt <= 2000) {
                activity?.finish()
            } else {
                lastBackAt = now
                Toast.makeText(context, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    TABS.forEachIndexed { index, spec ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = {
                                Icon(
                                    imageVector = if (tab == index) spec.filledIcon else spec.outlinedIcon,
                                    contentDescription = spec.label,
                                    modifier = Modifier.size(24.dp)
                                )
                            },
                            label = { Text(spec.label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (tab) {
                    0 -> MonitorScreen(vm = vm, onFullscreen = { device ->
                        MonitorPlayerActivity.launch(context, device)
                    })
                    1 -> CloudScreen(vm = vm)
                    2 -> PatrolScreen(vm = vm)
                    else -> SettingsScreen(vm = vm)
                }
            }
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
}
