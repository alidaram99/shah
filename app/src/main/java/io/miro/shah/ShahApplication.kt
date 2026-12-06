package io.miro.shah

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process

/** Creates the one [AppContainer]. Screens reach it with `AppContainer.from(context)`. */
class ShahApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // The engine runs in its own ":stockfish" process, which also creates this Application: start-up work
        // (scheduling background analysis) belongs to the main process only.
        if (isMainProcess()) container.onAppStart()
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else (getSystemService(ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }?.processName
        return name == null || name == packageName
    }
}
