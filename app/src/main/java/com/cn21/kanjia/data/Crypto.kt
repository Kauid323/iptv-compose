package com.cn21.kanjia.data

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 与原“天翼看家”客户端一致的加密工具。
 * - 新协议：XXTEA + SHA1 签名
 * - 旧协议：AES/CBC + SHA1 签名
 */
object Crypto {
    const val APP_KEY = "8135869954"
    const val SECRET = "nrojDbprTLk0CFE3tiZwWHC1XsQgawf7"
    const val AES_IV = "tiZwWHC1XsQgawf7"
    const val API_VERSION = "v1.1"
    const val CLIENT_TYPE = "3"
    const val OLD_VERSION = "1.0"
    const val OLD_CLIENT_TYPE = "2000"

    private val HEX = "0123456789abcdef".toCharArray()

    fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    fun fromHex(hex: String): ByteArray {
        val s = hex.trim()
        require(s.length % 2 == 0) { "无效的十六进制数据" }
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(s[i * 2], 16) shl 4) or Character.digit(s[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    fun md5Hex(text: String): String =
        toHex(MessageDigest.getInstance("MD5").digest(text.toByteArray(StandardCharsets.UTF_8)))

    fun sha1Hex(text: String): String =
        toHex(MessageDigest.getInstance("SHA-1").digest(text.toByteArray(StandardCharsets.UTF_8)))

    /** 原客户端 HmacSHATool：key 为密钥，data 为待签名串；输出大写十六进制。 */
    fun hmacSha256Hex(data: String, key: String, upper: Boolean = true): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val hex = toHex(mac.doFinal(data.toByteArray(StandardCharsets.UTF_8)))
        return if (upper) hex.uppercase() else hex
    }

    // ---------------------------------------------------------------------
    // XXTEA (与原客户端 a/d/a/c/a0/h.java 一致：小端 word，包含长度)
    // ---------------------------------------------------------------------

    private fun toInts(data: ByteArray, includeLength: Boolean): IntArray {
        val n = (data.size + 3) / 4
        val out = IntArray(if (includeLength) n + 1 else n)
        for (i in data.indices) {
            out[i ushr 2] = out[i ushr 2] or ((data[i].toInt() and 0xFF) shl ((i and 3) shl 3))
        }
        if (includeLength) out[n] = data.size
        return out
    }

    private fun fromInts(words: IntArray, includeLength: Boolean): ByteArray {
        val length = words.size shl 2
        val n = if (includeLength) words[words.size - 1] else length
        require(!includeLength || (n in 0..length)) { "XXTEA 数据长度无效" }
        val out = ByteArray(n)
        for (i in 0 until n) {
            out[i] = (words[i ushr 2] ushr ((i and 3) shl 3)).toByte()
        }
        return out
    }

    private fun keyWords(key: ByteArray): IntArray {
        val k = toInts(key, false)
        return if (k.size >= 4) k.copyOf(4) else k.copyOf(4)
    }

    private fun xxteaEncrypt(data: ByteArray, key: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val v = toInts(data, true)
        val k = keyWords(key)
        val n = v.size - 1
        var z = v[n]
        var sum = 0
        var q = 6 + 52 / (n + 1)
        while (q-- > 0) {
            sum += DELTA
            val e = (sum ushr 2) and 3
            var p = 0
            while (p < n) {
                val y = v[p + 1]
                v[p] += (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                        ((sum xor y) + (k[(p and 3) xor e] xor z))
                z = v[p]
                p++
            }
            val y = v[0]
            v[n] += (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                    ((sum xor y) + (k[(n and 3) xor e] xor z))
            z = v[n]
        }
        return fromInts(v, false)
    }

    private fun xxteaDecrypt(data: ByteArray, key: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val v = toInts(data, false)
        val k = keyWords(key)
        val n = v.size - 1
        require(n >= 1) { "XXTEA 数据过短" }
        var y = v[0]
        var sum = DELTA * (6 + 52 / (n + 1))
        while (sum != 0) {
            val e = (sum ushr 2) and 3
            var p = n
            while (p > 0) {
                val z = v[p - 1]
                v[p] -= (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                        ((sum xor y) + (k[(p and 3) xor e] xor z))
                y = v[p]
                p--
            }
            val z = v[n]
            v[0] -= (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor
                    ((sum xor y) + (k[e] xor z))
            y = v[0]
            sum -= DELTA
        }
        return fromInts(v, true)
    }

    private const val DELTA = -0x61C88647 // 0x9E3779B9 as signed Int

    fun xxteaEncryptString(text: String, key: String = SECRET): String =
        toHex(xxteaEncrypt(text.toByteArray(StandardCharsets.UTF_8), key.toByteArray(StandardCharsets.UTF_8)))

    fun xxteaDecryptString(hex: String, key: String = SECRET): String {
        val bytes = if (hex.length % 2 == 0 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            fromHex(hex)
        } else {
            Base64.decode(hex, Base64.DEFAULT)
        }
        return String(xxteaDecrypt(bytes, key.toByteArray(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)
    }

    // ---------------------------------------------------------------------
    // AES/CBC/PKCS5Padding
    // ---------------------------------------------------------------------

    fun aesEncryptHex(text: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keySpec = SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)))
        return toHex(cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8)))
    }

    fun aesDecrypt(cipherText: String, key: String, iv: String, hexInput: Boolean = true): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keySpec = SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)))
        val data = if (hexInput) {
            runCatching { fromHex(cipherText) }.getOrElse { Base64.decode(cipherText, Base64.DEFAULT) }
        } else {
            Base64.decode(cipherText, Base64.DEFAULT)
        }
        return String(cipher.doFinal(data), StandardCharsets.UTF_8)
    }

    /** 解密接口返回的 accessToken（XXTEA，hex）。失败时退回原始值。 */
    fun decryptToken(raw: String): String {
        if (raw.isBlank()) return raw
        return runCatching {
            val plain = xxteaDecryptString(raw)
            if (plain.isBlank() || plain.any { it.code < 0x20 || it.code == 0x7F }) raw else plain
        }.getOrDefault(raw)
    }

    /**
     * 云回看 privateKey 形如 AES("xxx:key:iv")。
     * 返回 (key, iv)，无法解析时返回 null。
     */
    fun parsePrivateKey(privateKey: String?): Pair<String, String>? {
        if (privateKey.isNullOrBlank()) return null
        return runCatching {
            val plain = aesDecrypt(privateKey, SECRET, AES_IV, hexInput = privateKey.length % 2 == 0)
            val parts = plain.split(":")
            if (parts.size >= 3 && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                parts[1] to parts[2]
            } else null
        }.getOrNull()
    }

    fun aesKeyBytes(raw: String): ByteArray {
        val s = raw.trim()
        if (s.length == 16 || s.length == 24 || s.length == 32) {
            return s.toByteArray(StandardCharsets.UTF_8)
        }
        if (s.length % 2 == 0 && s.length in 32..64 && s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            return fromHex(s)
        }
        return MessageDigest.getInstance("MD5").digest(s.toByteArray(StandardCharsets.UTF_8))
    }

    fun aesIvBytes(raw: String): ByteArray {
        val s = raw.trim()
        val bytes = if (s.length == 16) {
            s.toByteArray(StandardCharsets.UTF_8)
        } else if (s.length % 2 == 0 && s.length in 32..64 && s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            fromHex(s)
        } else {
            s.toByteArray(StandardCharsets.UTF_8)
        }
        return when {
            bytes.size == 16 -> bytes
            bytes.size > 16 -> bytes.copyOf(16)
            else -> bytes.copyOf(16)
        }
    }
}
