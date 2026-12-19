package com.cn21.kanjia.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** 设备与取流逻辑。 */
class DeviceRepository(private val api: Api) {

    suspend fun loadDevices(token: String): List<Device> = coroutineScope {
        val newJob = async { runCatching { api.getDeviceList(token, "0") }.getOrNull() }
        val oldJob = async { runCatching { api.getDeviceList(token, "1") }.getOrNull() }
        val newRes = newJob.await()
        val oldRes = oldJob.await()
        val devices = ArrayList<Device>()
        val seen = HashSet<String>()
        fun add(list: List<DeviceDto>?, legacy: Boolean) {
            list?.forEach { dto ->
                if (dto.deviceCode.isBlank() || !seen.add(dto.deviceCode)) return@forEach
                devices += dto.toDevice(legacy)
            }
        }
        add(newRes?.data, legacy = false)
        add(oldRes?.data, legacy = true)
        if (devices.isEmpty()) {
            val newOk = newRes?.code == 0 || newRes?.result == 0
            val oldOk = oldRes?.code == 0 || oldRes?.result == 0
            if (!newOk && !oldOk) {
                val error = newRes?.msg ?: oldRes?.msg
                if (error != null) throw ApiException(error)
            }
        }
        devices
    }

    suspend fun refreshStatuses(token: String, devices: List<Device>): List<Device> {
        if (devices.isEmpty()) return devices
        val statuses = runCatching {
            api.getDeviceStatus(token, devices.map { it.code })
        }.getOrNull().orEmpty()
        if (statuses.isEmpty()) return devices
        val map = statuses.associateBy { it.uid ?: "" }
        return devices.map { device ->
            val st = map[device.code]
            val online = when (st?.status) {
                "1" -> true
                "0" -> false
                else -> device.online
            }
            device.copy(online = online)
        }
    }

    /**
     * 取实时流地址。清晰度：1=高清，0=标清；失败时尝试另一个清晰度。
     */
    suspend fun resolveStream(token: String, device: Device, quality: String): String {
        val candidates = if (quality == "0") listOf("0", "1") else listOf("1", "0")
        var lastError: String? = null
        for (type in candidates) {
            val result = runCatching { api.getMediaUrl(token, device.code, type) }
                .getOrElse { e ->
                    lastError = e.message
                    null
                } ?: continue
            val url = result.url ?: result.data?.url
            if (!url.isNullOrBlank()) return url
            val code = result.result ?: result.code
            if (code != null) lastError = when (code) {
                50082 -> "设备流媒体服务暂不可用，请稍后重试"
                50021 -> "登录已失效，请重新登录"
                else -> "获取视频地址失败（$code）"
            }
        }
        val fallback = device.raw.mediaUrl?.url
        if (!fallback.isNullOrBlank()) return fallback
        throw ApiException(lastError ?: "获取视频地址失败")
    }

    suspend fun sendPtz(token: String, device: Device, direction: PtzDirection) {
        val action = if (device.raw.unitCameraType == "1") {
            when (direction) {
                PtzDirection.UP -> "1"
                PtzDirection.DOWN -> "2"
                PtzDirection.LEFT -> "3"
                PtzDirection.RIGHT -> "4"
            }
        } else {
            when (direction) {
                PtzDirection.UP -> "001"
                PtzDirection.DOWN -> "002"
                PtzDirection.LEFT -> "003"
                PtzDirection.RIGHT -> "004"
            }
        }
        api.ptz(token, device, action)
    }

    private fun DeviceDto.toDevice(legacy: Boolean): Device {
        val status = deviceStatus ?: status
        val name = cameraNickName?.takeIf { it.isNotBlank() }
            ?: cameraTypeName?.takeIf { it.isNotBlank() }
            ?: deviceCode
        val ptzSupport = featureSet?.ptzFlag == 1 ||
                (!unitCameraType.isNullOrBlank() && featureSet == null)
        return Device(
            code = deviceCode,
            name = name,
            online = status == 1,
            legacy = legacy,
            ptz = ptzSupport,
            raw = this
        )
    }
}

enum class PtzDirection { UP, DOWN, LEFT, RIGHT }
