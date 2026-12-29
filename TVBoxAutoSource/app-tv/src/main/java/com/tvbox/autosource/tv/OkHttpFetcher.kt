package com.tvbox.autosource.tv

import com.tvbox.autosource.core.HttpFetcher
import com.tvbox.autosource.core.HttpResponse
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class OkHttpFetcher : HttpFetcher {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(false)
        .build()

    override suspend fun get(url: String, timeoutMs: Int): HttpResponse {
        val t0 = System.currentTimeMillis()
        return try {
            val req = okhttp3.Request.Builder().url(url)
                .header("User-Agent", "TVBoxAutoSource/1.0 (Android TV)")
                .build()
            client.newCall(req).execute().use { r ->
                val body = r.body?.string()
                HttpResponse(r.code, body, System.currentTimeMillis() - t0, null)
            }
        } catch (e: Exception) {
            HttpResponse(-1, null, System.currentTimeMillis() - t0, e.message)
        }
    }

    override suspend fun probe(url: String, timeoutMs: Int): HttpResponse {
        val t0 = System.currentTimeMillis()
        return try {
            val req = okhttp3.Request.Builder().url(url)
                .header("User-Agent", "TVBoxAutoSource/1.0 (Android TV)")
                .head()
                .build()
            client.newCall(req).execute().use { r ->
                HttpResponse(r.code, null, System.currentTimeMillis() - t0, null)
            }
        } catch (e: Exception) {
            HttpResponse(-1, null, System.currentTimeMillis() - t0, e.message)
        }
    }
}
