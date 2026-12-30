package com.tvbox.autosource.mobile

import com.tvbox.autosource.core.FetchResult
import com.tvbox.autosource.core.HttpFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class OkHttpFetcher : HttpFetcher {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    override suspend fun get(url: String, timeoutMs: Int): FetchResult =
        withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", UA).build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string()
                    FetchResult(resp.code, body, System.currentTimeMillis() - t0)
                }
            }.getOrElse { e ->
                FetchResult(-1, null, System.currentTimeMillis() - t0, e.message)
            }
        }

    companion object { private const val UA = "TVBox/1.0 (Linux;Android)" }
}
