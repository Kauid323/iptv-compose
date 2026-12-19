package com.cn21.kanjia

import android.app.Application
import com.cn21.kanjia.data.Api
import com.cn21.kanjia.data.DeviceRepository
import com.cn21.kanjia.data.SessionPrefs

class AppContainer(app: Application) {
    val prefs = SessionPrefs(app)
    val api = Api { prefs.token }
    val repository = DeviceRepository(api)
}

class KanJiaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
