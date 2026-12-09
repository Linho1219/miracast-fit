package cc.linho.miracastfit

import android.app.Application
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow

class SettingsApp : Application(), XposedServiceHelper.OnServiceListener {
    val service = MutableStateFlow<XposedService?>(null)

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        this.service.value = service
    }

    override fun onServiceDied(service: XposedService) {
        this.service.compareAndSet(service, null)
    }
}

const val MODE_KEY = "miracast_fit_landscape_cover"
const val AUDIO_KEY = "miracast_fit_audio_mode"
