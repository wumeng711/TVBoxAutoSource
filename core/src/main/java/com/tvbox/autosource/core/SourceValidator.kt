package com.tvbox.autosource.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 源实测校验器
 *
 * 判定一个源"真能用"的三条硬标准（缺一不可）：
 *  1. HTTP 能连通（2xx）
 *  2. 返回内容是合法 JSON（TVBox 配置必须是 json）
 *  3. 里面真的有站点：sites[] 至少 1 条，或 lives[] 至少 1 条
 * 只连通但没站点的源，在 TVBox 里表现为"配置加载成功但一片空白"，必须算不可用。
 */
class SourceValidator(private val http: HttpFetcher) {

    /** 单个源超时：源站普遍慢，给足 10s */
    suspend fun validateOne(c: CandidateSource): ValidatedSource = try {
        val r = http.get(c.url, 10000)
        if (!r.isSuccess) {
            bad(c, r.latencyMs, r.error ?: "HTTP ${r.code}")
        } else {
            val body = r.body!!
            if (!looksJson(body)) {
                bad(c, r.latencyMs, "不是JSON配置")
            } else {
                val type = detectType(body)
                val sites = countSites(body)
                val channels = if (type == SourceType.LIVE) countChannels(body) else 0
                val valid = sites > 0 || channels > 0
                ValidatedSource(
                    url = c.url, name = c.name, type = type, valid = valid,
                    latencyMs = r.latencyMs, siteCount = sites, channelCount = channels,
                    failReason = if (valid) "" else "JSON里没有站点",
                    fromSeed = c.fromSeed, checkedAt = System.currentTimeMillis()
                ).let { it.copy(score = SourceScorer.score(it)) }
            }
        }
    } catch (e: Exception) {
        bad(c, -1, e.javaClass.simpleName)
    }

    /**
     * 批量实测
     * @param onEach 每完成一个回调一次（无参，避免 lambda 形参与外层变量冲突）
     */
    suspend fun validateAll(
        list: List<CandidateSource>,
        concurrency: Int = 8,
        onEach: () -> Unit = {}
    ): List<ValidatedSource> = coroutineScope {
        val sem = Semaphore(concurrency)
        list.map { c ->
            async {
                sem.withPermit {
                    val r = validateOne(c)
                    onEach()
                    r
                }
            }
        }.awaitAll()
    }

    private fun bad(c: CandidateSource, latency: Long, reason: String) = ValidatedSource(
        url = c.url, name = c.name, valid = false, latencyMs = latency,
        failReason = reason, fromSeed = c.fromSeed, checkedAt = System.currentTimeMillis()
    )

    private fun looksJson(b: String): Boolean {
        val t = stripBom(b).trim()
        return (t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))
    }

    private fun detectType(body: String): SourceType {
        val t = body.trim()
        return when {
            t.contains("\"urls\"") && t.contains("\"url\"") && t.contains("\"name\"") ->
                if (t.contains("\"sites\"")) SourceType.MULTI_REPO else SourceType.MULTI_REPO
            t.contains("#EXTINF") || t.contains("\"lives\"") -> SourceType.LIVE
            t.contains("\"sites\"") -> SourceType.MULTI_REPO
            else -> SourceType.UNKNOWN
        }
    }

    /** 数 sites[] 的真实条目数；多仓文件本身没有 sites，按 urls[] 条目数算 */
    fun countSites(body: String): Int {
        val t = stripBom(body)
        val sites = arrayCount(t, "\"sites\"")
        if (sites > 0) return sites
        return arrayCount(t, "\"urls\"")
    }

    fun countChannels(body: String): Int =
        body.lineSequence().count { it.contains("#EXTINF") }

    /**
     * 数某个 key 对应数组的元素个数。
     * 用花括号深度判断，遇到同深度的 ',' 计一个元素；深度回到 0 时结束。
     */
    private fun arrayCount(s: String, key: String): Int {
        val ki = s.indexOf(key)
        if (ki < 0) return 0
        var i = ki + key.length
        val n = s.length
        while (i < n && s[i] != '[' && s[i] != '{') i++
        if (i >= n) return 0
        val open = s[i]
        val close = if (open == '[') ']' else '}'
        var depth = 0
        var count = 0
        var inStr = false
        var esc = false
        while (i < n) {
            val c = s[i]
            when {
                esc -> esc = false
                c == '\\' -> if (inStr) esc = true
                c == '"' -> inStr = !inStr
                !inStr && c == open -> depth++
                !inStr && c == close -> {
                    depth--
                    if (depth <= 0) return if (open == '[') count else maxOf(1, count)
                }
                !inStr && c == ',' && depth == 1 -> count++
            }
            i++
        }
        return count
    }

    private fun stripBom(s: String): String =
        if (s.isNotEmpty() && s[0] == '\uFEFF') s.substring(1) else s
}
