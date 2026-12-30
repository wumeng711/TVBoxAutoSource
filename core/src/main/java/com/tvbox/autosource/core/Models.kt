package com.tvbox.autosource.core

/** 候选源（来自公开索引或手动添加） */
data class CandidateSource(
    val name: String,
    val url: String,
    val fromSeed: Boolean = false
)

/** 实测后的源信息 */
data class ValidatedSource(
    val url: String,
    val name: String,
    val type: SourceType = SourceType.UNKNOWN,
    val valid: Boolean = false,
    val latencyMs: Long = -1,
    val siteCount: Int = 0,
    val channelCount: Int = 0,
    val score: Double = 0.0,
    val failReason: String = "",
    val fromSeed: Boolean = false,
    val checkedAt: Long = 0L
) {
    val scoreText: String
        get() = when {
            !valid -> "不可用 · $failReason"
            siteCount > 0 -> "${siteCount}个站点 · ${latencyMs}ms"
            channelCount > 0 -> "${channelCount}个频道 · ${latencyMs}ms"
            else -> "${latencyMs}ms"
        }

    /** 给普通用户看的推荐标签 */
    val recommendLabel: String
        get() = when {
            !valid -> "不可用"
            score >= 70 -> "推荐"
            score >= 45 -> "可用"
            else -> "勉强"
        }
}

enum class SourceType { LIVE, MULTI_REPO, UNKNOWN }

/** HTTP 响应 */
data class FetchResult(
    val code: Int = -1,
    val body: String? = null,
    val latencyMs: Long = 0,
    val error: String? = null
) {
    val isSuccess: Boolean get() = code in 200..299 && body != null
}

interface HttpFetcher {
    suspend fun get(url: String, timeoutMs: Int = 8000): FetchResult
}
