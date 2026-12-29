package com.tvbox.autosource.core

import kotlinx.serialization.Serializable

/**
 * 接口类型
 * - MULTI_REPO  : 多仓（聚合）接口，即 TVBox 的 spider/jar 订阅或 sites 聚合，可点播
 * - LIVE        : 直播源接口（m3u / txt / json 频道列表）
 * - UNKNOWN     : 未能识别，需进一步校验
 */
enum class SourceType { MULTI_REPO, LIVE, UNKNOWN }

/**
 * 候选接口（搜寻阶段产出的原始条目）
 */
@Serializable
data class CandidateSource(
    val url: String,              // 接口地址（订阅直链 / json 直链 / m3u 直链）
    val name: String = "",        // 展示名（可能来自订阅标题）
    val fromSeed: String = "",    // 来源于哪个种子，便于追溯
    val hintType: SourceType = SourceType.UNKNOWN, // 种子里声明的类型提示
    val comment: String = ""      // 备注（如更新时间、作者）
)

/**
 * 校验后的结果
 */
@Serializable
data class ValidatedSource(
    val url: String,
    val name: String,
    val type: SourceType,
    val valid: Boolean,
    val latencyMs: Long = -1,         // 响应延迟，-1 表示超时/失败
    val siteCount: Int = 0,           // 多仓接口内可解析出的站点(仓)数量
    val channelCount: Int = 0,        // 直播源内可解析出的频道数量
    val score: Double = 0.0,          // 综合评分
    val failReason: String = "",      // 无效原因
    val fromSeed: String = "",
    val checkedAt: Long = 0L          // 校验时间戳
)

/**
 * 最终自动配置产物：10 个有效接口 + 可直接写入 TVBox 的配置
 */
@Serializable
data class AutoConfigResult(
    val multiRepoSources: List<ValidatedSource> = emptyList(), // 有效多仓接口（已排序）
    val liveSources: List<ValidatedSource> = emptyList(),      // 有效直播源（已排序）
    val generatedAt: Long = 0L,
    val totalCandidates: Int = 0,
    val totalValid: Int = 0
) {
    /** 合并后的“保留接口”总数（目标=10） */
    val keptCount: Int get() = multiRepoSources.size + liveSources.size
}

/**
 * 搜寻进度回调
 */
data class SearchProgress(
    val stage: Stage,
    val done: Int = 0,
    val total: Int = 0,
    val message: String = ""
) {
    enum class Stage { FETCHING_SEEDS, PARSING, VALIDATING, SCORING, DONE, ERROR }
}
