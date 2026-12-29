package com.tvbox.autosource.core

import kotlin.math.max
import kotlin.math.min

/**
 * 对“有效”接口打分并排序，用于从大量有效源里择优保留 10 个。
 *
 * 评分维度（总分约 0~100）：
 *  - 延迟 latency：越低越高分（0~40 分）
 *  - 内容丰富度 siteCount/channelCount：越多越高分（0~35 分）
 *  - 协议：https 加分（+5）
 *  - 交叉验证：被多个种子同时收录加分（+0~15）
 *  - 命名完整度：有 name 小幅加分（+5）
 */
class SourceScorer {

    fun score(list: List<ValidatedSource>): List<ValidatedSource> {
        // 统计同一 url 被多少不同种子收录（交叉验证）
        val seedCrossCount = list.groupingBy { it.url.normalize() }
            .eachCount()

        return list.map { s ->
            val latencyScore = scoreLatency(s.latencyMs)
            val richScore = scoreRichness(s)
            val httpsBonus = if (s.url.startsWith("https://", true)) 5.0 else 0.0
            val crossBonus = min(15.0, (seedCrossCount[s.url.normalize()] ?: 1) * 5.0)
            val nameBonus = if (s.name.isNotBlank()) 5.0 else 0.0
            val total = latencyScore + richScore + httpsBonus + crossBonus + nameBonus
            s.copy(score = round2(total))
        }.sortedWith(
            compareByDescending<ValidatedSource> { it.score }
                .thenBy { it.latencyMs }
        )
    }

    private fun scoreLatency(ms: Long): Double = when {
        ms < 0 -> 0.0
        ms < 300 -> 40.0
        ms < 600 -> 34.0
        ms < 1000 -> 26.0
        ms < 2000 -> 16.0
        ms < 3500 -> 8.0
        else -> 2.0
    }

    private fun scoreRichness(s: ValidatedSource): Double {
        val n = if (s.type == SourceType.LIVE) s.channelCount else s.siteCount
        return when {
            n >= 100 -> 35.0
            n >= 50 -> 30.0
            n >= 20 -> 24.0
            n >= 10 -> 18.0
            n >= 3 -> 12.0
            n >= 1 -> 8.0
            else -> 3.0 // 可达但没统计到内容
        }
    }

    private fun String.normalize(): String =
        trim().trimEnd('/').lowercase()

    private fun round2(d: Double): Double =
        Math.round(d * 100) / 100.0

    companion object {
        /** 目标保留总数 */
        const val KEEP_TOTAL = 10
        /**
         * 多仓与直播的配额：默认尽量各半，实际按有效数量动态分配。
         * 逻辑：先各取最多5个，若某类不足5个，空缺由另一类补齐到10个。
         */
        fun allocate(valid: List<ValidatedSource>): Pair<List<ValidatedSource>, List<ValidatedSource>> {
            val repos = valid.filter { it.type == SourceType.MULTI_REPO }
            val lives = valid.filter { it.type == SourceType.LIVE }
            val repoQuota = min(5, repos.size)
            val liveQuota = min(5, lives.size)
            var repoTake = repoQuota
            var liveTake = liveQuota
            val total = repoTake + liveTake
            if (total < KEEP_TOTAL) {
                val remain = KEEP_TOTAL - total
                // 优先用另一类里更多的补齐
                val repoCanMore = repos.size - repoTake
                val liveCanMore = lives.size - liveTake
                if (repoCanMore >= liveCanMore) {
                    repoTake += min(remain, repoCanMore)
                    val still = KEEP_TOTAL - (repoTake + liveTake)
                    if (still > 0) liveTake += min(still, liveCanMore)
                } else {
                    liveTake += min(remain, liveCanMore)
                    val still = KEEP_TOTAL - (repoTake + liveTake)
                    if (still > 0) repoTake += min(still, repoCanMore)
                }
            }
            return repos.take(repoTake) to lives.take(liveTake)
        }

        fun maxOf(vararg xs: Int): Int = xs.maxOrNull() ?: 0
    }
}
