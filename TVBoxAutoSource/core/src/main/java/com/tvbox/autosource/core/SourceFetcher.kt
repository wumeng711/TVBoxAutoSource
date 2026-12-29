package com.tvbox.autosource.core

import kotlinx.serialization.json.*

/**
 * 从种子出发，抓取并解析出“候选接口”列表。
 * 支持：
 *  - TVBox 订阅 JSON：{ "sites":[...], "lives":[...], "spider":..., "wallpaper":... }
 *  - 接口聚合 JSON 数组：[{name,url},...] 或 {list:[...]}
 *  - 纯文本 / Markdown：正则抽取 http(s) 链接
 *  - m3u / txt 直播列表：识别为直播源
 */
class SourceFetcher(private val http: HttpFetcher) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 从一批种子抓取全部候选接口 */
    suspend fun fetchAll(
        seeds: List<SeedRepository.Seed>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<CandidateSource> {
        val result = LinkedHashSet<CandidateSource>() // 按 url 去重保序
        val enabled = seeds.filter { it.enabled }
        enabled.forEachIndexed { idx, seed ->
            runCatching {
                val candidates = when (seed.kind) {
                    SeedRepository.Seed.Kind.SUBSCRIBE_LIST -> parseSubscribe(seed)
                    SeedRepository.Seed.Kind.INDEX_PAGE -> parseIndexPage(seed)
                }
                candidates.forEach { result.add(it) }
            }
            onProgress(idx + 1, enabled.size)
        }
        return result.toList()
    }

    /** 解析订阅式聚合 JSON */
    private suspend fun parseSubscribe(seed: SeedRepository.Seed): List<CandidateSource> {
        val resp = http.get(seed.url, timeoutMs = 10000)
        if (!resp.isSuccess) return emptyList()
        val body = resp.body ?: return emptyList()
        val out = mutableListOf<CandidateSource>()

        runCatching {
            val elem = json.parseToJsonElement(body)

            // 形态1：标准 TVBox 配置对象 { sites, lives, spider }
            if (elem is JsonObject) {
                // 直播源 lives
                elem["lives"]?.jsonArray?.forEach { live ->
                    val url = live.jsonObject["url"]?.jsonPrimitive?.contentOrNull
                    val name = live.jsonObject["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (url != null && isHttpUrl(url)) {
                        out += CandidateSource(url = url, name = name, fromSeed = seed.name,
                            hintType = SourceType.LIVE)
                    }
                }
                // 多仓/站点聚合：spider(jar) 地址本身，以及 sites 里各 api
                elem["spider"]?.jsonPrimitive?.contentOrNull?.let { sp ->
                    if (isHttpUrl(sp)) out += CandidateSource(sp, "spider", seed.name, SourceType.MULTI_REPO)
                }
                elem["sites"]?.jsonArray?.forEach { site ->
                    val api = site.jsonObject["api"]?.jsonPrimitive?.contentOrNull
                    val name = site.jsonObject["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (api != null && isHttpUrl(api)) {
                        out += CandidateSource(api, name, seed.name, SourceType.MULTI_REPO)
                    }
                }
                // 形态2：{ list:[{name,url}] } 聚合清单
                elem["list"]?.jsonArray?.forEach { item ->
                    val url = item.jsonObject["url"]?.jsonPrimitive?.contentOrNull
                    val name = item.jsonObject["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (url != null && isHttpUrl(url)) {
                        out += CandidateSource(url, name, seed.name, SourceType.UNKNOWN)
                    }
                }
            }
            // 形态3：纯数组 [{name,url}, ...] 或 ["url",...]
            if (elem is JsonArray) {
                elem.forEach { item ->
                    when {
                        item is JsonPrimitive && isHttpUrl(item.content) ->
                            out += CandidateSource(item.content, "", seed.name, SourceType.UNKNOWN)
                        item is JsonObject -> {
                            val url = item["url"]?.jsonPrimitive?.contentOrNull
                                ?: item["api"]?.jsonPrimitive?.contentOrNull
                            val name = item["name"]?.jsonPrimitive?.contentOrNull ?: ""
                            if (url != null && isHttpUrl(url)) {
                                out += CandidateSource(url, name, seed.name, SourceType.UNKNOWN)
                            }
                        }
                    }
                }
            }
        }

        // 若解析不出结构化内容，退化为正则抽取
        if (out.isEmpty()) out += extractLinksByRegex(body, seed.name)
        return out
    }

    /** 解析网页/文本聚合页：正则抽取 http 链接 */
    private suspend fun parseIndexPage(seed: SeedRepository.Seed): List<CandidateSource> {
        val resp = http.get(seed.url, timeoutMs = 10000)
        if (!resp.isSuccess) return emptyList()
        val body = resp.body ?: return emptyList()
        return extractLinksByRegex(body, seed.name)
    }

    /** 正则抽取所有 http(s) 链接，并过滤明显噪音 */
    private fun extractLinksByRegex(text: String, fromName: String): List<CandidateSource> {
        val regex = Regex("""https?://[^\s"'<>()\[\]{}，。；、「」【】]+""")
        return regex.findAll(text)
            .map { it.value.trimEnd('/', '.', ',', ';') }
            .filter { isHttpUrl(it) && !isNoiseUrl(it) }
            .distinct()
            .map { url ->
                val type = guessTypeByUrl(url)
                CandidateSource(url = url, name = "", fromSeed = fromName, hintType = type)
            }.toList()
    }

    private fun guessTypeByUrl(url: String): SourceType {
        val u = url.lowercase()
        return when {
            u.contains(".m3u") || u.contains(".m3u8") ||
                u.contains("iptv") || u.contains("live") || u.contains("channel") -> SourceType.LIVE
            u.contains("spider") || u.contains("jar") || u.contains("vod") ||
                u.contains("/api") || u.contains("api=") || u.contains(".json") -> SourceType.MULTI_REPO
            else -> SourceType.UNKNOWN
        }
    }

    private fun isHttpUrl(s: String): Boolean =
        s.startsWith("http://", true) || s.startsWith("https://", true)

    /** 过滤明显不是接口的链接（图片、社交、跟踪、示例域名等） */
    private fun isNoiseUrl(url: String): Boolean {
        val u = url.lowercase()
        val noiseSuffix = listOf(
            ".png", ".jpg", ".jpeg", ".gif", ".svg", ".webp", ".ico",
            ".css", ".js", ".woff", ".woff2", ".ttf", ".mp4", ".apk",
            ".zip", ".rar", ".md", ".html", ".htm"
        )
        if (noiseSuffix.any { u.endsWith(it) || u.contains("$it?") }) return true
        val noiseHost = listOf(
            "github.com/sponsors", "buymeacoffee", "patreon.com", "paypal",
            "qq.com", "weixin", "weibo.com", "telegram", "t.me", "twitter.com",
            "facebook.com", "google.com", "example.com", "localhost", "127.0.0.1",
            "w3.org", "schema.org", "creativecommons.org", "shields.io", "badge"
        )
        return noiseHost.any { u.contains(it) }
    }
}
