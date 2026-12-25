package top.mccampfire.app.feature.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest

/** Requests that a top-level tab scrolls back to its top. */
object TabScrollRequests {
    private val mutable = MutableSharedFlow<MainTab>(extraBufferCapacity = 1)

    val requests: SharedFlow<MainTab> = mutable

    fun request(tab: MainTab) {
        mutable.tryEmit(tab)
    }
}

/** Runs [action] each time [tab] is asked to scroll back to its top. */
@Composable
fun ScrollToTopEffect(tab: MainTab, action: suspend () -> Unit) {
    val current by rememberUpdatedState(action)
    LaunchedEffect(tab) {
        TabScrollRequests.requests.collectLatest { if (it == tab) current() }
    }
}
