package com.tvbox.autosource.core

/** 当前播放源的本地保存（记住使用人"决定采用"的那个源） */
interface SourceStore {
    fun currentUrl(): String
    fun currentName(): String
    fun save(url: String, name: String)
    fun clear()

    /** 是否为使用人自己确认采用的源；false 表示还在用应用内置默认源 */
    fun isCustom(): Boolean

    companion object {
        /** 应用内置默认订阅（纯净 TVBox 官方多仓之一），用户没替换前用它 */
        const val DEFAULT_URL = "https://www.tvbox.org/cfg/official.json"
        const val DEFAULT_NAME = "内置默认源(TVBox官方)"
    }
}
