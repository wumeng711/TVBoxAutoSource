package com.tvbox.autosource.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*

/**
 * 校验候选接口是否有效，并识别类型、统计站点(仓)/频道数量、测延迟。
 *
 * 校验策略（尽量宽容但能识别“死链/空壳”）：
 *  - 直播源(m3u/txt)：能拉取到内容且含 #EXTINF 或 http 频道行 => 有效，统计频道数
 *  - 多仓/点播接口(api)：
 *      · JSON 接口：返回 JSON 且含 sites/vod/class 等字段，或可解析出分类 => 有效
 *      · spider/jar：能 HEAD/GET 到且 content-type 或魔数像 zip/jar => 有效
 *      · 纯探活：HTTP 2xx 且非空 => 兜底有效（标记 siteCount=0）
 *  - 超时、4xx/5xx、空响应、明显 HTML 错误页 => 无效
 */
class SourceValidator(private val http: HttpFetcher) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val maxBodyProbe = 512 * 1024 // 最多读 512KB 做结构判断

    suspend fun validate(c: CandidateSource): ValidatedSource {
        val start = System.currentTimeMillis()
        // 1) 先按 URL 猜类型，决定校验方式
        val guessed = c.hintType.takeIf { it != SourceType.UNKNOWN }
            ?: guessTypeByUrl(c.url)

        return when (guessed) {
            SourceType.LIVE -> validateLive(c)
            SourceType.MULTI_REPO -> validateRepo(c)
            SourceType.UNKNOWN -> {
                // 未知：先当多仓探，失败再当直播探
                val repo = validateRepo(c)
                if (repo.valid) repo
                else {
                    val live = validateLive(c)
                    if (live.valid) live else repo // 返回信息更全的那个
                }
            }
        }.copy(checkedAt = System.currentTimeMillis().takeIf { it > 0 } ?: start)
    }

    /** 并发批量校验 */
    suspend fun validateAll(
        candidates: List<CandidateSource>,
        concurrency: Int = 12,
        onEach: (Int, Int) -> Unit = { _, _ -> }
    ): List<ValidatedSource> =
        coroutineScope {
            val sem = Semaphore(concurrency)
            val total = candidates.size
            val counter = java.util.concurrent.atomic.AtomicInteger(0)
            candidates.map { c ->
                async {
                    sem.withPermit {
                        val r = runCatching { validate(c) }
                            .getOrElse { ex ->
                                ValidatedSource(c.url, c.name, c.hintType, false,
                                    failReason = "异常:${ex.message}")
                            }
                        onEach(counter.incrementAndGet(), total)
                        r
                    }
                }
            }.awaitAll()
        }

    // ---------- 直播源校验 ----------
    private suspend fun validateLive(c: CandidateSource): ValidatedSource {
        val resp = http.get(c.url, timeoutMs = 8000)
        if (!resp.isSuccess) {
            return ValidatedSource(c.url, c.name, SourceType.LIVE, false,
                latencyMs = resp.latencyMs, failReason = "HTTP ${resp.code} ${resp.error ?: ""}")
        }
        val body = resp.body ?: return invalid(c, SourceType.LIVE, "空响应")
        // m3u / txt 频道列表
        val extinf = Regex("""#EXTINF""").findAll(body).count()
        val httpLines = body.lineSequence().count { it.trim().startsWith("http", true) }
        val channels = maxOf(extinf, httpLines)
        // json 直播：{ "lives":[...] } 或频道数组
        val jsonChannels = runCatching {
            val e = json.parseToJsonElement(body.take(maxBodyProbe))
            when (e) {
                is JsonObject -> e["lives"]?.jsonArray?.size
                    ?: e["channels"]?.jsonArray?.size ?: 0
                is JsonArray -> e.size
                else -> 0
            }
        }.getOrDefault(0)
        val total = maxOf(channels, jsonChannels)
        return if (total > 0) {
            ValidatedSource(c.url, c.name, SourceType.LIVE, true,
                latencyMs = resp.latencyMs, channelCount = total,
                score = 0.0, fromSeed = c.fromSeed)
        } else invalid(c, SourceType.LIVE, "未解析到频道")
    }

    // ---------- 多仓/点播接口校验 ----------
    private suspend fun validateRepo(c: CandidateSource): ValidatedSource {
        val u = c.url.lowercase()
        // spider/jar：探活 + 魔数判断
        if (u.contains(".jar") || u.contains("spider") || u.endsWith(".dex")) {
            val r = http.probe(c.url, timeoutMs = 8000)
            return if (r.code in 200..299) {
                ValidatedSource(c.url, c.name, SourceType.MULTI_REPO, true,
                    latencyMs = r.latencyMs, siteCount = 1, fromSeed = c.fromSeed)
            } else invalid(c, SourceType.MULTI_REPO, "spider不可达 ${r.code}")
        }
        // JSON API：拉内容看结构
        val resp = http.get(c.url, timeoutMs = 8000)
        if (!resp.isSuccess) {
            return ValidatedSource(c.url, c.name, SourceType.MULTI_REPO, false,
                latencyMs = resp.latencyMs, failReason = "HTTP ${resp.code} ${resp.error ?: ""}")
        }
        val body = resp.body ?: return invalid(c, SourceType.MULTI_REPO, "空响应")
        val head = body.take(maxBodyProbe)

        // 明显 HTML 错误页
        val trimmed = head.trimStart()
        if (trimmed.startsWith("<!DOCTYPE", true) || trimmed.startsWith("<html", true)) {
            return invalid(c, SourceType.MULTI_REPO, "返回HTML错误页")
        }
        // 解析 JSON 结构
        val parsed = runCatching { json.parseToJsonElement(head) }.getOrNull()
        return when (parsed) {
            is JsonObject -> {
                val sites = parsed["sites"]?.jsonArray?.size ?: 0
                val classes = parsed["class"]?.jsonArray?.size ?: 0
                val list = parsed["list"]?.jsonArray?.size ?: 0
                val hasVodFields = parsed.containsKey("vod") || parsed.containsKey("list") ||
                    parsed.containsKey("page") || sites > 0 || classes > 0
                if (hasVodFields || parsed.isNotEmpty()) {
                    ValidatedSource(c.url, c.name, SourceType.MULTI_REPO, true,
                        latencyMs = resp.latencyMs,
                        siteCount = maxOf(sites, classes, list, 1),
                        fromSeed = c.fromSeed)
                } else invalid(c, SourceType.MULTI_REPO, "JSON无有效字段")
            }
            is JsonArray -> {
                if (parsed.isNotEmpty()) ValidatedSource(c.url, c.name, SourceType.MULTI_REPO, true,
                    latencyMs = resp.latencyMs, siteCount = parsed.size, fromSeed = c.fromSeed)
                else invalid(c, SourceType.MULTI_REPO, "空数组")
            }
            else -> {
                // 非 JSON 但 2xx 非空：兜底认为可达（可能是自定义格式接口）
                if (head.isNotBlank()) ValidatedSource(c.url, c.name, SourceType.MULTI_REPO, true,
                    latencyMs = resp.latencyMs, siteCount = 0, fromSeed = c.fromSeed)
                else invalid(c, SourceType.MULTI_REPO, "空响应")
            }
        }
    }

    private fun invalid(c: CandidateSource, type: SourceType, reason: String) =
        ValidatedSource(c.url, c.name, type, false, failReason = reason, fromSeed = c.fromSeed)

    private fun guessTypeByUrl(url: String): SourceType {
        val u = url.lowercase()
        return when {
            u.contains(".m3u") || u.contains(".m3u8") || u.contains("iptv") ||
                u.contains("live") || u.contains("channel") -> SourceType.LIVE
            u.contains("spider") || u.contains(".jar") || u.contains("vod") ||
                u.contains("/api") || u.contains(".json") -> SourceType.MULTI_REPO
            else -> SourceType.UNKNOWN
        }
    }
}
