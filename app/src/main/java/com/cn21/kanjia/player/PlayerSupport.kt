package com.cn21.kanjia.player

import android.content.Context
import android.net.Uri
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.cn21.kanjia.KanJiaApplication
import com.cn21.kanjia.data.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private sealed interface PlayStatus {
    data object Loading : PlayStatus
    data object Playing : PlayStatus
    data class Error(val message: String) : PlayStatus
}

@OptIn(UnstableApi::class)
private fun buildPlayer(context: Context, hardware: Boolean): ExoPlayer {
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
private fun PlayerSurface(player: ExoPlayer, modifier: Modifier = Modifier) {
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


private fun isRtspUrl(url: String?): Boolean {
    val scheme = url?.substringBefore("://")?.lowercase() ?: return false
    return scheme == "rtsp" || scheme == "rtsps"
}

/** RTSP 必须显式使用 RtspMediaSource（原客户端 ijkplayer 也强制 rtsp_transport=tcp）。 */
@OptIn(UnstableApi::class)
private fun applyMediaSource(player: ExoPlayer, uri: Uri, forceTcp: Boolean) {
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

private fun playerErrorText(error: PlaybackException): String {
    val detail = error.cause?.message?.take(120)
    val base = "播放失败（${error.errorCodeName}）"
    return if (detail.isNullOrBlank()) base else "$base\n$detail"
}

/**
 * 实时视频画面。内部负责取流、播放、重连提示。
 * resolveUrl 由调用方提供（从 ViewModel/仓库取地址）。
 */
@OptIn(UnstableApi::class)
@Composable
fun StreamSurface(
    online: Boolean,
    playKey: String,
    hardware: Boolean,
    resolveUrl: suspend () -> String,
    modifier: Modifier = Modifier
) {
    // Media3 不会从码流中提取 H.265 的 VPS/SPS/PPS；遇到缺少 sprop-* 的 SDP 时
    // 改用 VLC 解码（VLC 会从码流里读取参数集）。
    var useVlc by remember(playKey) { mutableStateOf(false) }
    if (useVlc) {
        VlcStreamSurface(online, playKey, hardware, resolveUrl, modifier)
    } else {
        ExoStreamSurface(
            online = online,
            playKey = playKey,
            hardware = hardware,
            resolveUrl = resolveUrl,
            onUseVlc = { useVlc = true },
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
    onUseVlc: () -> Unit,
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
    val currentOnUseVlc by rememberUpdatedState(onUseVlc)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && status !is PlayStatus.Error) {
                    status = PlayStatus.Playing
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // SDP 缺少 sprop-* 时 Media3 永远无法初始化 H.265 解码器，直接交给 VLC。
                if (error.isMissingCodecConfig()) {
                    status = PlayStatus.Loading
                    Toast.makeText(
                        context,
                        "当前码流缺少 SPS/PPS，已切换到 VLC 引擎重试",
                        Toast.LENGTH_SHORT
                    ).show()
                    currentOnUseVlc()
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
                        if (isRtspUrl(lastUrl)) {
                            TextButton(onClick = { currentOnUseVlc() }) {
                                Text("用 VLC 播放")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * VLC 实时播放后端。用于 Media3 无法处理的 SDP（缺少 sprop-vps/sps/pps），
 * VLC 会从码流本身读取参数集。原生库只打包 arm64-v8a 以控制体积。
 */
@Composable
private fun VlcStreamSurface(
    online: Boolean,
    playKey: String,
    hardware: Boolean,
    resolveUrl: suspend () -> String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val libVlc = remember { (context.applicationContext as KanJiaApplication).container.libVlc }
    val player = remember { MediaPlayer(libVlc) }
    var status by remember { mutableStateOf<PlayStatus>(PlayStatus.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var forceTcp by remember { mutableStateOf(true) }
    var retriedUdp by remember { mutableStateOf(false) }
    val currentResolve by rememberUpdatedState(resolveUrl)
    val currentHardware by rememberUpdatedState(hardware)

    DisposableEffect(player) {
        val listener = object : MediaPlayer.EventListener {
            override fun onEvent(event: MediaPlayer.Event) {
                when (event.type) {
                    MediaPlayer.Event.Playing -> status = PlayStatus.Playing
                    MediaPlayer.Event.EndReached -> status = PlayStatus.Error("播放结束")
                    MediaPlayer.Event.EncounteredError -> {
                        // 与 Media3 路径一样：TCP 失败后自动改用 UDP 重试一次
                        if (forceTcp && !retriedUdp) {
                            retriedUdp = true
                            forceTcp = false
                            status = PlayStatus.Loading
                            attempt++
                        } else {
                            status = PlayStatus.Error("VLC 播放失败（RTSP 连接或解码错误）")
                        }
                    }
                }
            }
        }
        player.setEventListener(listener)
        onDispose {
            runCatching { player.stop() }
            runCatching { player.detachViews() }
            runCatching { player.release() }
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
            val media = Media(libVlc, Uri.parse(url))
            media.setHWDecoderEnabled(currentHardware, false)
            media.addOption(":network-caching=1000")
            media.addOption(":live-caching=300")
            if (forceTcp) media.addOption(":rtsp-tcp")
            player.setMedia(media)
            media.release()
            player.play()
        }.onFailure { error ->
            status = PlayStatus.Error("VLC 播放失败：${error.message ?: "获取视频地址失败"}")
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    player.attachViews(layout, null, false, false)
                }
            },
            modifier = Modifier.fillMaxSize()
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
                    Text("VLC 连接中，请稍候", color = Color.White)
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
                    Button(onClick = {
                        status = PlayStatus.Loading
                        attempt++
                    }) { Text("重新连接") }
                }
            }
        }
    }
}

/**
 * 云回看播放。privateKey 解密后得到 key/iv 时先下载并解密到缓存再播放，
 * 明文地址则直接交给 ExoPlayer。
 */
@OptIn(UnstableApi::class)
@Composable
fun CloudVideoPlayer(
    url: String,
    keyPair: Pair<String, String>?,
    hardware: Boolean,
    modifier: Modifier = Modifier
) {
    if (keyPair == null) {
        UrlPlayer(Uri.parse(url), hardware, modifier)
        return
    }
    val context = LocalContext.current
    var file by remember(url, keyPair) { mutableStateOf<File?>(null) }
    var error by remember(url, keyPair) { mutableStateOf<String?>(null) }
    var loading by remember(url, keyPair) { mutableStateOf(true) }

    LaunchedEffect(url, keyPair) {
        loading = true
        error = null
        try {
            file = withContext(Dispatchers.IO) { downloadAndDecrypt(context, url, keyPair) }
        } catch (e: Exception) {
            error = e.message ?: "录像解密失败"
        }
        loading = false
    }

    Box(modifier = modifier.background(Color.Black)) {
        val readyFile = file
        when {
            readyFile != null -> UrlPlayer(Uri.fromFile(readyFile), hardware, Modifier.fillMaxSize())
            loading -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text("正在加载录像", color = Color.White)
            }
            else -> Text(
                text = error ?: "录像加载失败",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun UrlPlayer(uri: Uri, hardware: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uri, hardware) { buildPlayer(context, hardware) }
    var status by remember(uri) { mutableStateOf<PlayStatus>(PlayStatus.Loading) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) status = PlayStatus.Playing
                if (playbackState == Player.STATE_ENDED) status = PlayStatus.Error("播放结束")
            }

            override fun onPlayerError(error: PlaybackException) {
                status = PlayStatus.Error(playerErrorText(error))
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(uri, hardware) {
        runCatching {
            player.stop()
            applyMediaSource(player, uri, forceTcp = true)
            player.prepare()
            player.playWhenReady = true
        }.onFailure { status = PlayStatus.Error(it.message ?: "播放失败") }
    }
    Box(modifier = modifier.background(Color.Black)) {
        PlayerSurface(player, Modifier.fillMaxSize())
        when (val current = status) {
            is PlayStatus.Loading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
            is PlayStatus.Error -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(current.message, color = Color.White)
            }
            is PlayStatus.Playing -> Unit
        }
    }
}

@OptIn(UnstableApi::class)
private fun downloadAndDecrypt(context: Context, url: String, keyPair: Pair<String, String>): File {
    val dir = File(context.cacheDir, "cloud")
    if (!dir.exists()) dir.mkdirs()
    val target = File(dir, "clip_${url.hashCode()}_${keyPair.first.hashCode()}_${keyPair.second.hashCode()}.mp4")
    if (target.exists() && target.length() > 0) return target

    val client = OkHttpClient.Builder().build()
    val request = Request.Builder().url(url).build()
    client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
        val body = response.body?.byteStream() ?: throw IllegalStateException("录像内容为空")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(Crypto.aesKeyBytes(keyPair.first), "AES"),
            IvParameterSpec(Crypto.aesIvBytes(keyPair.second))
        )
        body.use { input ->
            CipherInputStream(input, cipher).use { decrypted ->
                target.outputStream().use { output -> decrypted.copyTo(output) }
            }
        }
    }
    if (target.length() <= 0) throw IllegalStateException("录像解密失败")
    return target
}
