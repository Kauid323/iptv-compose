package com.cn21.kanjia.data

import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 天翼看家云回看 PS 录像解密。
 *
 * 原 TV 客户端用带自定义补丁的 FFmpeg 播放回看：privateKey 解出 key/iv 后作为
 * format option 传给 mpegps 解复用器。自定义 mpegps 的加密格式不是整文件加密：
 * - 文件开头若是一个 0xBE padding 包，其中的文本会携带
 *   ENC:EncryptType、ENC:EncLen 等元数据（key=value;key=value）；
 * - 每个 PES 包只加密其负载的前 EncLen 字节（EncLen=0 时按 32 字节，-1 表示整个
 *   负载），长度按 16 字节向下对齐，CBC 使用同一个 IV、每个 PES 包重置；
 * - PS/PES 头本身不加密。
 *
 * 这里按同样的规则边下载边解密，输出标准 MPEG-PS，供标准 ijkplayer/FFmpeg 播放。
 */
object CloudPsDecryptor {
    private const val BUFFER_SIZE = 64 * 1024

    private data class Metadata(val encryptType: Int, val encLen: Int)

    private data class PesPayload(val start: Int, val length: Int)

    /**
     * 读取加密 PS 流，写出解密后的 PS 流。返回是否实际解密过数据。
     * 若开头不是携带加密元数据的 0xBE 包，则原样复制并返回 false。
     */
    fun decrypt(input: InputStream, output: OutputStream, key: String, iv: String): Boolean {
        val reader = Reader(input)

        // 与自定义 mpegps_read_header 一致：只看文件最开头的 0xBE padding 包。
        val first = reader.readUpTo(4)
        if (first.size < 4) {
            output.write(first)
            reader.copyTo(output)
            return false
        }
        val isMetadataPacket = (first[0].toInt() and 0xFF) == 0 &&
            (first[1].toInt() and 0xFF) == 0 &&
            (first[2].toInt() and 0xFF) == 1 &&
            (first[3].toInt() and 0xFF) == 0xBE
        if (!isMetadataPacket) {
            output.write(first)
            reader.copyTo(output)
            return false
        }
        val lenBytes = reader.readFully(2) ?: throw IllegalStateException("录像数据不完整")
        val padLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
        val padData = reader.readFully(padLen) ?: throw IllegalStateException("录像数据不完整")
        output.write(first)
        output.write(lenBytes)
        output.write(padData)

        val meta = parseMetadata(padData)
        if (meta.encryptType == 0) {
            reader.copyTo(output)
            return false
        }

        // 原客户端只在 key 长度为 16/24/32 时调用对应 AES 函数。
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        if (keyBytes.size != 16 && keyBytes.size != 24 && keyBytes.size != 32) {
            throw IllegalStateException("录像密钥长度不支持：${keyBytes.size}")
        }
        val ivBytes = iv.toByteArray(Charsets.UTF_8)
        if (ivBytes.size < 16) throw IllegalStateException("录像 IV 长度不支持：${ivBytes.size}")
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val ivSpec = IvParameterSpec(ivBytes.copyOf(16))

        var decrypted = false
        while (true) {
            val sid = nextStartCode(reader, output) ?: break
            val header = byteArrayOf(0, 0, 1, sid.toByte())
            when {
                // 原解复用器遇到 pack/system header 后直接继续扫描下一个起始码。
                sid == 0xBA || sid == 0xB9 || sid == 0xBB -> {
                    output.write(header)
                }
                // 带 2 字节长度的非 PES 包，原样复制（元数据 padding 包不加密）。
                sid == 0xBC || sid == 0xBE || sid == 0xBF -> {
                    output.write(header)
                    val lb = reader.readFully(2) ?: break
                    output.write(lb)
                    val size = ((lb[0].toInt() and 0xFF) shl 8) or (lb[1].toInt() and 0xFF)
                    if (size > 0) {
                        val data = reader.readFully(size) ?: throw IllegalStateException("录像数据不完整")
                        output.write(data)
                    }
                }
                sid == 0xBD || sid in 0xC0..0xEF || sid == 0xFD -> {
                    output.write(header)
                    val lb = reader.readFully(2) ?: break
                    output.write(lb)
                    val size = ((lb[0].toInt() and 0xFF) shl 8) or (lb[1].toInt() and 0xFF)
                    if (size <= 0) {
                        // PS 中 PES 长度不应为 0，后续无法定位负载，只能原样复制
                        reader.copyTo(output)
                        break
                    }
                    val data = reader.readFully(size) ?: throw IllegalStateException("录像数据不完整")
                    val pes = parsePes(data, sid)
                    if (pes != null && pes.length > 15) {
                        val wanted = when {
                            meta.encLen == 0 -> 32
                            meta.encLen == -1 -> pes.length
                            else -> meta.encLen
                        }.coerceAtMost(pes.length)
                        val aligned = if (wanted > 0) wanted - (wanted % 16) else 0
                        if (aligned >= 16 && pes.start + aligned <= data.size) {
                            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
                            val clear = cipher.doFinal(data, pes.start, aligned)
                            System.arraycopy(clear, 0, data, pes.start, aligned)
                            decrypted = true
                        }
                    }
                    output.write(data)
                }
                else -> {
                    // 不认识的起始码：原解复用器会跳过并继续找下一个起始码。
                    output.write(header)
                }
            }
        }
        output.flush()
        return decrypted
    }

