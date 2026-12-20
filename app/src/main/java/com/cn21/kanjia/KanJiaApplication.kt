package com.cn21.kanjia

import android.app.Application
import com.cn21.kanjia.data.Api
import com.cn21.kanjia.data.DeviceRepository
import com.cn21.kanjia.data.SessionPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(app: Application) {
    val prefs = SessionPrefs(app)
    val api = Api { prefs.token }
    val repository = DeviceRepository(api)
    /** 与界面/Activity 生命周期无关的下载任务，退出播放页后下载仍会继续。 */
    val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

class KanJiaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
