package com.cn21.kanjia.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.data.DeviceDto
import com.cn21.kanjia.ui.theme.KanJiaTheme
import kotlinx.serialization.json.Json

/**
 * 独立的监控全屏播放页。
 * 单独放在一个 Activity 中：进入后主界面会暂停并释放宫格播放器，避免画中画/声音重复；
 * 该 Activity 允许横竖屏切换，且旋转时复用播放器。
 */
class MonitorPlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val device = deviceFromIntent(intent)
        if (device == null) {
            finish()
            return
        }
        setContent {
            val vm: AppViewModel = viewModel()
            KanJiaTheme {
                FullMonitorScreen(
                    vm = vm,
                    device = device,
                    onExit = { finish() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_CODE = "device_code"
        private const val EXTRA_NAME = "device_name"
        private const val EXTRA_ONLINE = "device_online"
        private const val EXTRA_LEGACY = "device_legacy"
        private const val EXTRA_PTZ = "device_ptz"
        private const val EXTRA_RAW = "device_raw"
        private val json = Json { ignoreUnknownKeys = true }

        fun launch(context: Context, device: Device) {
            val intent = Intent(context, MonitorPlayerActivity::class.java).apply {
                putExtra(EXTRA_CODE, device.code)
                putExtra(EXTRA_NAME, device.name)
                putExtra(EXTRA_ONLINE, device.online)
                putExtra(EXTRA_LEGACY, device.legacy)
                putExtra(EXTRA_PTZ, device.ptz)
                runCatching { json.encodeToString(DeviceDto.serializer(), device.raw) }
                    .getOrNull()
                    ?.let { putExtra(EXTRA_RAW, it) }
            }
            if (context !is android.app.Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        private fun deviceFromIntent(intent: Intent?): Device? {
            if (intent == null) return null
            val code = intent.getStringExtra(EXTRA_CODE) ?: return null
            if (code.isBlank()) return null
            val raw = intent.getStringExtra(EXTRA_RAW)?.let {
                runCatching { json.decodeFromString(DeviceDto.serializer(), it) }.getOrNull()
            } ?: DeviceDto(deviceCode = code)
            return Device(
                code = code,
                name = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() } ?: code,
                online = intent.getBooleanExtra(EXTRA_ONLINE, true),
                legacy = intent.getBooleanExtra(EXTRA_LEGACY, false),
                ptz = intent.getBooleanExtra(EXTRA_PTZ, false),
                raw = raw
            )
        }
    }
}