    private fun parseMetadata(data: ByteArray): Metadata {
        var encryptType = 0
        var encLen = 0
        var end = data.size
        for (i in data.indices) {
            if (data[i].toInt() == 0) {
                end = i
                break
            }
        }
        val text = String(data, 0, end, Charsets.ISO_8859_1)
        for (token in text.split(';')) {
            // 原实现用 strtok 按 ';' 和 '=' 切分，恰好两段才处理
            val parts = token.split('=')
            if (parts.size != 2) continue
            val value = atoi(parts[1])
            when (parts[0]) {
                "EncLen", "ENC:EncLen" -> encLen = value
                "EncryptType", "ENC:EncryptType" -> encryptType = value
            }
        }
        return Metadata(encryptType, encLen)
    }

    /** 与原 C 代码 atoi 相近：跳过前导空白，读取可选符号和数字。 */
    private fun atoi(raw: String): Int {
        var i = 0
        while (i < raw.length && raw[i].isWhitespace()) i++
        var sign = 1
        if (i < raw.length && (raw[i] == '+' || raw[i] == '-')) {
            if (raw[i] == '-') sign = -1
            i++
        }
        var value = 0L
        while (i < raw.length) {
            val digit = raw[i].code - '0'.code
            if (digit !in 0..9) break
            value = value * 10 + digit
            if (value > Int.MAX_VALUE) {
                value = Int.MAX_VALUE.toLong()
                break
            }
            i++
        }
        return (sign * value).toInt()
    }

    /**
     * 在 PES 包（2 字节 PES_packet_length 之后的数据）中定位负载起点。
     * 对应原 mpegps_read_pes_header + mpegps_read_packet 对头的处理。
     * 返回 null 表示头部不规范，原样复制不动。
     */
    private fun parsePes(data: ByteArray, sidIn: Int): PesPayload? {
        var pos = 0
        var len = data.size
        var sid = sidIn
        var rawAc3 = false

        if (sidIn != 0xBF) {
            var c = 0
            while (true) {
                if (len < 1) return null
                c = data[pos].toInt() and 0xFF
                pos++
                len--
                if (c != 0xFF) break
            }
            if ((c and 0xC0) == 0x40) {
                // MPEG-1: buffer scale & size
                if (len < 2) return null
                pos += 2
                c = data[pos - 1].toInt() and 0xFF
                len -= 2
            }
            if ((c and 0xE0) == 0x20) {
                // MPEG-1 PES 头（5 字节 PTS，可选 5 字节 DTS）
                if (len < 4) return null
                pos += 4
                len -= 4
                if ((c and 0x10) != 0) {
                    if (len < 5) return null
                    pos += 5
                    len -= 5
                }
            } else if ((c and 0xC0) == 0x80) {
                // MPEG-2 PES 头：flags + header_data_length + 可选头
                if (len < 2) return null
                val headerLen = data[pos + 1].toInt() and 0xFF
                pos += 2
                len -= 2
                if (headerLen > len) return null
                pos += headerLen
                len -= headerLen
            } else if (c != 0x0F) {
                return null
            }
        }

        if (sid == 0xBD) {
            // PRIVATE_STREAM_1：首个负载字节是子流 id
            if (len < 1) return null
            val sub = data[pos].toInt() and 0xFF
            if (sub == 0x0B) {
                if (len < 2) return null
                val second = data[pos + 1].toInt() and 0xFF
                if (second == 0x77) {
                    // AC-3 同步字 0x0B77
                    sid = 0x80
                    rawAc3 = true
                } else {
                    pos += 1 // 消掉 0x0B，回退第二个字节
                }
            } else {
                sid = sub
                pos += 1
                len -= 1
            }
        }

        // mpegps_read_packet 在读取 payload 前对 0x80..0xCF 的额外跳过
        if (sid in 0x80..0xCF) {
            if (len < 4) return null
            if (!rawAc3) {
                pos += 3
                len -= 3
                if (sid in 0xB0..0xBF) {
                    pos += 1
                    len -= 1
                }
            }
        }
        if (len < 0 || pos + len > data.size) return null
        return PesPayload(pos, len)
    }

    private class Reader(private val input: InputStream) {
        private val buf = ByteArray(BUFFER_SIZE)
        private var pos = 0
        private var limit = 0

        private fun fill(): Boolean {
            if (pos < limit) return true
            while (true) {
                val n = input.read(buf)
                if (n < 0) return false
                if (n == 0) continue
                pos = 0
                limit = n
                return true
            }
        }

        fun readByte(): Int {
            if (!fill()) return -1
            return buf[pos++].toInt() and 0xFF
        }

        fun readFully(n: Int): ByteArray? {
            if (n == 0) return ByteArray(0)
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                if (!fill()) return null
                val take = minOf(n - off, limit - pos)
                System.arraycopy(buf, pos, out, off, take)
                pos += take
                off += take
            }
            return out
        }

        fun readUpTo(n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(n)
            var remaining = n
            while (remaining > 0) {
                if (!fill()) break
                val take = minOf(remaining, limit - pos)
                out.write(buf, pos, take)
                pos += take
                remaining -= take
            }
            return out.toByteArray()
        }

        fun copyTo(out: OutputStream) {
            while (fill()) {
                out.write(buf, pos, limit - pos)
                pos = limit
            }
            out.flush()
        }
    }

    /**
     * 从当前流位置开始找下一个 00 00 01 xx 起始码，起始码之前的所有字节原样写入 out。
     * 返回起始码的最后一个字节；流结束返回 null。
     */
    private fun nextStartCode(reader: Reader, out: OutputStream): Int? {
        var a = -1
        var b = -1
        while (true) {
            val c = reader.readByte()
            if (c < 0) {
                if (a >= 0) out.write(a)
                if (b >= 0) out.write(b)
                return null
            }
            if (a == 0 && b == 0 && c == 1) {
                val sid = reader.readByte()
                if (sid < 0) {
                    out.write(0)
                    out.write(0)
                    out.write(1)
                    return null
                }
                return sid
            }
            if (a >= 0) out.write(a)
            a = b
            b = c
        }
    }
}
