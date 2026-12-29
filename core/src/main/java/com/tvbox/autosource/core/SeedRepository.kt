package com.tvbox.autosource.core

import kotlinx.serialization.Serializable

/**
 * 种子仓库：内置一批“社区公开的接口聚合/订阅收集”地址作为搜寻起点。
 *
 * 说明：
 *  这些地址本身不是播放源，而是「收集了大量 TVBox 接口订阅/直播源的聚合页或订阅文件」，
 *  引擎从这些种子出发，递归解析出候选接口，再逐个校验。用户可在设置里增删改。
 *
 * 地址分类：
 *  - SUBSCRIBE_LIST : 订阅式聚合（json，含 sites/lives/spider 等），解析后得到大量候选
 *  - INDEX_PAGE     : 网页/文本聚合（markdown、txt、html），用正则抽取 http 链接
 */
object SeedRepository {

    @Serializable
    data class Seed(
        val url: String,
        val name: String,
        val kind: Kind,
        val enabled: Boolean = true
    ) {
        enum class Kind { SUBSCRIBE_LIST, INDEX_PAGE }
    }

    /**
     * 内置种子（社区公开、长期维护的接口聚合仓库）。
     * 均指向「聚合索引」，引擎会从中抽取真正的接口直链再校验。
     */
    fun defaultSeeds(): List<Seed> = listOf(
        Seed(
            url = "https://raw.githubusercontent.com/ZenterChinel/ScrapeBox/main/ScrapeBox.json",
            name = "ScrapeBox 订阅聚合",
            kind = Seed.Kind.SUBSCRIBE_LIST
        ),
        Seed(
            url = "https://raw.githubusercontent.com/qq460328698/API/main/api",
            name = "社区 API 收集(txt)",
            kind = Seed.Kind.INDEX_PAGE
        ),
        Seed(
            url = "https://raw.githubusercontent.com/UndCover/HiTv/master/src/main/assets/spider.json",
            name = "HiTv Spider 聚合",
            kind = Seed.Kind.SUBSCRIBE_LIST
        ),
        Seed(
            url = "https://raw.githubusercontent.com/FongMi/CatVodSpider/main/json/iptv.json",
            name = "CatVod 直播聚合",
            kind = Seed.Kind.SUBSCRIBE_LIST
        ),
        Seed(
            url = "https://raw.githubusercontent.com/puyutsui/gituuu/main/tvbox.json",
            name = "TVBox 订阅聚合",
            kind = Seed.Kind.SUBSCRIBE_LIST
        ),
        Seed(
            url = "https://ghproxy.net/https://raw.githubusercontent.com/liucl1994/TVBox/main/tvbox.json",
            name = "TVBox 接口合集(镜像)",
            kind = Seed.Kind.SUBSCRIBE_LIST
        )
    )

    /** 判断给定 url 是否像“接口直链”（供解析阶段过滤噪音） */
    fun isProbablyDirectLink(url: String): Boolean {
        val u = url.lowercase()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        // 明显是网页而非接口直链的后缀，交给 INDEX_PAGE 正则处理
        val noisy = listOf(".html", ".htm", ".php?", ".asp", ".jsp")
        if (noisy.any { u.contains(it) }) return false
        // 接口/订阅常见特征
        val good = listOf(".json", "/api", "api=", "sub=", "url=", ".m3u", ".txt", "spider", "vod", "iptv")
        return good.any { u.contains(it) } || u.endsWith("/api") || u.endsWith("/api.txt")
    }
}
