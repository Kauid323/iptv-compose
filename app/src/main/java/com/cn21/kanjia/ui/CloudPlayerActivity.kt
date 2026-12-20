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
import com.cn21.kanjia.data.CloudClip
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.data.DeviceDto
import com.cn21.kanjia.ui.theme.KanJiaTheme
import kotlinx.serialization.json.Json

/**
 * 独立的云回看播放页。
 * 单独 Activity 便于全屏/横屏与手动显隐控制栏；横竖屏只由页面上的旋转按钮切换，
 * manifest 中固定为 portrait，不使用 sensor 自动旋转。
 */
class CloudPlayerActivity : ComponentActivity() {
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
        val clip = clipFromIntent(intent)
        if (device == null || clip == null) {
            finish()
            return
        }
        setContent {
            val vm: AppViewModel = viewModel()
            KanJiaTheme {
                CloudPlayerScreen(
                    vm = vm,
                    device = device,
                    clip = clip,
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

        private const val EXTRA_CLIP_ID = "clip_id"
        private const val EXTRA_CLIP_NAME = "clip_name"
        private const val EXTRA_CLIP_DATE = "clip_date"
        private const val EXTRA_CLIP_START = "clip_start"
        private const val EXTRA_CLIP_END = "clip_end"
        private const val EXTRA_CLIP_HX = "clip_hx"
        private const val EXTRA_CLIP_HX_URL = "clip_hx_url"

        private val json = Json { ignoreUnknownKeys = true }

        fun launch(context: Context, device: Device, clip: CloudClip) {
            val intent = Intent(context, CloudPlayerActivity::class.java).apply {
                putExtra(EXTRA_CODE, device.code)
                putExtra(EXTRA_NAME, device.name)
                putExtra(EXTRA_ONLINE, device.online)
                putExtra(EXTRA_LEGACY, device.legacy)
                putExtra(EXTRA_PTZ, device.ptz)
                runCatching { json.encodeToString(DeviceDto.serializer(), device.raw) }
                    .getOrNull()
                    ?.let { putExtra(EXTRA_RAW, it) }

                putExtra(EXTRA_CLIP_ID, clip.id)
                putExtra(EXTRA_CLIP_NAME, clip.name)
                putExtra(EXTRA_CLIP_DATE, clip.date)
                putExtra(EXTRA_CLIP_START, clip.startTime)
                putExtra(EXTRA_CLIP_END, clip.endTime)
                putExtra(EXTRA_CLIP_HX, clip.hx)
                clip.hxDirectUrl?.let { putExtra(EXTRA_CLIP_HX_URL, it) }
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

        private fun clipFromIntent(intent: Intent?): CloudClip? {
            if (intent == null) return null
            val id = intent.getStringExtra(EXTRA_CLIP_ID) ?: return null
            return CloudClip(
                id = id,
                name = intent.getStringExtra(EXTRA_CLIP_NAME) ?: "",
                date = intent.getStringExtra(EXTRA_CLIP_DATE) ?: "",
                startTime = intent.getStringExtra(EXTRA_CLIP_START) ?: "",
                endTime = intent.getStringExtra(EXTRA_CLIP_END) ?: "",
                hx = intent.getBooleanExtra(EXTRA_CLIP_HX, false),
                hxDirectUrl = intent.getStringExtra(EXTRA_CLIP_HX_URL)
            )
        }
    }
}
