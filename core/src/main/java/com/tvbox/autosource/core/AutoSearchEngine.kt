package com.tvbox.autosource.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

/**
 * 自动搜寻引擎总调度：
 *  1. 从内置+自定义种子抓取候选接口
 *  2. 并发校验，剔除无效接口
 *  3. 对有效接口打分排序
 *  4. 按配额保留 10 个（多仓 + 直播）
 *  5. 生成可直接写入 TVBox 的配置
 *
 * 后台运行：由 Android 层在工作线程/协程里调用 run()。
 */
class AutoSearchEngine(
    private val http: HttpFetcher,
    private val fetcher: SourceFetcher = SourceFetcher(http),
    private val validator: SourceValidator = SourceValidator(http),
    private val scorer: SourceScorer = SourceScorer()
) {
    private val _progress = MutableStateFlow(SearchProgress(SearchProgress.Stage.DONE))
    val progress: StateFlow<SearchProgress> get() = _progress

    /** 自定义种子（用户在设置里增删），与内置种子合并使用 */
    private val customSeeds = mutableListOf<SeedRepository.Seed>()

    fun setCustomSeeds(seeds: List<SeedRepository.Seed>) {
        customSeeds.clear(); customSeeds.addAll(seeds)
    }

    fun addCustomSeed(seed: SeedRepository.Seed) { customSeeds.add(seed) }
    fun removeCustomSeed(url: String) { customSeeds.removeAll { it.url == url } }
    fun getCustomSeeds(): List<SeedRepository.Seed> = customSeeds.toList()

    /** 全部种子 = 内置 + 自定义 */
    fun allSeeds(): List<SeedRepository.Seed> =
        SeedRepository.defaultSeeds() + customSeeds

    /**
     * 执行完整搜寻流程。
     * @param onlyCurrentYear 是否只保留“本年度公布”的接口（通过接口内容/备注里的年份过滤）
     * @param keepTotal 保留有效接口总数（默认10）
     */
    suspend fun run(
        onlyCurrentYear: Boolean = false,
        keepTotal: Int = SourceScorer.KEEP_TOTAL,
        year: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    ): AutoConfigResult {
        return try {
            // 1. 抓取候选
            _progress.value = SearchProgress(SearchProgress.Stage.FETCHING_SEEDS, 0, 0, "抓取种子…")
            val candidates = fetcher.fetchAll(allSeeds()) { done, total ->
                _progress.value = SearchProgress(
                    SearchProgress.Stage.FETCHING_SEEDS, done, total, "解析种子 $done/$total")
            }
            _progress.value = SearchProgress(SearchProgress.Stage.PARSING,
                candidates.size, candidates.size, "发现 ${candidates.size} 个候选接口")

            // 1.5 年份过滤（可选）
            val filtered = if (onlyCurrentYear)
                candidates.filter { isCurrentYear(it, year) } else candidates

            // 2. 校验
            _progress.value = SearchProgress(SearchProgress.Stage.VALIDATING, 0, filtered.size, "校验中…")
            var done = 0
            val validated = validator.validateAll(filtered) {
                done++
                _progress.value = SearchProgress(
                    SearchProgress.Stage.VALIDATING, done, filtered.size, "校验 $done/${filtered.size}")
            }
            val valid = validated.filter { it.valid }
            // 3. 打分
            _progress.value = SearchProgress(SearchProgress.Stage.SCORING, valid.size, valid.size, "评分排序…")
            val scored = scorer.score(valid)
            // 4. 配额保留
            val (repos, lives) = SourceScorer.allocate(scored)
            val result = AutoConfigResult(
                multiRepoSources = repos,
                liveSources = lives,
                generatedAt = System.currentTimeMillis(),
                totalCandidates = candidates.size,
                totalValid = valid.size
            )
            _progress.value = SearchProgress(SearchProgress.Stage.DONE,
                result.keptCount, keepTotal, "完成：保留 ${result.keptCount} 个有效接口")
            result
        } catch (e: Exception) {
            _progress.value = SearchProgress(SearchProgress.Stage.ERROR,
                0, 0, "失败：${e.message}")
            AutoConfigResult()
        }
    }

    val progress = _progress

    /** 生成 TVBox 兼容配置文本（run 完成后调用） */
    fun buildConfig(result: AutoConfigResult): String = buildTvBoxConfig(result)

    /** 判断候选是否为“本年度公布”：看备注/名称/url 中是否含当年年份 */
    private fun isCurrentYear(c: CandidateSource, year: Int): Boolean {
        val y = year.toString()
        return c.comment.contains(y) || c.name.contains(y) || c.url.contains(y)
    }

    // ---------- 配置生成 ----------
    private val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true; isLenient = true }

    /**
     * 生成 TVBox 兼容配置 JSON（含 lives 直播 + sites 占位）。
     * 说明：多仓接口(api)本身是“源”，写入 lives 与自定义字段，供 App 直接加载。
     */
    fun buildTvBoxConfig(result: AutoConfigResult): String {
        val lives = result.liveSources.map { s ->
            buildJsonObject {
                put("name", s.name.ifBlank { "直播源-${s.url.hashCode() and 0xffff}" })
                put("type", 0)
                put("url", s.url)
            }
        }
        // 多仓接口作为自定义 API 列表写入，便于用户在 App 内切换
        val apis = result.multiRepoSources.map { s ->
            buildJsonObject {
                put("name", s.name.ifBlank { "多仓-${s.url.hashCode() and 0xffff}" })
                put("url", s.url)
                put("score", s.score)
                put("siteCount", s.siteCount)
                put("latencyMs", s.latencyMs)
            }
        }
        val root = buildJsonObject {
            put("lives", JsonArray(lives))
            put("autoApis", JsonArray(apis))
            putJsonObject("autoMeta") {
                put("generatedAt", result.generatedAt)
                put("keptCount", result.keptCount)
                put("totalCandidates", result.totalCandidates)
                put("totalValid", result.totalValid)
                put("version", "TVBoxAutoSource-1.0")
            }
        }
        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    /** 生成“仅接口清单”的文本（便于分享/导入） */
    fun buildPlainList(result: AutoConfigResult): String {
        val sb = StringBuilder()
        sb.appendLine("# 多仓接口 (${result.multiRepoSources.size})")
        result.multiRepoSources.forEach {
            sb.appendLine("${it.name}\t${it.url}\t延迟${it.latencyMs}ms\t仓${it.siteCount}\t分${it.score}")
        }
        sb.appendLine()
        sb.appendLine("# 直播源 (${result.liveSources.size})")
        result.liveSources.forEach {
            sb.appendLine("${it.name}\t${it.url}\t延迟${it.latencyMs}ms\t频道${it.channelCount}\t分${it.score}")
        }
        return sb.toString()
    }
}
