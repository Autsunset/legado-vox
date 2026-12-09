package io.legado.app.help

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object LocalNetworkAccess {

    fun isRequired(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

    fun isGranted(context: Context): Boolean =
        !isRequired() || ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
}

internal fun String.targetsLocalNetwork(): Boolean {
    val address = trim()
    val url = if ("://" in address) address else "http://$address"
    return url.toHttpUrlOrNull()?.host?.isLocalNetworkHost() == true
}

internal fun String.isLocalNetworkHost(): Boolean {
    if (removeSuffix(".").endsWith(".local", ignoreCase = true)) return true
    if (':' in this) {
        val prefix = substringBefore(':').toIntOrNull(16) ?: return false
        return prefix in 0xfc00..0xfdff || prefix in 0xfe80..0xfebf
    }

    val octets = split('.')
    if (octets.size != 4) return false
    val address = octets.map { it.toIntOrNull()?.takeIf { octet -> octet in 0..255 } ?: return false }
    return when (address[0]) {
        10 -> true
        100 -> address[1] in 64..127
        169 -> address[1] == 254
        172 -> address[1] in 16..31
        192 -> address[1] == 168
        else -> false
    }
}
