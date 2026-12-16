package safeguard.app

import android.app.Application

class SafeguardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.init(this)
        UpdateJob.schedule(this)
    }
}
