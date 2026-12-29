package com.tvbox.autosource.core

/**
 * 网络抓取抽象：core 为纯 JVM 模块，不直接依赖 Android/OkHttp。
 * Android 层用 OkHttp 实现并注入；单元测试用 Fake 实现。
 */
interface HttpFetcher {
    /**
     * GET 请求
     * @return 三元结果：状态码(200为成功) / 响应体字符串 / 耗时毫秒
     */
    suspend fun get(url: String, timeoutMs: Int = 8000): HttpResponse

    /** 仅探测可达性（HEAD 或 Range 小范围GET），返回状态码与耗时 */
    suspend fun probe(url: String, timeoutMs: Int = 6000): HttpResponse
}

data class HttpResponse(
    val code: Int,
    val body: String?,
    val latencyMs: Long,
    val error: String? = null
) {
    val isSuccess: Boolean get() = code in 200..299 && body != null
}
