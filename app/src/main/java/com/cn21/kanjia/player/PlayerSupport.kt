package com.cn21.kanjia.player

import android.content.Context
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

private sealed interface PlayStatus {
    data object Loading : PlayStatus
    data object Playing : PlayStatus
    data class Error(val message: String) : PlayStatus
}

@OptIn(UnstableApi::class)
internal fun buildPlayer(context: Context, hardware: Boolean): ExoPlayer {
    val selector = if (hardware) MediaCodecSelector.DEFAULT else MediaCodecSelector.PREFER_SOFTWARE
    val renderers = DefaultRenderersFactory(context)
        .setMediaCodecSelector(selector)
        .setEnableDecoderFallback(true)
    return ExoPlayer.Builder(context, renderers)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
}

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerSurface(player: ExoPlayer, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                this.player = player
            }
        },
        update = { view -> view.player = player },
        modifier = modifier
    )
}


internal fun isRtspUrl(url: String?): Boolean {
    val scheme = url?.substringBefore("://")?.lowercase() ?: return false
    return scheme == "rtsp" || scheme == "rtsps"
}

/** RTSP 必须显式使用 RtspMediaSource（原客户端 ijkplayer 也强制 rtsp_transport=tcp）。 */
@OptIn(UnstableApi::class)
internal fun applyMediaSource(player: ExoPlayer, uri: Uri, forceTcp: Boolean) {
    if (isRtspUrl(uri.toString())) {
        player.setMediaSource(
            RtspMediaSource.Factory()
                .setForceUseRtpTcp(forceTcp)
                .createMediaSource(MediaItem.fromUri(uri))
        )
    } else {
        player.setMediaItem(MediaItem.fromUri(uri))
    }
}

/** SDP 缺少 sprop-vps/sps/pps 或 H.264 的 sprop-parameter-sets 时，Media3 无法初始化解码器。 */
private fun Throwable.isMissingCodecConfig(): Boolean {
    var t: Throwable? = this
    while (t != null) {
        val m = t.message.orEmpty()
        if (m.contains("sprop", ignoreCase = true) ||
            m.contains("missing attribute fmtp", ignoreCase = true)
        ) return true
        t = t.cause
    }
    return false
}

internal fun playerErrorText(error: PlaybackException): String {
    val detail = error.cause?.message?.take(120)
    val base = "播放失败（${error.errorCodeName}）"
    return if (detail.isNullOrBlank()) base else "$base\n$detail"
}

private enum class LiveBackend { Ijk, Exo }

/**
 * 实时视频画面。内部负责取流、播放、重连提示。
 * 默认使用 ijkplayer（与原 TV 客户端一致，能处理缺少 sprop-* 的 H.265 RTSP 码流），
 * 出错时可手动切换到 Media3。
 */
