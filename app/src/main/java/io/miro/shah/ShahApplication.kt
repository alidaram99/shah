package io.miro.shah

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process
import android.content.res.Configuration
import io.miro.shah.feature.share.MomentWidget

/** Creates the one [AppContainer]. Screens reach it with `AppContainer.from(context)`. */
class ShahApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // The engine runs in its own ":stockfish" process, which also creates this Application: start-up work
        // (scheduling background analysis) belongs to the main process only.
        if (isMainProcess()) {
            container.onAppStart()
            MomentWidget.observe(this, container)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isMainProcess()) MomentWidget.refresh()
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else (getSystemService(ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }?.processName
        return name == null || name == packageName
    }
}
