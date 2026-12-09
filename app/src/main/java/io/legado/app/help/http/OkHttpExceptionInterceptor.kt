package io.legado.app.help.http

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

object OkHttpExceptionInterceptor : Interceptor {

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        try {
            return chain.proceed(request)
        } catch (e: IOException) {
            LocalNetworkBlockedNotifier.onRequestFailed(request.url.host, e)
            throw e
        } catch (e: Throwable) {
            throw IOException(e)
        }
    }

}
