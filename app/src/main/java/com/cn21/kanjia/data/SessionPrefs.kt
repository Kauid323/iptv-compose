package com.cn21.kanjia.data

import android.content.Context
import android.content.SharedPreferences

/** 本地持久化：登录态、宫格槽位、解码方式、轮巡设置。 */
class SessionPrefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("kanjia", Context.MODE_PRIVATE)

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) = sp.edit().putString("token", v).apply()

    var mobile: String
        get() = sp.getString("mobile", "") ?: ""
        set(v) = sp.edit().putString("mobile", v).apply()

    /** 已登录过（即便 token 失效也记住手机号，方便再次登录）。 */
    var hadLogin: Boolean
        get() = sp.getBoolean("had_login", false)
        set(v) = sp.edit().putBoolean("had_login", v).apply()

    var realtimeHardware: Boolean
        get() = sp.getBoolean("realtime_hw", true)
        set(v) = sp.edit().putBoolean("realtime_hw", v).apply()

    var cloudHardware: Boolean
        get() = sp.getBoolean("cloud_hw", true)
        set(v) = sp.edit().putBoolean("cloud_hw", v).apply()

    var cloudDate: String
        get() = sp.getString("cloud_date", "") ?: ""
        set(v) = sp.edit().putString("cloud_date", v).apply()

    var cloudDevice: String
        get() = sp.getString("cloud_device", "") ?: ""
        set(v) = sp.edit().putString("cloud_device", v).apply()

    var monitorDevice: String
        get() = sp.getString("monitor_device", "") ?: ""
        set(v) = sp.edit().putString("monitor_device", v).apply()

    var patrolInterval: Int
        get() = sp.getInt("patrol_interval", 30)
        set(v) = sp.edit().putInt("patrol_interval", v).apply()

    var patrolDevices: List<String>
        get() = sp.getString("patrol_devices", "")?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = sp.edit().putString("patrol_devices", v.joinToString(",")).apply()

    /** 四个宫格槽位，空位保留空字符串。 */
    var slots: List<String>
        get() {
            val raw = sp.getString("slots", "") ?: ""
            val list = raw.split(",")
            return (0 until SLOT_COUNT).map { list.getOrNull(it) ?: "" }
        }
        set(v) = sp.edit().putString("slots", v.take(SLOT_COUNT).joinToString(",")).apply()

    var quality: String
        get() = sp.getString("quality", "1") ?: "1"
        set(v) = sp.edit().putString("quality", v).apply()

    fun clearLogin() {
        sp.edit().remove("token").remove("mobile").apply()
    }

    companion object {
        const val SLOT_COUNT = 4
    }
}
