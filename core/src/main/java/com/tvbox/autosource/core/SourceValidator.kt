package com.tvbox.autosource.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 接口可用性校验器
 *
 * 约定：
 *  - 构造参数为 [HttpFetcher]，由 Android 层注入 OkHttp 实现（core 为纯 JVM 模块）
 *  - [validateAll] 的 onEach 为【无参】回调，每校验完一个就回调一次；
 *    计数由调用方自行维护，避免 lambda 形参个数与外层变量冲突
 */
class SourceValidator(
    private val http: HttpFetcher
) {

    /** 校验单个接口：连通性 + 类型识别 + 内容统计 */
    suspend fun validateOne(candidate: CandidateSource): ValidatedSource {
        val resp = http.get(candidate.url)
        if (!resp.isSuccess) {
            return ValidatedSource(
                url = candidate.url,
                name = candidate.name,
                type = candidate.hintType,
                valid = false,
                latencyMs = resp.latencyMs,
                failReason = resp.error ?: "HTTP ${resp.code}"
            )
        }

        val body = resp.body.orEmpty()
        if (body.isBlank()) {
            return ValidatedSource(
                url = candidate.url,
                name = candidate.name,
                type = candidate.hintType,
                valid = false,
                latencyMs = resp.latencyMs,
                failReason = "空响应"
            )
        }

        val type = detectType(body, candidate.hintType)
        val siteCount = countSites(body, type)
        val channelCount = countChannels(body, type)
        val valid = siteCount > 0 || channelCount > 0

        return ValidatedSource(
            url = candidate.url,
            name = candidate.name,
            type = type,
            valid = valid,
            latencyMs = resp.latencyMs,
            siteCount = siteCount,
            channelCount = channelCount,
            score = 0.0,
            failReason = if (valid) "" else "无可解析站点/频道",
            fromSeed = candidate.fromSeed,
            checkedAt = System.currentTimeMillis()
        )
    }

    /**
     * 并发校验一批接口
     * @param concurrency 最大并发数，避免同时开太多连接被限流
     * @param onEach 每完成一个回调一次（无参）
     */
    suspend fun validateAll(
        candidates: List<CandidateSource>,
        concurrency: Int = 12,
        onEach: () -> Unit = {}
    ): List<ValidatedSource> = coroutineScope {
        val sem = Semaphore(concurrency)
        candidates.map { candidate ->
            async {
                sem.withPermit {
                    val r = try {
                        validateOne(candidate)
                    } catch (e: Exception) {
                        ValidatedSource(
                            url = candidate.url,
                            name = candidate.name,
                            type = candidate.hintType,
                            valid = false,
                            latencyMs = -1,
                            failReason = e.javaClass.simpleName
                        )
                    }
                    onEach()
                    r
                }
            }
        }.awaitAll()
    }

    /** 识别接口类型：直播源(m3u/频道列表) 或 多仓接口 */
    private fun detectType(body: String, hint: SourceType): SourceType {
        val head = body.take(400)
        return when {
            head.contains("#EXTINF") || head.startsWith("#EXTM3U") -> SourceType.LIVE
            head.contains("[")
                    && (head.contains("tvg-name") || head.contains("group-title")) -> SourceType.LIVE
            hint == SourceType.LIVE -> SourceType.LIVE
            looksLikeJson(body) -> SourceType.MULTI_REPO
            hint == SourceType.MULTI_REPO -> SourceType.MULTI_REPO
            else -> SourceType.UNKNOWN
        }
    }

    /** 统计多仓接口里的站点(仓)数量 */
    private fun countSites(body: String, type: SourceType): Int {
        if (type == SourceType.LIVE) return 0
        val t = body.trim()
        return when {
            t.startsWith("{") -> {
                val keys = listOf("\"sites\"", "\"spider\"", "\"jar\"", "\"feeds\"", "\"lives\"")
                keys.sumOf { k ->
                    val i = t.indexOf(k, ignoreCase = true)
                    if (i < 0) 0 else minOf(braceArrayCount(t, i + k.length), 200)
                }
            }
            t.startsWith("[") -> minOf(braceArrayCount(t, 0), 500)
            else -> t.lineSequence().count { line ->
                val s = line.trim()
                s.isNotEmpty() && !s.startsWith("#") && (s.contains(",") || s.contains("="))
            }
        }
    }

    /** 统计直播源里的频道数量 */
    private fun countChannels(body: String, type: SourceType): Int {
        if (type == SourceType.MULTI_REPO) return 0
        return body.lineSequence().count { it.contains("#EXTINF") }
    }

    private fun looksLikeJson(body: String): Boolean {
        val t = body.trim()
        return (t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))
    }

    /** 粗略统计某位置之后的数组元素个数，用于避免引入完整 JSON 解析 */
    private fun braceArrayCount(s: String, from: Int): Int {
        var depth = 0
        var count = 0
        var started = false
        for (i in from until s.length) {
            val c = s[i]
            when (c) {
                '[', '{' -> {
                    depth++; started = true
                }
                ']', '}' -> {
                    depth--
                    if (depth <= 0 && started) break
                }
                ',' -> if (depth == 1 && started) count++
            }
        }
        return if (started) count + 1 else 0
    }
}
