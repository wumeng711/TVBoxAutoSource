package com.tvbox.autosource.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow

/** 搜寻进度 */
data class SearchProgress(
    val stage: Stage = Stage.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val message: String = ""
) {
    enum class Stage { IDLE, FETCHING, VALIDATING, DONE, ERROR }
}

/**
 * 搜寻总控：取候选 → 逐个实测 → 打分排序。
 * 结果只负责"列出来给人看"，是否替换由使用者点按钮决定（[SourceStore] 负责落地）。
 */
class AutoSearchEngine(http: HttpFetcher) {

    private val catalog = SourceCatalog(http)
    private val validator = SourceValidator(http)

    private val _progress = MutableStateFlow(SearchProgress())
    val progress: StateFlow<SearchProgress> get() = _progress

    /** 跑一轮完整搜寻，返回按优劣排好序的结果 */
    fun search(limit: Int = 40) = channelFlow<SearchEvent> {
        _progress.value = SearchProgress(SearchProgress.Stage.FETCHING, 0, 0, "正在获取候选源列表…")
        val candidates = catalog.fetchAll().take(limit)
        if (candidates.isEmpty()) {
            _progress.value = SearchProgress(SearchProgress.Stage.ERROR, 0, 0, "没取到候选源，检查网络后重试")
            send(SearchEvent.Error("没取到候选源，检查网络后重试"))
            return@channelFlow
        }
        send(SearchEvent.Progress(SearchProgress(
            SearchProgress.Stage.VALIDATING, 0, candidates.size, "正在实测 ${candidates.size} 个源…")))
        val done = intArrayOf(0)
        val results = validator.validateAll(candidates) {
            done[0]++
            val p = SearchProgress(
                SearchProgress.Stage.VALIDATING, done[0], candidates.size, "实测中 ${done[0]}/${candidates.size}"
            )
            _progress.value = p
            send(SearchEvent.Progress(p))
        }
        val sorted = SourceScorer.sort(results)
        val ok = sorted.count { it.valid }
        send(SearchEvent.Done(sorted, ok, sorted.size))
        _progress.value = SearchProgress(
            SearchProgress.Stage.DONE, ok, sorted.size, "完成：可用 $ok 个 / 共 ${sorted.size} 个"
        )
    }

    /** 只复测当前正在用的源，用于判断"是不是已经失效了" */
    suspend fun checkCurrent(url: String): ValidatedSource? {
        if (url.isBlank()) return null
        return validator.validateOne(CandidateSource(name = "当前源", url = url))
    }

}

/** 搜寻事件：进度或最终结果 */
sealed class SearchEvent {
    data class Progress(val p: SearchProgress) : SearchEvent()
    data class Done(val list: List<ValidatedSource>, val ok: Int, val total: Int) : SearchEvent()
    data class Error(val msg: String) : SearchEvent()
}
