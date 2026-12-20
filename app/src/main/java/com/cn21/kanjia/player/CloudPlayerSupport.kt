package com.cn21.kanjia.player

import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.cn21.kanjia.data.CloudDownloads
import com.cn21.kanjia.data.Crypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 回看播放控制器：把当前播放后端的加载/错误/播放状态和进度暴露给外层播放页，
 * 由播放页统一绘制进度条、播放键和错误重试界面。
 */
class VideoController {
    var loading by mutableStateOf(true)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    var fallbackLabel by mutableStateOf<String?>(null)
        internal set
    var isPlaying by mutableStateOf(false)
        internal set
    var positionMs by mutableStateOf(0L)
        internal set
    var durationMs by mutableStateOf(0L)
        internal set

    private var retryAction: (() -> Unit)? = null
    private var fallbackAction: (() -> Unit)? = null
    private var toggleAction: (() -> Unit)? = null
    private var seekAction: ((Long) -> Unit)? = null

    val canRetry: Boolean get() = retryAction != null

    internal fun setActions(
        retry: (() -> Unit)? = null,
        fallback: (() -> Unit)? = null,
        toggle: (() -> Unit)? = null,
        seek: ((Long) -> Unit)? = null,
    ) {
        retryAction = retry
        fallbackAction = fallback
        toggleAction = toggle
        seekAction = seek
    }

    internal fun resetProgress() {
        positionMs = 0L
        durationMs = 0L
        isPlaying = false
    }

    fun retry() {
        retryAction?.invoke()
    }

    fun useFallback() {
        fallbackAction?.invoke()
    }

    fun togglePlayPause() {
        toggleAction?.invoke()
    }

    fun seekTo(ms: Long) {
        seekAction?.invoke(ms.coerceAtLeast(0L))
    }
}

/**
 * 云回看播放。privateKey 解密后得到 key/iv 时先下载并按 PS 包负载解密到缓存再播放，
 * 明文地址（HX 系列直链）则直接播放。播放状态与进度通过 [VideoController] 交给外层。
 */
