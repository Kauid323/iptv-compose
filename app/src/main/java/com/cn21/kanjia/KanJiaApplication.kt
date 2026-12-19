package com.cn21.kanjia

import android.app.Application
import com.cn21.kanjia.data.Api
import com.cn21.kanjia.data.DeviceRepository
import com.cn21.kanjia.data.SessionPrefs
import org.videolan.libvlc.LibVLC

class AppContainer(app: Application) {
    val prefs = SessionPrefs(app)
    val api = Api { prefs.token }
    val repository = DeviceRepository(api)
    /** VLC 引擎各播放器共用一份，避免四宫格重复初始化原生库。 */
    val libVlc by lazy { LibVLC(app.applicationContext) }
}

class KanJiaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
