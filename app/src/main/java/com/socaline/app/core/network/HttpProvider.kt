package com.socaline.app.core.network

import android.content.Context
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Единый OkHttpClient для всего приложения с общим ConnectionPool и HTTP-кэшем,
 * а также защитой от небезопасных редиректов на HTTP или приватные/локальные адреса.
 */
object HttpProvider {
    @Volatile
    private var cached: OkHttpClient? = null

    private val safePublicDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val filtered = addresses.filter { UrlValidator.isSafePublicAddress(it) }
            if (filtered.isEmpty()) {
                throw UnknownHostException("Blocked unsafe resolved address for $hostname")
            }
            return filtered
        }
    }

    fun client(context: Context): OkHttpClient = cached ?: synchronized(this) {
        cached ?: OkHttpClient.Builder()
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 10
            })
            .dns(safePublicDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val url = chain.request().url
                if (!url.isHttps || !UrlValidator.isSafePublicHost(url.host)) {
                    throw IOException("Blocked unsafe network request to ${url.scheme}://${url.host}")
                }
                chain.proceed(chain.request())
            }
            // Перф: 32 МБ HTTP-кэша — повторные просмотры профиля/плейлиста/поиска
            // отдаются из кэша без похода в сеть.
            .cache(Cache(File(context.applicationContext.cacheDir, "okhttp_cache"), 32L * 1024 * 1024))
            .build()
            .also { cached = it }
    }
}
