package dev.shirox.android

import android.app.Application
import dev.shirox.core.WatchLibrary

/** Sets everything up here rather than in the activity, since Android can bring back the downloads alone. */
class ShiroxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Modules.init(this)
        Settings.init(this)
        TrackMemory.init(this)
        Account.init(this)
        Core.library = WatchLibrary(filesDir.resolve("library.json").path)
        Downloads.init(this)
    }
}
