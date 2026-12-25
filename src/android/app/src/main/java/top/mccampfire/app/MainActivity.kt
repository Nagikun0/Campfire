package top.mccampfire.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeroui.kit.components.HighRefreshRateEffect
import com.zeroui.kit.components.LocalRefreshRatePreference
import com.zeroui.kit.glass.OverlayHost
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.mccampfire.app.data.HomeBackground
import top.mccampfire.app.data.LocaleHelper
import top.mccampfire.app.data.toThemeSettings
import top.mccampfire.app.data.withDefaultAppearance
import top.mccampfire.app.feature.settings.AppController
import top.mccampfire.app.feature.settings.LocalAppController
import top.mccampfire.app.feature.settings.LocalAppearanceExtras
import top.mccampfire.app.feature.settings.LocalMonetEnabled
import top.mccampfire.app.feature.settings.languageOf
import top.mccampfire.app.feature.settings.readDeviceProfile
import top.mccampfire.app.feature.settings.withTier
import top.mccampfire.app.friends.FriendNotifier
import top.mccampfire.app.ui.motion.LookChange

/** Single activity host. */
class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase, languageOf(newBase)))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTarget(intent)
    }

    /** Opens the page a tapped notification stands for. */
    private fun openTarget(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val target = intent.getStringExtra(FriendNotifier.ExtraTarget) ?: return
        (application as CampfireApp).container.friends.openTarget(target)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openTarget(intent)
        val repository = (application as CampfireApp).container.settings
        setContent {
            val settingsState = repository.settings.collectAsStateWithLifecycle()
            val settings = settingsState.value
            val backgroundSeed = remember { mutableIntStateOf(0) }
            LaunchedEffect(settings.homeBackground) {
                backgroundSeed.intValue = withContext(Dispatchers.IO) {
                    HomeBackground.cachedSeed(this@MainActivity, settings.homeBackground)
                }
            }
            HighRefreshRateEffect(settings.extras.refreshRate)
            val controller = remember(repository) {
                AppController(
                    settingsState = settingsState,
                    backgroundSeedState = backgroundSeed,
                    update = repository::update,
                    reset = { repository.update { it.withDefaultAppearance().withTier(readDeviceProfile(this@MainActivity).suggestedTier) } },
                )
            }
            LookChange(settings.toThemeSettings(backgroundSeed.intValue)) { look ->
                ZeroTheme(look) {
                    CompositionLocalProvider(
                        LocalAppController provides controller,
                        LocalAppearanceExtras provides settings.extras,
                        LocalMonetEnabled provides look.dynamicColor,
                        LocalRefreshRatePreference provides settings.extras.refreshRate,
                    ) {
                        OverlayHost {
                            AppRoot(
                                welcomeCompleted = settings.welcomeCompleted,
                                lookChosen = settings.lookChosen,
                                pageTransition = settings.extras.pageTransition,
                            )
                        }
                    }
                }
            }
        }
    }
}
