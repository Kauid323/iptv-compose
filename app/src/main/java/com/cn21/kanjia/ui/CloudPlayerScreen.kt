package com.cn21.kanjia.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.cn21.kanjia.data.CloudClip
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.player.CloudVideoPlayer
import com.cn21.kanjia.player.VideoController
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 云回看独立播放页：进度条、播放/暂停、手动横竖屏按钮、点按隐藏顶栏/控制栏。
 * 横屏只能通过右上角的旋转按钮触发，不随传感器自动旋转。
 */
@Composable
fun CloudPlayerScreen(
    vm: AppViewModel,
    device: Device,
    clip: CloudClip,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val controller = remember { VideoController() }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragMs by remember { mutableFloatStateOf(0f) }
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

    LaunchedEffect(Unit) {
        vm.playCloudClip(device, clip)
    }

    // 横屏时始终沉浸；竖屏时跟随控制栏显隐。这样顶栏/进度条隐藏后整屏只剩画面。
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

    LaunchedEffect(controlsVisible, controller.isPlaying, interaction) {
        if (controlsVisible && controller.isPlaying) {
            delay(3500)
            controlsVisible = false
        }
    }

    LaunchedEffect(controller.error, vm.cloudPlaybackError) {
        if (controller.error != null || vm.cloudPlaybackError != null) controlsVisible = true
    }

    val playback = vm.cloudPlayback?.takeIf {
        vm.cloudPlayingClip?.id == clip.id && !vm.cloudPlaybackLoading
    }
    val playbackReady = playback != null
    val duration = controller.durationMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (playback != null) {
            CloudVideoPlayer(
                url = playback.url,
                privateKey = playback.privateKey,
                hardware = vm.cloudHardware,
                controller = controller,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 点按画面显示/隐藏顶栏与进度条
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    controlsVisible = !controlsVisible
                    interaction++
                }
        )

        // 状态覆盖层（取地址、缓存解密、播放错误）
        when {
            vm.cloudPlaybackLoading -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text("正在获取回看地址", color = Color.White)
            }
            vm.cloudPlaybackError != null -> Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = vm.cloudPlaybackError ?: "获取回看地址失败",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        interaction++
                        vm.playCloudClip(device, clip)
                    }) { Text("重试") }
                    TextButton(onClick = onExit) { Text("返回") }
                }
            }
            playback != null -> {
                val error = controller.error
                if (error != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = error,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (controller.canRetry) {
                                Button(onClick = {
                                    interaction++
                                    controller.retry()
                                }) { Text("重新连接") }
                            }
                            val fallback = controller.fallbackLabel
                            if (fallback != null) {
                                TextButton(onClick = {
                                    interaction++
                                    controller.useFallback()
                                }) { Text(fallback) }
                            }
                        }
                    }
                } else if (controller.loading) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("正在加载录像", color = Color.White)
                    }
                }
            }
        }

        if (controlsVisible) {
            // 顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    interaction++
                    onExit()
                }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = clip.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${device.name} · ${AppViewModel.formatTime(clip.startTime)} - ${AppViewModel.formatTime(clip.endTime)}",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val downloadingThis = vm.cloudDownloadingClipId == clip.id
                IconButton(
                    onClick = {
                        interaction++
                        val action = { vm.downloadCloudClip(device, clip) }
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
                    },
                    enabled = vm.cloudDownloadingClipId == null
                ) {
                    if (downloadingThis) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = "下载录像",
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = {
                    interaction++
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
            }

            // 底部播放控制栏
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            interaction++
                            controller.togglePlayPause()
                        },
                        enabled = playbackReady && controller.error == null
                    ) {
                        Icon(
                            if (controller.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (controller.isPlaying) "暂停" else "播放",
                            tint = Color.White
                        )
                    }
                    val safeDuration = duration.coerceAtLeast(1L)
                    val current = if (dragging) dragMs else controller.positionMs.toFloat()
                    val sliderValue = current.coerceIn(0f, safeDuration.toFloat())
                    Text(
                        text = formatPlaybackMs(if (dragging) dragMs.toLong() else controller.positionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = sliderValue,
                        onValueChange = { value ->
                            dragging = true
                            dragMs = value
                            interaction++
                        },
                        onValueChangeFinished = {
                            controller.seekTo(dragMs.toLong())
                            dragging = false
                            interaction++
                        },
                        enabled = duration > 0 && controller.error == null,
                        valueRange = 0f..safeDuration.toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )
                    Text(
                        text = formatPlaybackMs(duration),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

private fun formatPlaybackMs(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
