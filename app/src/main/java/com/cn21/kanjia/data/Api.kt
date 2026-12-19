package com.cn21.kanjia.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class ApiException(message: String, val bizCode: Int? = null) : Exception(message)

/**
 * 天翼看家接口。
 * 新协议（q.b 风格）：业务参数 + appVersion/osVersion/mobileBrand/mobileModel/timestamp，
 *   XXTEA 加密为 params，签名 HmacSHA256(secret, params + appId + version + clientType) 大写。
 * 旧协议（UNParamsUtils）：AES-256-CBC 加密 accessToken&data，表单方式提交。
 */
class Api(private val tokenProvider: () -> String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    // ------------------------------------------------------------------
    // sign / encrypt
    // ------------------------------------------------------------------

    private fun newForm(params: Map<String, String>, tokenHeaders: Boolean = false): FormBody {
        val map = LinkedHashMap<String, String>()
        if (tokenHeaders) {
            val nonce = UUID.randomUUID().toString()
            val cur = System.currentTimeMillis() / 1000
            map["AppKey"] = Crypto.APP_KEY
            map["Nonce"] = nonce
            map["CurTime"] = cur.toString()
            map["CheckNum"] = Crypto.sha1Hex(nonce + Crypto.SECRET + cur).lowercase()
            map["Token"] = tokenProvider()
        } else {
            map["appVersion"] = ""
            map["osVersion"] = Build.VERSION.SDK_INT.toString()
            map["mobileBrand"] = Build.BRAND ?: ""
            map["mobileModel"] = Build.MODEL ?: ""
            map["timestamp"] = System.currentTimeMillis().toString()
        }
        map.putAll(params)
        val plain = map.entries.joinToString("&") { "${it.key}=${it.value}" }
        val encrypted = Crypto.xxteaEncryptString(plain)
        val signature = Crypto.hmacSha256Hex(
            encrypted + Crypto.APP_KEY + Crypto.API_VERSION + Crypto.CLIENT_TYPE,
            Crypto.SECRET,
            upper = true
        )
        return FormBody.Builder()
            .add("signature", signature)
            .add("params", encrypted)
            .add("appId", Crypto.APP_KEY)
            .add("version", Crypto.API_VERSION)
            .add("clientType", Crypto.CLIENT_TYPE)
            .build()
    }

    private fun legacyForm(method: String, data: String, token: String): FormBody {
        val ts = System.currentTimeMillis() / 1000
        val nonce = (1000000000000000L + Random.nextLong(9000000000000000L)).toString()
        val encrypted = Crypto.aesEncryptHex(
            "accessToken=$token&data=$data",
            Crypto.SECRET,
            Crypto.AES_IV
        )
        val toSign = "appKey${Crypto.APP_KEY}clientType${Crypto.OLD_CLIENT_TYPE}method$method" +
                "nonce$nonce" + "params$encrypted" + "timestamp$ts" + "version${Crypto.OLD_VERSION}"
        val signature = Crypto.hmacSha256Hex(toSign, Crypto.SECRET, upper = false)
        return FormBody.Builder()
            .add("method", method)
            .add("appKey", Crypto.APP_KEY)
            .add("clientType", Crypto.OLD_CLIENT_TYPE)
            .add("version", Crypto.OLD_VERSION)
            .add("timestamp", ts.toString())
            .add("nonce", nonce)
            .add("signature", signature)
            .add("params", encrypted)
            .build()
    }

    private fun execute(url: String, form: FormBody): JsonObject = runCatchingBlocking {
        val request = Request.Builder()
            .url(url)
            .post(form)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException("HTTP ${response.code}")
            try {
                json.parseToJsonElement(body).jsonObject
            } catch (e: Exception) {
                throw ApiException("接口返回格式异常")
            }
        }
    }

    private inline fun runCatchingBlocking(block: () -> JsonObject): JsonObject = block()

    private suspend fun postNew(
        path: String,
        params: Map<String, String>,
        tokenHeaders: Boolean = false
    ): JsonObject = withContext(Dispatchers.IO) {
        execute(BASE + path, newForm(params, tokenHeaders))
    }

    private suspend fun postLegacy(path: String, token: String, data: String = ""): JsonObject =
        withContext(Dispatchers.IO) {
            execute(BASE + path, legacyForm(path.substringAfterLast('/'), data, token))
        }

    // ------------------------------------------------------------------
    // 登录
    // ------------------------------------------------------------------

    suspend fun getQrCode(): QrCodeDto {
        val root = postNew("/gw/accountservice/getQrCodeImage", mapOf("size" to "370"))
        return json.decodeFromJsonElement(QrCodeDto.serializer(), root)
    }

    suspend fun pollQrLogin(uuid: String, encryuuid: String): QrPollResult {
        val root = postNew("/gw/accountservice/qrLoginSubmit", mapOf("uuid" to uuid, "encryuuid" to encryuuid))
        val code = root.int("result") ?: root.int("code") ?: -1
        val token = tokenFrom(root)
        if (token != null && (code == 0 || root.int("code") == 0)) return QrPollResult.Success(token)
        return when (code) {
            50021, 50022 -> QrPollResult.Expired
            else -> QrPollResult.Waiting
        }
    }

    suspend fun sendLoginCode(mobile: String): SimpleDto {
        val root = postNew("/gw/accountservice/sendLoginCode", mapOf("mobile" to mobile))
        return json.decodeFromJsonElement(SimpleDto.serializer(), root)
    }

    suspend fun smsLoginSubmit(mobile: String, smsCode: String): LoginDto {
        val root = postNew("/gw/accountservice/smsLoginSubmit", mapOf("mobile" to mobile, "smsCode" to smsCode))
        val token = tokenFrom(root)
        val code = root.int("result") ?: root.int("code") ?: -1
        val dto = runCatching { json.decodeFromJsonElement(LoginDto.serializer(), root) }
            .getOrElse { LoginDto(result = code) }
        return if (token != null && (code == 0 || root.int("code") == 0)) {
            // 保留 data 里的 mobile 等字段，只把 accessToken 换成解密后的值
            dto.copy(
                result = 0,
                data = (dto.data ?: TokenDto()).copy(accessToken = token)
            )
        } else if (code == 0) {
            dto.copy(result = -1, msg = dto.msg ?: "登录响应缺少访问令牌")
        } else {
            dto.copy(result = code)
        }
    }

    suspend fun getUserInfo(token: String): String? {
        val root = postNew("/gw/accountservice/getUserInfo", mapOf("accessToken" to token))
        val ok = (root.int("result") ?: root.int("code")) == 0
        if (!ok) return null
        val name = root.str("mobileName") ?: root.obj("data")?.str("mobileName")
        return name?.takeIf { it.isNotBlank() }
    }

    private fun tokenFrom(root: JsonObject): String? {
        val raw = root.obj("data")?.str("accessToken")
            ?: root.str("accessToken")
            ?: root.obj("data")?.str("token")
            ?: return null
        if (raw.isBlank()) return null
        return Crypto.decryptToken(raw)
    }

    // ------------------------------------------------------------------
    // 设备
    // ------------------------------------------------------------------

    suspend fun getDeviceList(token: String, platform: String): DeviceListDto {
        val root = if (platform == "1") {
            postLegacy("/app2/ehome/device/e_getDeviceList", token, "")
        } else {
            postNew("/app/share/device/getDeviceList", mapOf("accessToken" to token))
        }
        return runCatching { json.decodeFromJsonElement(DeviceListDto.serializer(), root) }
            .getOrElse { DeviceListDto(code = root.int("code") ?: -1, msg = root.str("msg")) }
    }

    suspend fun getDeviceStatus(token: String, codes: List<String>): List<DeviceStatusItem> {
        if (codes.isEmpty()) return emptyList()
        val data = "{\"uid\":\"${codes.joinToString(",")}\"}"
        val root = postLegacy("/app2/ehome/device/batchGetDeviceStatus", token, data)
        return root.arr("data")?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            DeviceStatusItem(
                uid = o.str("uid"),
                status = o.str("status"),
                isNewFwver = o.str("isNewFwver"),
                sdkVersion = o.int("sdkVersion") ?: 0
            )
        } ?: emptyList()
    }

    suspend fun getAbility(token: String, device: Device): FeatureSetDto? {
        val featureSet = "[\"h265Support\",\"mainStreamCode\",\"subStreamCode\"]"
        val root = postNew(
            "/app/v2/common/getDeviceAbilitySwitch",
            mapOf(
                "accessToken" to token,
                "deviceCode" to device.code,
                "deviceType" to device.raw.deviceType.toString(),
                "featureSet" to featureSet
            )
        )
        val data = root.obj("data") ?: return null
        val feature = data.obj("featureSet") ?: data
        return runCatching { json.decodeFromJsonElement(FeatureSetDto.serializer(), feature) }.getOrNull()
    }

    suspend fun getMediaUrl(token: String, deviceCode: String, mediaType: String): MediaUrlDto {
        val root = postNew(
            "/gw/accountservice/getDeviceMediaUrl",
            mapOf("accessToken" to token, "deviceCode" to deviceCode, "mediaType" to mediaType)
        )
        return json.decodeFromJsonElement(MediaUrlDto.serializer(), root)
    }

    // ------------------------------------------------------------------
    // 云回看
    // ------------------------------------------------------------------

    suspend fun getCloudFolderList(token: String, device: Device): JsonObject {
        val root = if (device.legacy) {
            val data = "{\"deviceCode\":\"${device.code}\"}"
            postLegacy("/app2/ehome/cloud/e_getCloudFolderList", token, data)
        } else {
            postNew(
                "/app/v2/cloud/getCloudFolderList",
                mapOf(
                    "accessToken" to token,
                    "deviceCode" to device.code,
                    "reqId" to UUID.randomUUID().toString(),
                    "phoneId" to ""
                )
            )
        }
        return root
    }

    suspend fun getCloudFiles(token: String, device: Device, date: String): List<CloudClip> {
        if (device.legacy) {
            val data = "{\"deviceCode\":\"${device.code}\",\"path\":\"$date\",\"orderBy\":\"1\",\"phoneId\":\"\"}"
            val root = postLegacy("/app2/ehome/device/e_getFileList", token, data)
            return root.arr("data")?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o.str("id") ?: o.str("fileId") ?: return@mapNotNull null
                CloudClip(
                    id = id,
                    name = o.str("name") ?: o.str("fileName") ?: id,
                    date = date,
                    startTime = o.str("createDate") ?: o.str("startTime") ?: "",
                    endTime = o.str("lastOpTime") ?: o.str("endTime") ?: ""
                )
            } ?: emptyList()
        }

        val root = postNew(
            "/app/device/getFileList",
            mapOf(
                "accessToken" to token,
                "deviceCode" to device.code,
                "path" to date,
                "orderBy" to "1",
                "phoneId" to ""
            )
        )
        val list = root.arr("data")?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: o.str("fileId") ?: return@mapNotNull null
            CloudClip(
                id = id,
                name = o.str("name") ?: o.str("fileName") ?: id,
                date = date,
                startTime = o.str("createDate") ?: o.str("startTime") ?: "",
                endTime = o.str("lastOpTime") ?: o.str("endTime") ?: ""
            )
        } ?: emptyList()
        if (list.isNotEmpty()) return list

        // 部分设备（智慧家庭 HX 系列）走 querySmartHomeYunFile
        return runCatching {
            val hxRoot = postNew(
                "/app/tv/querySmartHomeYunFile",
                mapOf(
                    "accessToken" to token,
                    "deviceCode" to device.code,
                    "path" to date,
                    "orderBy" to "1"
                )
            )
            hxRoot.arr("data")?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o.str("fileId") ?: return@mapNotNull null
                CloudClip(
                    id = id,
                    name = o.str("fileName") ?: id,
                    date = date,
                    startTime = o.str("startTime") ?: "",
                    endTime = o.str("endTime") ?: "",
                    hx = true,
                    hxDirectUrl = o.str("fileUrl")
                )
            } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    suspend fun getCloudPlayback(token: String, device: Device, clip: CloudClip): CloudPlayback {
        if (clip.hx) {
            val root = postNew(
                "/app/tv/getFamilyYunFileDownloadUrl",
                mapOf("accessToken" to token, "deviceCode" to device.code, "fileId" to clip.id)
            )
            val url = root.str("fileDownloadUrl") ?: root.obj("data")?.str("fileDownloadUrl") ?: clip.hxDirectUrl
            if (url.isNullOrBlank()) throw ApiException("录像地址为空")
            return CloudPlayback(url)
        }
        if (device.legacy) {
            val data = "{\"id\":\"${clip.id}\",\"deviceCode\":\"${device.code}\"}"
            val root = postLegacy("/app2/ehome/device/e_getFileUrlById", token, data)
            val url = root.str("url") ?: root.obj("data")?.str("url") ?: throw ApiException("录像地址为空")
            val key = root.str("privateKey") ?: root.obj("data")?.str("privateKey")
            return CloudPlayback(url, key)
        }
        val root = postNew(
            "/app/device/getFileUrlById",
            mapOf("accessToken" to token, "deviceCode" to device.code, "id" to clip.id)
        )
        val url = root.str("url") ?: root.obj("data")?.str("url") ?: throw ApiException("录像地址为空")
        val key = root.str("privateKey") ?: root.obj("data")?.str("privateKey")
        return CloudPlayback(url, key)
    }

    // ------------------------------------------------------------------
    // PTZ
    // ------------------------------------------------------------------

    suspend fun ptz(token: String, device: Device, action: String) {
        if (device.legacy) {
            val data = "{\"deviceCode\":\"${device.code}\",\"action\":\"$action\"}"
            postLegacy("/app2/sigtran/ZJ_ExecutePTZ", token, data)
        } else {
            postNew(
                "/app/device/deviceControl",
                mapOf("accessToken" to token, "action" to action, "deviceCode" to device.code)
            )
        }
    }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.obj(key: String): JsonObject? =
        this[key] as? JsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        this[key] as? JsonArray

    companion object {
        const val BASE = "https://ehome.21cn.com"
    }
}
