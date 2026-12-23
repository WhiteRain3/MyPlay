package net.prototux.aare

import android.app.Application

class AareApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        DiagLog.init(this)
        net.prototux.aare.dj.DjCheck.wake(this)
    }

    companion object {
        lateinit var instance: AareApp
            private set
    }
}