@OptIn(UnstableApi::class)
@Composable
fun CloudVideoPlayer(
    url: String,
    privateKey: String?,
    hardware: Boolean,
    controller: VideoController,
    modifier: Modifier = Modifier
) {
    if (privateKey.isNullOrBlank()) {
        UrlPlayer(Uri.parse(url), hardware, controller, modifier)
        return
    }
    val context = LocalContext.current
    val keyPair = remember(privateKey) { Crypto.parsePrivateKey(privateKey) }
    if (keyPair == null) {
        LaunchedEffect(privateKey) {
            controller.loading = false
            controller.error = "录像密钥解析失败，无法播放"
            controller.fallbackLabel = null
            controller.setActions()
        }
        Box(modifier = modifier.background(Color.Black))
        return
    }
    var attempt by remember(url, keyPair) { mutableIntStateOf(0) }
    var file by remember(url, keyPair) { mutableStateOf<File?>(null) }

    LaunchedEffect(url, keyPair, attempt) {
        file = null
        controller.loading = true
        controller.error = null
        controller.fallbackLabel = null
        controller.resetProgress()
        controller.setActions(retry = { attempt++ })
        try {
            file = withContext(Dispatchers.IO) { CloudDownloads.cachedFile(context, url, keyPair) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            controller.loading = false
            controller.error = "录像加载失败：${e.message ?: "未知错误"}"
        }
    }
    val ready = file
    if (ready != null) {
        UrlPlayer(Uri.fromFile(ready), hardware, controller, modifier)
    } else {
        Box(modifier = modifier.background(Color.Black))
    }
}

private enum class CloudBackend { Ijk, Exo }

/**
 * 云回看/本地录像播放。默认用 ijkplayer（FFmpeg）：摄像头回看多为 PS 容器，
 * 可能使用 H.264/H.265 编码，Media3 的 PsExtractor 只认 MPEG-2 视频，
 * 会在解析容器时失败；ijkplayer 与原 TV 客户端一样可以直接解复用与解码。
 * 失败时仍可手动切到 Media3。
 */
@Composable
private fun UrlPlayer(
    uri: Uri,
    hardware: Boolean,
    controller: VideoController,
    modifier: Modifier = Modifier
) {
    var backend by remember(uri) { mutableStateOf(CloudBackend.Ijk) }
    when (backend) {
        CloudBackend.Ijk -> IjkUrlPlayer(
            uri = uri,
            hardware = hardware,
            controller = controller,
            onFallback = { backend = CloudBackend.Exo },
            modifier = modifier
        )
        CloudBackend.Exo -> ExoUrlPlayer(
            uri = uri,
            hardware = hardware,
            controller = controller,
            onFallback = { backend = CloudBackend.Ijk },
            modifier = modifier
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoUrlPlayer(
    uri: Uri,
    hardware: Boolean,
    controller: VideoController,
    onFallback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(uri, hardware) { buildPlayer(context, hardware) }
    var attempt by remember(uri) { mutableIntStateOf(0) }
    val currentOnFallback by rememberUpdatedState(onFallback)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> if (controller.error == null) controller.loading = true
                    Player.STATE_READY -> {
                        if (controller.error == null) {
                            controller.loading = false
                            controller.isPlaying = player.isPlaying
                        }
                    }
                    Player.STATE_ENDED -> {
                        controller.loading = false
                        controller.isPlaying = false
                        controller.positionMs = controller.durationMs
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                controller.isPlaying = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                controller.loading = false
                controller.error = playerErrorText(error)
                controller.fallbackLabel = "用 ijkplayer 播放"
                controller.isPlaying = false
            }
        }
        player.addListener(listener)
        controller.setActions(
            retry = { attempt++ },
            fallback = { currentOnFallback() },
            toggle = {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                    player.play()
                } else if (player.isPlaying) {
                    player.pause()
                } else {
                    player.play()
                }
            },
            seek = { ms -> player.seekTo(ms) }
        )
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(uri, hardware, attempt) {
        controller.loading = true
        controller.error = null
        controller.fallbackLabel = null
        controller.resetProgress()
        runCatching {
            player.stop()
            applyMediaSource(player, uri, forceTcp = true)
            player.prepare()
            player.playWhenReady = true
        }.onFailure { error ->
            if (error is CancellationException) throw error
            controller.loading = false
            controller.error = "播放失败：${error.message ?: "未知错误"}"
        }
    }

    LaunchedEffect(player) {
        while (true) {
            runCatching {
                val duration = player.duration
                val safeDuration = if (duration > 0) duration else 0L
                controller.durationMs = safeDuration
                val position = player.currentPosition.coerceAtLeast(0L)
                controller.positionMs = if (safeDuration > 0) {
                    position.coerceAtMost(safeDuration)
                } else {
                    position
                }
            }
            delay(250)
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) runCatching { player.pause() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier.background(Color.Black)) {
        PlayerSurface(player, Modifier.fillMaxSize())
    }
}

/**
 * ijkplayer 播放本地/云端录像：FFmpeg 解复用 PS/H.264/H.265，
 * SurfaceView 按视频宽高比缩放。
 */
@Composable
private fun IjkUrlPlayer(
    uri: Uri,
    hardware: Boolean,
    controller: VideoController,
    onFallback: () -> Unit,
    modifier: Modifier = Modifier
) {
    var attempt by remember(uri) { mutableIntStateOf(0) }
    var surfaceHolder by remember(uri) { mutableStateOf<SurfaceHolder?>(null) }
    var videoAspect by remember(uri) { mutableStateOf<Float?>(null) }
    var player by remember(uri, hardware) { mutableStateOf<IjkMediaPlayer?>(null) }
    val currentOnFallback by rememberUpdatedState(onFallback)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(uri, hardware) {
        onDispose {
            val old = player
            if (old != null) {
                player = null
                runCatching { old.reset() }
                runCatching { old.release() }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                val current = player
                if (current != null) runCatching { if (current.isPlaying) current.pause() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uri, hardware, attempt, surfaceHolder) {
        val old = player
        if (old != null) {
            player = null
            runCatching { old.reset() }
            runCatching { old.release() }
        }
        controller.loading = true
        controller.error = null
        controller.fallbackLabel = null
        controller.resetProgress()
        val holder = surfaceHolder
        if (holder == null) return@LaunchedEffect
        runCatching {
            IjkMediaPlayer.loadLibrariesOnce(null)
            IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_WARN)
            val p = IjkMediaPlayer()
            player = p
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-fps", 30L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1L)
            if (hardware) {
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1L)
            } else {
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0L)
            }
            p.setOnPreparedListener { mp ->
                if (player === mp) {
                    mp.start()
                    controller.loading = false
                    controller.error = null
                    controller.isPlaying = true
                }
            }
            p.setOnInfoListener { mp, what, _ ->
                if (player === mp) {
                    when (what) {
                        IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                            controller.loading = false
                            controller.isPlaying = true
                        }
                        IMediaPlayer.MEDIA_INFO_BUFFERING_START -> controller.loading = true
                        IMediaPlayer.MEDIA_INFO_BUFFERING_END -> controller.loading = false
                    }
                }
                false
            }
            p.setOnCompletionListener { mp ->
                if (player === mp) {
                    controller.loading = false
                    controller.isPlaying = false
                    controller.positionMs = controller.durationMs
                }
            }
            p.setOnVideoSizeChangedListener { mp, width, height, sarNum, sarDen ->
                if (player === mp && width > 0 && height > 0) {
                    val sar = if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen else 1f
                    videoAspect = width.toFloat() * sar / height
                }
            }
            p.setOnErrorListener { mp, what, extra ->
                if (player === mp) {
                    controller.loading = false
                    controller.isPlaying = false
                    controller.error =
                        if (hardware) "ijkplayer 播放失败（$what/$extra），可在设置中关闭硬解后重试"
                        else "ijkplayer 播放失败（$what/$extra）"
                    controller.fallbackLabel = "用 Media3 播放"
                }
                true
            }
            controller.setActions(
                retry = { attempt++ },
                fallback = { currentOnFallback() },
                toggle = {
                    val current = player
                    if (current != null) runCatching {
                        if (current.isPlaying) {
                            current.pause()
                        } else {
                            if (current.duration > 0 && current.currentPosition >= current.duration - 500) {
                                current.seekTo(0)
                            }
                            current.start()
                        }
                    }
                },
                seek = { ms -> player?.let { runCatching { it.seekTo(ms) } } }
            )
            p.setDisplay(holder)
            val source = if (uri.scheme == "file") uri.path ?: uri.toString() else uri.toString()
            p.setDataSource(source)
            p.prepareAsync()
        }.onFailure { error ->
            if (error is CancellationException) throw error
            val failed = player
            player = null
            if (failed != null) {
                runCatching { failed.reset() }
                runCatching { failed.release() }
            }
            controller.loading = false
            controller.error = "ijkplayer 播放失败：${error.message ?: "本地文件无法读取"}"
        }
    }

    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (true) {
            runCatching {
                val duration = p.duration
                val safeDuration = if (duration > 0) duration else 0L
                controller.durationMs = safeDuration
                val position = p.currentPosition.coerceAtLeast(0L)
                controller.positionMs = if (safeDuration > 0) {
                    position.coerceAtMost(safeDuration)
                } else {
                    position
                }
            }
            delay(250)
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        val aspect = videoAspect
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) {
                            surfaceHolder = h
                        }

                        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(h: SurfaceHolder) {
                            if (surfaceHolder === h) surfaceHolder = null
                        }
                    })
                }
            },
            modifier = if (aspect == null) {
                Modifier.fillMaxSize()
            } else {
                Modifier.align(Alignment.Center).aspectRatio(aspect)
            }
        )
    }
}