@Composable
fun StreamSurface(
    online: Boolean,
    playKey: String,
    hardware: Boolean,
    resolveUrl: suspend () -> String,
    modifier: Modifier = Modifier
) {
    // 页面不在前台时释放播放器：切到独立全屏播放页或按 Home 后不再继续出声，
    // 也避免宫格和全屏页同时播放造成声音重复。
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!resumed) {
        Box(modifier = modifier.background(Color.Black))
        return
    }

    var backend by remember(playKey) { mutableStateOf(LiveBackend.Ijk) }
    when (backend) {
        LiveBackend.Ijk -> IjkStreamSurface(
            online = online,
            playKey = playKey,
            hardware = hardware,
            resolveUrl = resolveUrl,
            onUseExo = { backend = LiveBackend.Exo },
            modifier = modifier
        )
        LiveBackend.Exo -> ExoStreamSurface(
            online = online,
            playKey = playKey,
            hardware = hardware,
            resolveUrl = resolveUrl,
            onUseIjk = { backend = LiveBackend.Ijk },
            modifier = modifier
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoStreamSurface(
    online: Boolean,
    playKey: String,
    hardware: Boolean,
    resolveUrl: suspend () -> String,
    onUseIjk: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(playKey, hardware) { buildPlayer(context, hardware) }
    var status by remember(playKey) { mutableStateOf<PlayStatus>(PlayStatus.Loading) }
    var attempt by remember(playKey) { mutableIntStateOf(0) }
    var forceTcp by remember(playKey) { mutableStateOf(true) }
    var retriedUdp by remember(playKey) { mutableStateOf(false) }
    var lastUrl by remember(playKey) { mutableStateOf<String?>(null) }
    val currentResolve by rememberUpdatedState(resolveUrl)
    val currentOnUseIjk by rememberUpdatedState(onUseIjk)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && status !is PlayStatus.Error) {
                    status = PlayStatus.Playing
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // SDP 缺少 sprop-* 时 Media3 无法初始化 H.265 解码器，提示切回 ijkplayer。
                if (error.isMissingCodecConfig()) {
                    status = PlayStatus.Error("当前码流缺少 SPS/PPS，Media3 无法播放")
                    return
                }
                // RTSP 默认强制 TCP（与原客户端一致）；个别摄像机只支持 UDP，失败后自动降级重试一次
                if (isRtspUrl(lastUrl) && !retriedUdp) {
                    retriedUdp = true
                    forceTcp = false
                    attempt++
                } else {
                    status = PlayStatus.Error(playerErrorText(error))
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(playKey, hardware, online, attempt, forceTcp) {
        if (!online && attempt == 0) {
            status = PlayStatus.Error("与摄像机断开连接")
            return@LaunchedEffect
        }
        status = PlayStatus.Loading
        runCatching {
            val url = currentResolve()
            lastUrl = url
            player.stop()
            applyMediaSource(player, Uri.parse(url), forceTcp)
            player.prepare()
            player.playWhenReady = true
        }.onFailure { error ->
            status = PlayStatus.Error(error.message ?: "获取视频地址失败")
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        PlayerSurface(player, Modifier.fillMaxSize())
        when (val current = status) {
            is PlayStatus.Playing -> Unit
            is PlayStatus.Loading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text("连接中，请稍候", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
            is PlayStatus.Error -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = current.message,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            status = PlayStatus.Loading
                            attempt++
                        }) { Text("重新连接") }
                        if (lastUrl != null) {
                            TextButton(onClick = { currentOnUseIjk() }) {
                                Text("用 ijkplayer 播放")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * ijkplayer 实时播放后端（FFmpeg 解复用，原生库来自 GSYVideoPlayer 的 arm64 构建）。
 * 参数与原 TV 客户端保持一致：强制 RTSP TCP、低延迟缓冲；TCP 失败后自动改用 UDP 重试一次。
 */
@Composable
private fun IjkStreamSurface(
    online: Boolean,
    playKey: String,
    hardware: Boolean,
    resolveUrl: suspend () -> String,
    onUseExo: () -> Unit,
    modifier: Modifier = Modifier
) {
    var status by remember(playKey) { mutableStateOf<PlayStatus>(PlayStatus.Loading) }
    var attempt by remember(playKey) { mutableIntStateOf(0) }
    var forceTcp by remember(playKey) { mutableStateOf(true) }
    var retriedUdp by remember(playKey) { mutableStateOf(false) }
    var lastUrl by remember(playKey) { mutableStateOf<String?>(null) }
    var surfaceHolder by remember(playKey) { mutableStateOf<SurfaceHolder?>(null) }
    var videoAspect by remember(playKey) { mutableStateOf<Float?>(null) }
    var player by remember(playKey, hardware) { mutableStateOf<IjkMediaPlayer?>(null) }
    val currentResolve by rememberUpdatedState(resolveUrl)
    val currentOnUseExo by rememberUpdatedState(onUseExo)

    DisposableEffect(playKey, hardware) {
        onDispose {
            val old = player
            if (old != null) {
                runCatching { old.reset() }
                runCatching { old.release() }
            }
        }
    }

    LaunchedEffect(playKey, hardware, online, attempt, forceTcp, surfaceHolder) {
        // 换流/重试前释放旧播放器
        val old = player
        if (old != null) {
            player = null
            runCatching { old.reset() }
            runCatching { old.release() }
        }
        if (!online && attempt == 0) {
            status = PlayStatus.Error("与摄像机断开连接")
            return@LaunchedEffect
        }
        val holder = surfaceHolder
        if (holder == null) {
            status = PlayStatus.Loading
            return@LaunchedEffect
        }
        status = PlayStatus.Loading
        runCatching {
            val url = currentResolve()
            lastUrl = url
            IjkMediaPlayer.loadLibrariesOnce(null)
            IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_WARN)
            val p = IjkMediaPlayer()
            player = p
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "rtsp_transport", if (forceTcp) "tcp" else "udp")
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "stimeout", 20_000_000L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-fps", 30L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max_cached_duration", 3000L)
            p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "infbuf", 1L)
            if (hardware) {
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1L)
            } else {
                p.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0L)
            }
            p.setOnPreparedListener { mp ->
                if (player === mp) {
                    mp.start()
                    status = PlayStatus.Playing
                }
            }
            p.setOnInfoListener { mp, what, _ ->
                if (player === mp && what == IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    status = PlayStatus.Playing
                }
                false
            }
            p.setOnCompletionListener { mp ->
                if (player === mp) status = PlayStatus.Error("播放结束")
            }
            // ijkplayer 的 SurfaceView 不会自动等比缩放，按视频宽高比给画面留黑边
            p.setOnVideoSizeChangedListener { mp, width, height, sarNum, sarDen ->
                if (player === mp && width > 0 && height > 0) {
                    val sar = if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen else 1f
                    videoAspect = width.toFloat() * sar / height
                }
            }
            p.setOnErrorListener { mp, what, extra ->
                if (player === mp) {
                    // 与 Media3 一致：RTSP 优先 TCP，失败后改用 UDP 重试一次
                    if (isRtspUrl(lastUrl) && forceTcp && !retriedUdp) {
                        retriedUdp = true
                        forceTcp = false
                        status = PlayStatus.Loading
                        attempt++
                    } else {
                        status = PlayStatus.Error(
                            if (hardware) "ijkplayer 播放失败（$what/$extra），可关闭硬件解码后重试"
                            else "ijkplayer 播放失败（$what/$extra）"
                        )
                    }
                }
                true
            }
            p.setDisplay(holder)
            p.setDataSource(url)
            p.prepareAsync()
        }.onFailure { error ->
            if (error is CancellationException) throw error
            val failed = player
            player = null
            if (failed != null) {
                runCatching { failed.reset() }
                runCatching { failed.release() }
            }
            status = PlayStatus.Error("ijkplayer 播放失败：${error.message ?: "获取视频地址失败"}")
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
        when (val current = status) {
            is PlayStatus.Playing -> Unit
            is PlayStatus.Loading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text("连接中，请稍候", color = Color.White)
                }
            }
            is PlayStatus.Error -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = current.message,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            status = PlayStatus.Loading
                            attempt++
                        }) { Text("重新连接") }
                        if (lastUrl != null) {
                            TextButton(onClick = { currentOnUseExo() }) {
                                Text("用 Media3 播放")
                            }
                        }
                    }
                }
            }
        }
    }
}
