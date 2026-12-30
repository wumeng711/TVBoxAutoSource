package com.tvbox.autosource.core

import kotlin.math.max
import kotlin.math.min

/**
 * 源打分：把"能不能用、有多少片、快不快"折算成 0~100 分，用于排序与推荐最优源。
 *
 * 权重：站点数 55 + 延迟 30 + 类型 15
 *  - 站点数决定"能看多少东西"，是最关键的体验指标
 *  - 延迟决定"打开快不快"
 *  - 多仓/直播这类整仓源略有加成
 */
object SourceScorer {

    const val MAX_SITES_FULL = 100

    fun score(s: ValidatedSource): Double {
        if (!s.valid) return 0.0
        val sitePart = min(55.0, s.siteCount.toDouble() / MAX_SITES_FULL * 55.0)
        val latencyPart = when {
            s.latencyMs <= 0 -> 0.0
            s.latencyMs < 300 -> 30.0
            s.latencyMs < 800 -> 24.0
            s.latencyMs < 1500 -> 16.0
            s.latencyMs < 3000 -> 8.0
            else -> 2.0
        }
        val typePart = when (s.type) {
            SourceType.MULTI_REPO -> 15.0
            SourceType.LIVE -> 10.0
            SourceType.UNKNOWN -> 4.0
        }
        val total = sitePart + latencyPart + typePart
        return max(0.0, min(100.0, total * 10) / 10.0)
    }

    /** 排序：可用在前，分高在前，同分按延迟 */
    fun sort(list: List<ValidatedSource>): List<ValidatedSource> =
        list.sortedWith(compareByDescending<ValidatedSource> { it.valid }
            .thenByDescending { it.score }
            .thenBy { if (it.latencyMs < 0) Long.MAX_VALUE else it.latencyMs })

    /** 推荐首选：第一个可用且站点数>0 的源；没有则取第一个可用源 */
    fun best(list: List<ValidatedSource>): ValidatedSource? =
        list.firstOrNull { it.valid && it.siteCount > 0 } ?: list.firstOrNull { it.valid }
}
