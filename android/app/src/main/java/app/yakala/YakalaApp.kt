package app.yakala

import android.app.Application

class YakalaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.start(this)
        Downloads.start(this)
        Feed.start(this)
    }
}
