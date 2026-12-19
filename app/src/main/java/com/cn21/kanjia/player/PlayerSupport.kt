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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.cn21.kanjia.data.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
    quality: String = "1",
    onCodecFallback: ((failedQuality: String) -> Boolean)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(playKey, hardware) { buildPlayer(context, hardware) }
    var status by remember(playKey) { mutableStateOf<PlayStatus>(PlayStatus.Loading) }
    var attempt by remember(playKey) { mutableIntStateOf(0) }
    var forceTcp by remember(playKey) { mutableStateOf(true) }
    var retriedUdp by remember(playKey) { mutableStateOf(false) }
    var lastUrl by remember(playKey) { mutableStateOf<String?>(null) }
    var triedCodecFallback by remember(playKey) { mutableStateOf(false) }
    val currentResolve by rememberUpdatedState(resolveUrl)
    val currentCodecFallback by rememberUpdatedState(onCodecFallback)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && status !is PlayStatus.Error) {
                    status = PlayStatus.Playing
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Media3 不会从码流里提取 VPS/SPS/PPS。遇到 SDP 缺少 sprop-* 的 H.265 摄像机时，
                // 先切到另一档清晰度重试（通常标清是 H.264）；都失败再展示具体原因。
                if (error.isMissingCodecConfig()) {
                    if (!triedCodecFallback && currentCodecFallback?.invoke(quality) == true) {
                        triedCodecFallback = true
                        status = PlayStatus.Loading
                        Toast.makeText(
                            context,
                            "当前码流缺少解码参数，已自动切换清晰度重试",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        status = PlayStatus.Error(
                            playerErrorText(error) + "\n该摄像机码流缺少 SPS/PPS 初始化参数，已尝试切换清晰度仍无法播放"
                        )
                    }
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
