package top.mccampfire.app

import android.net.ConnectivityManager
import android.net.Network
import top.mccampfire.app.data.CampfireService
import top.mccampfire.core.ServiceHttp
import android.app.Activity
import android.app.Application
import android.os.Bundle
import top.mccampfire.app.core.AppContainer
import top.mccampfire.app.data.AccountService
import top.mccampfire.app.data.CrashLogger
import top.mccampfire.app.friends.FriendNotifier
import top.mccampfire.app.friends.MessageService
import top.mccampfire.app.link.LinkService

/** Application entry that owns the dependency container. */
class CampfireApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this, container.settings.settings.value.crashLog)
        LinkService.createChannel(this)
        FriendNotifier.createChannel(this)
        MessageService.createChannel(this)
        if (CampfireService.baseUrl != null) {
            val manager = getSystemService(ConnectivityManager::class.java)
            ServiceHttp.start(CampfireService.baseUrl, getSharedPreferences("network", 0).getInt("route", 0),
                noBackupFilesDir, BuildConfig.DATA_PUBLIC_KEY, manager?.activeNetwork?.networkHandle.toString())
            manager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = ServiceHttp.networkChanged(network.networkHandle.toString())
                override fun onLost(network: Network) = ServiceHttp.networkChanged(manager.activeNetwork?.networkHandle.toString())
            })
        }
        AccountService.restore(this)
        container.friends.start()
        registerActivityLifecycleCallbacks(ScreenWatcher {
            ServiceHttp.visible(it)
            container.friends.setVisible(it)
        })
    }
}

/** Reports whether any page of the app is on screen. */
private class ScreenWatcher(private val changed: (Boolean) -> Unit) : Application.ActivityLifecycleCallbacks {
    private var started = 0

    override fun onActivityStarted(activity: Activity) {
        if (++started == 1) changed(true)
    }

    override fun onActivityStopped(activity: Activity) {
        if (--started == 0) changed(false)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
