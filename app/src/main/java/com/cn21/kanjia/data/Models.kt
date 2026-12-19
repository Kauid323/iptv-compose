package com.cn21.kanjia.data

import kotlinx.serialization.Serializable

@Serializable
data class QrCodeDto(
    val result: Int = -1,
    val msg: String? = null,
    val uuid: String? = null,
    val encryuuid: String? = null,
    val qrCodeImage: String? = null,
)

@Serializable
data class TokenDto(
    val accessToken: String? = null,
    val atExpiresIn: Long? = null,
    val mobile: String? = null,
    val openId: String? = null,
    val mobileName: String? = null,
)

@Serializable
data class LoginDto(
    val result: Int = -1,
    val msg: String? = null,
    val code: Int? = null,
    val MSG: String? = null,
    val data: TokenDto? = null,
    val accessToken: String? = null,
    val mobileName: String? = null,
    val mobile: String? = null,
    val openId: String? = null,
)

@Serializable
data class SimpleDto(
    val result: Int? = null,
    val code: Int? = null,
    val msg: String? = null,
    val MSG: String? = null,
    val CODE: String? = null,
)

@Serializable
data class FeatureSetDto(
    val ptzFlag: Int = 0,
    val h265Support: Int = 0,
    val mainStreamCode: String? = null,
    val subStreamCode: String? = null,
    val fullHDFlag: Int = 0,
    val deviceModel: String? = null,
    val deviceVersion: String? = null,
    val featureId: String? = null,
)

@Serializable
data class MediaUrlDto(
    val result: Int? = null,
    val code: Int? = null,
    val msg: String? = null,
    val url: String? = null,
    val type: Int? = null,
    val data: MediaUrlDto? = null,
)

@Serializable
data class DeviceDto(
    val deviceCode: String = "",
    val cameraNickName: String? = null,
    val cameraTypeName: String? = null,
    val cameraType: String? = null,
    val deviceStatus: Int? = null,
    val status: Int? = null,
    val deviceType: Int = 0,
    val platform: Int = 1,
    val unitCameraType: String? = null,
    val featureSet: FeatureSetDto? = null,
    val mediaUrl: MediaUrlDto? = null,
    val isNewFwver: String? = null,
    val sdkVersion: Int = 0,
    val cloudActiveStatus: Int = 0,
    val cloudTag: Int = 0,
    val shareFlag: Int = 0,
    val inversionFlag: Int = 0,
)

@Serializable
data class DeviceListDto(
    val code: Int = -1,
    val result: Int? = null,
    val msg: String? = null,
    val MSG: String? = null,
    val data: List<DeviceDto>? = null,
)

@Serializable
data class DeviceStatusItem(
    val uid: String? = null,
    val status: String? = null,
    val isNewFwver: String? = null,
    val sdkVersion: Int = 0,
)

@Serializable
data class DeviceStatusResDto(
    val code: Int = -1,
    val msg: String? = null,
    val data: List<DeviceStatusItem>? = null,
)

@Serializable
data class CloudFileDto(
    val id: String = "",
    val name: String = "",
    val iconUrl: String? = null,
    val size: Long = 0,
    val createDate: String? = null,
    val lastOpTime: String? = null,
)

@Serializable
data class CloudFileResDto(
    val code: Int = -1,
    val msg: String? = null,
    val data: List<CloudFileDto>? = null,
)

@Serializable
data class HxCloudFileDto(
    val fileId: String = "",
    val fileName: String = "",
    val fileSize: Long = 0,
    val startTime: String? = null,
    val endTime: String? = null,
    val fileUrl: String? = null,
    val pictureUrl: String? = null,
)

@Serializable
data class HxCloudFileResDto(
    val code: Int = -1,
    val msg: String? = null,
    val data: List<HxCloudFileDto>? = null,
)

@Serializable
data class CloudUrlDto(
    val code: Int? = null,
    val result: Int? = null,
    val msg: String? = null,
    val url: String? = null,
    val privateKey: String? = null,
    val fileDownloadUrl: String? = null,
    val data: CloudUrlDto? = null,
)

@Serializable
data class UpdateCheckDto(
    val code: String? = null,
    val version: String? = null,
    val versionCode: Int = 0,
    val url: String? = null,
    val md5: String? = null,
    val msg: String? = null,
    val remarks: String? = null,
    val forceFlage: Int = 0,
    val id: Int = 0,
    val updateTime: String? = null,
)

/** 界面使用的设备模型。 */
data class Device(
    val code: String,
    val name: String,
    val online: Boolean,
    val legacy: Boolean,
    val ptz: Boolean,
    val raw: DeviceDto,
)

/** 云回看录像条目。 */
data class CloudClip(
    val id: String,
    val name: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val hx: Boolean = false,
    val hxDirectUrl: String? = null,
)

/** 云回看播放信息。url 为加密/明文地址，key/iv 为空表示明文。 */
data class CloudPlayback(
    val url: String,
    val privateKey: String? = null,
)

sealed class QrPollResult {
    data object Waiting : QrPollResult()
    data object Expired : QrPollResult()
    data class Success(val token: String) : QrPollResult()
}
