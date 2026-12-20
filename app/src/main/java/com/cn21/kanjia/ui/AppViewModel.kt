package com.cn21.kanjia.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cn21.kanjia.KanJiaApplication
import com.cn21.kanjia.data.ApiException
import com.cn21.kanjia.data.CloudClip
import com.cn21.kanjia.data.CloudDownloads
import com.cn21.kanjia.data.CloudPlayback
import com.cn21.kanjia.data.Device
import com.cn21.kanjia.data.PtzDirection
import com.cn21.kanjia.data.QrPollResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 多选云回看批量下载进度。 */
data class CloudBatchDownload(val done: Int, val total: Int, val currentName: String)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as KanJiaApplication).container
    val prefs = container.prefs
    private val api = container.api
    private val repository = container.repository

    // 登录态
    var token by mutableStateOf(prefs.token)
        private set
    var authenticated by mutableStateOf(prefs.token.isNotBlank())
        private set
    var loginBusy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
    var qrImage by mutableStateOf<ImageBitmap?>(null)
        private set
    var qrLoading by mutableStateOf(false)
        private set
    var qrExpired by mutableStateOf(false)
        private set
    var smsSent by mutableStateOf(false)
        private set
    var smsCountdown by mutableIntStateOf(0)
        private set
    var smsMessage by mutableStateOf<String?>(null)
    var accountName by mutableStateOf(prefs.mobile)
        private set

    // 设备
    var devices by mutableStateOf<List<Device>>(emptyList())
        private set
    var devicesLoading by mutableStateOf(false)
        private set
    var devicesError by mutableStateOf<String?>(null)
    var slots by mutableStateOf(prefs.slots)
        private set
    var quality by mutableStateOf(prefs.quality)
        private set
    var realtimeHardware by mutableStateOf(prefs.realtimeHardware)
        private set
    var cloudHardware by mutableStateOf(prefs.cloudHardware)
        private set
    var patrolDevices by mutableStateOf(prefs.patrolDevices)
        private set
    var patrolInterval by mutableIntStateOf(prefs.patrolInterval)
        private set

    // 云回看
    var cloudDeviceCode by mutableStateOf(prefs.cloudDevice)
        private set
    var cloudDate by mutableStateOf(prefs.cloudDate.ifBlank { today() })
        private set
    var cloudClips by mutableStateOf<List<CloudClip>>(emptyList())
    var cloudLoading by mutableStateOf(false)
        private set
    var cloudError by mutableStateOf<String?>(null)
    var cloudPlayback by mutableStateOf<CloudPlayback?>(null)
        private set
    var cloudPlayingClip by mutableStateOf<CloudClip?>(null)
        private set
    var cloudPlaybackLoading by mutableStateOf(false)
        private set
    var cloudPlaybackError by mutableStateOf<String?>(null)
    /** 正在下载的云回看 clip id；null 表示当前没有下载任务。 */
    var cloudDownloadingClipId by mutableStateOf<String?>(null)
        private set
    /** 多选批量下载进度；null 表示没有批量下载任务。 */
    var cloudBatchDownload by mutableStateOf<CloudBatchDownload?>(null)
        private set

    private var qrJob: Job? = null
    private var countdownJob: Job? = null
    private var cloudJob: Job? = null

    init {
        if (authenticated) loadDevices()
    }

    // ------------------------------------------------------------------
    // 登录
    // ------------------------------------------------------------------

    fun startQrLogin() {
        qrJob?.cancel()
        loginError = null
        qrImage = null
        qrExpired = false
        qrLoading = true
        qrJob = viewModelScope.launch {
            try {
                val dto = api.getQrCode()
                qrLoading = false
                val base64 = dto.qrCodeImage?.substringAfter("base64,")
                if (base64.isNullOrBlank()) {
                    loginError = dto.msg?.takeIf { it.isNotBlank() } ?: "获取二维码失败"
                    return@launch
                }
                val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
                qrImage = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                val uuid = dto.uuid
                val encry = dto.encryuuid
                if (uuid.isNullOrBlank() || encry.isNullOrBlank()) return@launch
                while (isActive) {
                    delay(2000)
                    when (val result = api.pollQrLogin(uuid, encry)) {
                        is QrPollResult.Success -> {
                            finishLogin(result.token)
                            return@launch
                        }
                        QrPollResult.Expired -> {
                            qrExpired = true
                            loginError = "二维码已失效，请刷新"
                            return@launch
                        }
                        QrPollResult.Waiting -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                qrLoading = false
                loginError = e.message ?: "网络异常，请重试"
            }
        }
    }

    fun sendSmsCode(mobile: String) {
        if (mobile.length != 11 || !mobile.all { it.isDigit() }) {
            smsMessage = "请输入正确的手机号"
            return
        }
        viewModelScope.launch {
            smsMessage = "发送中…"
            try {
                val res = api.sendLoginCode(mobile)
                val ok = (res.result ?: res.code) == 0
                if (ok) {
                    smsSent = true
                    smsMessage = "验证码已发送"
                    startCountdown()
                } else {
                    val code = res.result ?: res.code
                    val msg = res.msg?.takeIf { it.isNotBlank() } ?: "发送失败，请稍后重试"
                    smsMessage = if (code != null) "$msg（$code）" else msg
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                smsMessage = e.message ?: "发送失败"
            }
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            smsCountdown = 60
            while (smsCountdown > 0) {
                delay(1000)
                smsCountdown--
            }
        }
    }

    fun smsLogin(mobile: String, code: String) {
        if (mobile.length != 11) {
            smsMessage = "请输入正确的手机号"
            return
        }
        if (code.isBlank()) {
            smsMessage = "请输入验证码"
            return
        }
        if (loginBusy) {
            smsMessage = "正在登录，请稍候…"
            return
        }
        loginBusy = true
        loginError = null
        smsMessage = null
        viewModelScope.launch {
            try {
                val res = api.smsLoginSubmit(mobile, code)
                val newToken = res.data?.accessToken ?: res.accessToken
                if (res.result == 0 && !newToken.isNullOrBlank()) {
                    finishLogin(
                        newToken,
                        res.data?.mobile?.takeIf { it.isNotBlank() } ?: mobile
                    )
                } else {
                    loginError = loginErrorMessage(res.result, res.msg)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "登录失败，请检查网络后重试"
            } finally {
                loginBusy = false
            }
        }
    }

    private fun loginErrorMessage(code: Int, msg: String?): String {
        val text = msg?.takeIf { it.isNotBlank() }
        return when {
            // 50051：服务端校验短信验证码失败（错误、过期或已使用）
            code == 50051 -> "验证码不正确或已过期，请重新获取（50051）"
            text != null && text != "提交登录验证码失败" -> "$text（$code）"
            text != null -> "$text（$code），请重新获取验证码后再试"
            else -> "登录失败（$code），请稍后重试"
        }
    }

    /**
     * 服务端已返回 accessToken 即视为登录成功。
     * 用户资料 (getUserInfo) 只做后台补全，失败不影响登录。
     */
    private suspend fun finishLogin(newToken: String, mobileHint: String? = null) {
        loginBusy = true
        loginError = null
        try {
            val display = mobileHint?.takeIf { it.isNotBlank() }
                ?: prefs.mobile.takeIf { it.isNotBlank() }
                ?: "已登录"
            qrJob?.cancel()
            token = newToken
            prefs.token = newToken
            prefs.mobile = display
            prefs.hadLogin = true
            accountName = display
            authenticated = true
            loginError = null
            smsMessage = null
            loadDevices()
            // 后台补全手机号等信息，失败不提示
            viewModelScope.launch {
                val name = try {
                    api.getUserInfo(newToken)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (!name.isNullOrBlank() && token == newToken) {
                    prefs.mobile = name
                    accountName = name
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loginError = e.message ?: "登录失败，请重试"
        } finally {
            loginBusy = false
        }
    }

    // ------------------------------------------------------------------
    // 设备
    // ------------------------------------------------------------------

    fun loadDevices() {
        if (token.isBlank()) return
        devicesLoading = true
        devicesError = null
        viewModelScope.launch {
            try {
                var list = repository.loadDevices(token)
                list = repository.refreshStatuses(token, list)
                devices = list
                devicesError = null
                autoFillSlots(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                devicesError = e.message ?: "加载失败，刷新一下"
            } catch (e: Exception) {
                devicesError = e.message ?: "加载失败，刷新一下"
            } finally {
                devicesLoading = false
            }
        }
    }

    private fun autoFillSlots(list: List<Device>) {
        var current = slots.toMutableList()
        if (current.none { it.isNotBlank() }) {
            list.take(4).forEachIndexed { index, device -> current[index] = device.code }
        } else {
            // 移除已经不存在的设备
            val codes = list.map { it.code }.toSet()
            current = current.map { if (it.isNotBlank() && it !in codes) "" else it }.toMutableList()
        }
        val newList = current.take(4)
        slots = newList
        prefs.slots = newList
    }

    fun setSlot(index: Int, deviceCode: String) {
        val current = slots.toMutableList()
        if (deviceCode.isNotBlank()) {
            for (i in current.indices) if (i != index && current[i] == deviceCode) current[i] = ""
        }
        current[index] = deviceCode
        slots = current
        prefs.slots = current
    }

    fun removeSlot(index: Int) = setSlot(index, "")

    fun updateQuality(value: String) {
        quality = value
        prefs.quality = value
    }

    /** 从本地设置同步（独立全屏播放页修改清晰度后返回时使用）。 */
    fun syncSettingsFromPrefs() {
        quality = prefs.quality
        realtimeHardware = prefs.realtimeHardware
        cloudHardware = prefs.cloudHardware
    }

    fun updateRealtimeHardware(value: Boolean) {
        realtimeHardware = value
        prefs.realtimeHardware = value
    }

    fun updateCloudHardware(value: Boolean) {
        cloudHardware = value
        prefs.cloudHardware = value
    }

    fun updatePatrolDevices(codes: List<String>) {
        val limit = 100
        patrolDevices = codes.take(limit)
        prefs.patrolDevices = patrolDevices
    }

    fun updatePatrolInterval(seconds: Int) {
        val safe = seconds.coerceAtLeast(30)
        patrolInterval = safe
        prefs.patrolInterval = safe
    }

    fun deviceByCode(code: String): Device? = devices.firstOrNull { it.code == code }

    suspend fun resolveStream(device: Device, quality: String): String =
        repository.resolveStream(token, device, quality)

    fun sendPtz(device: Device, direction: PtzDirection) {
        viewModelScope.launch {
            runCatching { repository.sendPtz(token, device, direction) }
        }
    }

    // ------------------------------------------------------------------
    // 云回看
    // ------------------------------------------------------------------

    fun setCloudDevice(code: String) {
        cloudDeviceCode = code
        prefs.cloudDevice = code
        loadCloudFiles()
    }

    fun updateCloudDate(date: String) {
        cloudDate = date
        prefs.cloudDate = date
        loadCloudFiles()
    }

    fun loadCloudFiles() {
        val device = deviceByCode(cloudDeviceCode) ?: devices.firstOrNull()
        if (device == null) {
            cloudClips = emptyList()
            cloudError = "暂未绑定设备"
            return
        }
        if (cloudDeviceCode != device.code) {
            cloudDeviceCode = device.code
            prefs.cloudDevice = device.code
        }
        cloudJob?.cancel()
        cloudLoading = true
        cloudError = null
        cloudJob = viewModelScope.launch {
            try {
                val clips = api.getCloudFiles(token, device, cloudDate)
                cloudClips = clips.sortedByDescending { it.startTime }
                cloudError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cloudClips = emptyList()
                cloudError = e.message ?: "加载失败，刷新一下"
            } finally {
                cloudLoading = false
            }
        }
    }

    fun playCloudClip(device: Device, clip: CloudClip) {
        cloudPlaybackLoading = true
        cloudPlaybackError = null
        cloudPlayingClip = clip
        cloudPlayback = null
        viewModelScope.launch {
            try {
                val playback = api.getCloudPlayback(token, device, clip)
                cloudPlayback = playback
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cloudPlaybackError = e.message ?: "获取回看地址失败"
            } finally {
                cloudPlaybackLoading = false
            }
        }
    }

    fun clearCloudPlayback() {
        cloudPlayback = null
        cloudPlaybackError = null
        cloudPlaybackLoading = false
        cloudPlayingClip = null
    }

    /** 下载当前云回看录像到系统「下载/KanJia」目录；任务在 ViewModel 中执行，关闭播放页也会继续。 */
    fun downloadCloudClip(device: Device, clip: CloudClip) {
        if (cloudDownloadingClipId != null) return
        cloudDownloadingClipId = clip.id
        val app = getApplication<Application>()
        container.downloadScope.launch {
            try {
                val playback = cloudPlayback?.takeIf { cloudPlayingClip?.id == clip.id }
                    ?: api.getCloudPlayback(token, device, clip)
                val savedName = withContext(Dispatchers.IO) {
                    CloudDownloads.save(app, clip, playback)
                }
                Toast.makeText(app, "已保存到 下载/KanJia/$savedName", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(app, "下载失败：${e.message ?: "未知错误"}", Toast.LENGTH_LONG).show()
            } finally {
                cloudDownloadingClipId = null
            }
        }
    }

    /** 按顺序下载多条云回看录像到系统「下载/KanJia」目录，单条失败不影响其余。 */
    fun downloadCloudClips(device: Device, clips: List<CloudClip>) {
        if (clips.isEmpty() || cloudBatchDownload != null) return
        val app = getApplication<Application>()
        cloudBatchDownload = CloudBatchDownload(0, clips.size, clips.first().name)
        container.downloadScope.launch {
            var success = 0
            var firstError: String? = null
            try {
                for ((index, clip) in clips.withIndex()) {
                    cloudBatchDownload = CloudBatchDownload(index, clips.size, clip.name)
                    try {
                        val playback = cloudPlayback?.takeIf { cloudPlayingClip?.id == clip.id }
                            ?: api.getCloudPlayback(token, device, clip)
                        withContext(Dispatchers.IO) {
                            CloudDownloads.save(app, clip, playback)
                        }
                        success++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e.message ?: "未知错误"
                    }
                    cloudBatchDownload = CloudBatchDownload(index + 1, clips.size, clip.name)
                }
                val failed = clips.size - success
                val message = if (failed == 0) {
                    "已下载 $success 个录像到 下载/KanJia"
                } else {
                    "已下载 $success/${clips.size} 个，失败 $failed 个：${firstError ?: "未知错误"}"
                }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                cloudBatchDownload = null
            }
        }
    }

    // ------------------------------------------------------------------
    // 退出
    // ------------------------------------------------------------------

    fun logout() {
        qrJob?.cancel()
        cloudJob?.cancel()
        countdownJob?.cancel()
        prefs.clearLogin()
        token = ""
        authenticated = false
        devices = emptyList()
        devicesError = null
        devicesLoading = false
        slots = prefs.slots
        cloudClips = emptyList()
        cloudDeviceCode = ""
        clearCloudPlayback()
        loginError = null
        qrImage = null
        qrExpired = false
        smsSent = false
        smsMessage = null
        accountName = ""
    }

    fun refreshAll() {
        loadDevices()
        if (authenticated) loadCloudFiles()
    }

    override fun onCleared() {
        qrJob?.cancel()
        cloudJob?.cancel()
        countdownJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date())

        fun recentDays(count: Int): List<String> {
            val calendar = Calendar.getInstance()
            return (0 until count).map {
                val value = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(calendar.time)
                calendar.add(Calendar.DAY_OF_YEAR, -1)
                value
            }
        }

        fun formatDate(yyyymmdd: String): String {
            if (yyyymmdd.length != 8) return yyyymmdd
            return "${yyyymmdd.substring(4, 6)}月${yyyymmdd.substring(6, 8)}日"
        }

        fun formatTime(raw: String?): String {
            if (raw.isNullOrBlank()) return "--:--"
            return runCatching {
                // 兼容毫秒时间戳、yyyyMMddHHmmss、yyyy-MM-dd HH:mm:ss、HH:mm:ss
                if (raw.all { it.isDigit() } && raw.length in 10..19) {
                    when {
                        raw.length == 14 -> {
                            val date = SimpleDateFormat("yyyyMMddHHmmss", Locale.CHINA)
                                .parse(raw.substring(0, 14))
                            SimpleDateFormat("HH:mm", Locale.CHINA).format(date!!)
                        }
                        raw.length >= 13 -> SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(raw.toLong()))
                        raw.length >= 10 && raw.length <= 12 -> {
                            SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(raw.toLong() * 1000))
                        }
                        else -> raw
                    }
                } else {
                    val time = raw.substringAfterLast(" ").substringAfterLast("T")
                    if (time.length >= 5) time.substring(0, 5) else raw
                }
            }.getOrDefault(raw)
        }
    }
}
