package com.cn21.kanjia.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/**
 * 云回看缓存与下载。
 *
 * 云端录像通常是 MPEG-PS（.ps）容器，部分设备为 H.264/H.265 编码；
 * 加密录像的 privateKey 解密后得到 key/iv，按原客户端的规则只解密每个
 * PES 包的负载（见 [CloudPsDecryptor]）。
 *
 * 下载目录：系统「下载」下的 KanJia 子目录。
 * Android 10+ 通过 MediaStore.Downloads 写入，无需存储权限；
 * Android 9 及以下写入公共下载目录（需要 WRITE_EXTERNAL_STORAGE）。
 */
object CloudDownloads {
    private const val BUFFER_SIZE = 64 * 1024
    private const val DOWNLOAD_SUBDIR = "KanJia"
    private val KNOWN_EXTENSIONS = setOf(
        "ps", "mp4", "ts", "m4v", "mkv", "flv", "avi", "mov", "mpg", "mpeg"
    )

    /**
     * 把云端录像下载到本地缓存，必要时先解密。同一个 url/key/iv 会复用已有缓存。
     * 阻塞 IO，调用方需在 IO 线程执行。
     */
    fun cachedFile(context: Context, url: String, keyPair: Pair<String, String>?): File {
        val dir = File(context.cacheDir, "cloud")
        if (!dir.exists()) dir.mkdirs()
        val keyTag = keyPair?.let { "_${it.first.hashCode()}_${it.second.hashCode()}" } ?: "_plain"
        val target = File(dir, "clip_${url.hashCode()}$keyTag.ps")
        if (target.exists() && target.length() > 0) return target

        // 先写临时文件，完整写完再改名，避免中断后残留的半截文件被当成有效缓存
        val tmp = File(dir, target.name + ".part")
        tmp.delete()
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("录像下载失败：HTTP ${response.code}")
                }
                val body = response.body?.byteStream() ?: throw IllegalStateException("录像内容为空")
                if (keyPair != null) {
                    body.use { src ->
                        tmp.outputStream().use { dst ->
                            CloudPsDecryptor.decrypt(src, dst, keyPair.first, keyPair.second)
                        }
                    }
                } else {
                    body.use { src ->
                        tmp.outputStream().use { dst -> copyStream(src, dst) }
                    }
                }
            }
            if (tmp.length() <= 0) throw IllegalStateException("录像内容为空或解密失败")
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /**
     * 下载一条云回看录像并保存到公共下载目录，返回最终文件名。
     * 优先复用播放时已经下载好的缓存文件，避免重复下载。
     */
    fun save(context: Context, clip: CloudClip, playback: CloudPlayback): String {
        val keyPair = Crypto.parsePrivateKey(playback.privateKey)
        if (!playback.privateKey.isNullOrBlank() && keyPair == null) {
            throw IllegalStateException("录像密钥解析失败")
        }
        val source = cachedFile(context, playback.url, keyPair)
        val displayName = displayName(clip, playback.url)
        return writeToDownloads(context, displayName, source)
    }

    private fun displayName(clip: CloudClip, url: String): String {
        val raw = clip.name.ifBlank { "kanjia_${clip.date}_${clip.startTime}" }
        var name = raw.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim().trim('.')
        if (name.isEmpty()) name = "kanjia_${System.currentTimeMillis()}"
        val existingExt = name.substringAfterLast('.', "").lowercase()
        if (existingExt !in KNOWN_EXTENSIONS) {
            val urlName = url.substringBefore('?').substringBefore('#').substringAfterLast('/', "")
            val urlExt = urlName.substringAfterLast('.', "").lowercase()
            name += "." + if (urlExt in KNOWN_EXTENSIONS) urlExt else "ps"
        }
        return name
    }

    private fun mimeType(displayName: String): String = when (displayName.substringAfterLast('.', "").lowercase()) {
        "ps", "mpg", "mpeg" -> "video/mpeg"
        "mp4", "m4v", "mov" -> "video/mp4"
        "ts" -> "video/mp2t"
        "mkv" -> "video/x-matroska"
        "flv" -> "video/x-flv"
        "avi" -> "video/x-msvideo"
        else -> "application/octet-stream"
    }

    private fun writeToDownloads(context: Context, displayName: String, source: File): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType(displayName))
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val item = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建下载文件")
            try {
                val out = resolver.openOutputStream(item)
                    ?: throw IllegalStateException("无法写入下载文件")
                out.use { dst ->
                    source.inputStream().use { src -> copyStream(src, dst) }
                }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(item, done, null, null)
                return displayName
            } catch (e: Exception) {
                runCatching { resolver.delete(item, null, null) }
                throw e
            }
        }

        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            DOWNLOAD_SUBDIR
        )
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建下载目录")
        val target = uniqueFile(dir, displayName)
        val tmp = File(dir, target.name + ".part")
        tmp.delete()
        try {
            tmp.outputStream().use { dst ->
                source.inputStream().use { src -> copyStream(src, dst) }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target.name
        } catch (e: Exception) {
            tmp.delete()
            target.delete()
            throw e
        }
    }

    private fun uniqueFile(dir: File, displayName: String): File {
        var candidate = File(dir, displayName)
        if (!candidate.exists()) return candidate
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        val ext = if (dot > 0) displayName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($index)$ext")
            index++
        }
        return candidate
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        output.flush()
    }
}
