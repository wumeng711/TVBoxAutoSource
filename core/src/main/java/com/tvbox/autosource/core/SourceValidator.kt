package com.tvbox.autosource.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 接口可用性校验器
 * 注意：onEach 为无参回调，每校验完一个就回调一次，调用方自行维护计数，
 * 避免 lambda 参数个数与外层变量冲突导致的编译问题。
 */
class SourceValidator(
    private val timeoutMs: Int = 8000
) {

    data class ValidateResult(
        val source: CandidateSource,
        val reachable: Boolean,
        val latencyMs: Long,
        val sampleCount: Int,
        val note: String = ""
    )

    suspend fun validateAll(
        candidates: List<CandidateSource>,
        concurrency: Int = 12,
        onEach: () -> Unit = {}
    ): List<ValidatedSource> = coroutineScope {
        val sem = Semaphore(concurrency)
        val results = candidates.map { candidate ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val r = validateOne(candidate)
                    onEach()
                    r
                }
            }
        }.awaitAll()

        results.filter { it.reachable && it.sampleCount > 0 }
            .map {
                ValidatedSource(
                    name = it.source.name,
                    url = it.source.url,
                    latencyMs = it.latencyMs,
                    sampleCount = it.sampleCount
                )
            }
            .sortedBy { it.latencyMs }
    }

    suspend fun validateOne(candidate: CandidateSource): ValidateResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            var conn: HttpURLConnection? = null
            try {
                conn = URL(candidate.url).openConnection() as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "Mozilla/5.0")

                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext ValidateResult(candidate, false, 0, 0, "HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val latency = System.currentTimeMillis() - start
                if (body.isBlank()) {
                    return@withContext ValidateResult(candidate, false, latency, 0, "空响应")
                }

                val samples = countSamples(body)
                ValidateResult(candidate, true, latency, samples, "OK")
            } catch (e: Exception) {
                ValidateResult(candidate, false, 0, 0, e.javaClass.simpleName)
            } finally {
                conn?.disconnect()
            }
        }

    private fun countSamples(body: String): Int =
        body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .count()
}
