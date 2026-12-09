package io.legado.app.help.http

import android.os.SystemClock
import io.legado.app.help.LocalNetworkAccess
import io.legado.app.help.isLocalNetworkHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import splitties.init.appCtx
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

internal object LocalNetworkBlockedNotifier {

    private const val PROMPT_INTERVAL_MS = 60_000L
    private val _permissionNeeded = MutableStateFlow(false)
    val permissionNeeded = _permissionNeeded.asStateFlow()
    private var nextPromptAt = 0L

    @Synchronized
    fun onRequestFailed(host: String, error: IOException) {
        if (LocalNetworkAccess.isRequired() &&
            SystemClock.elapsedRealtime() >= nextPromptAt &&
            shouldReport(host, error, LocalNetworkAccess.isGranted(appCtx))
        ) {
            _permissionNeeded.value = true
        }
    }

    @Synchronized
    fun consumePermissionRequest(): Boolean {
        if (!_permissionNeeded.value) return false
        nextPromptAt = SystemClock.elapsedRealtime() + PROMPT_INTERVAL_MS
        _permissionNeeded.value = false
        return true
    }

    internal fun shouldReport(host: String, error: IOException, permissionGranted: Boolean): Boolean =
        !permissionGranted && (error is ConnectException || error is SocketTimeoutException) &&
            host.isLocalNetworkHost()
}
