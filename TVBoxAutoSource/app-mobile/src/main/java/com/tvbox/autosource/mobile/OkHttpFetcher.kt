package com.tvbox.autosource.mobile

import com.tvbox.autosource.core.HttpFetcher
import com.tvbox.autosource.core.HttpResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 用 OkHttp 实现 core 的 HttpFetcher 抽象 */
class OkHttpFetcher : HttpFetcher {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    override suspend fun get(url: String, timeoutMs: Int): HttpResponse =
        withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string()
                    HttpResponse(resp.code, body, System.currentTimeMillis() - t0)
                }
            }.getOrElse { e ->
                HttpResponse(-1, null, System.currentTimeMillis() - t0, e.message)
            }
        }

    override suspend fun probe(url: String, timeoutMs: Int): HttpResponse =
        withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", UA).head().build()
                client.newCall(req).execute().use { resp ->
                    HttpResponse(resp.code, null, System.currentTimeMillis() - t0)
                }
            }.getOrElse { e ->
                HttpResponse(-1, null, System.currentTimeMillis() - t0, e.message)
            }
        }

    companion object { private const val UA = "TVBoxAutoSource/1.0 (Android)" }
}
