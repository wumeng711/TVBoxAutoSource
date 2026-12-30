package com.tvbox.autosource.mobile

import android.content.Context
import com.tvbox.autosource.core.SourceStore

/** 用 SharedPreferences 记住使用人决定采用的源 */
class AppSourceStore(ctx: Context) : SourceStore {

    private val sp = ctx.getSharedPreferences("source_store", Context.MODE_PRIVATE)

    override fun currentUrl(): String = sp.getString(KEY_URL, "") ?: ""
    override fun currentName(): String = sp.getString(KEY_NAME, "") ?: ""
    override fun isCustom(): Boolean = sp.getBoolean(KEY_CUSTOM, false)

    override fun save(url: String, name: String) {
        sp.edit().putString(KEY_URL, url).putString(KEY_NAME, name).putBoolean(KEY_CUSTOM, true).apply()
    }

    override fun clear() {
        sp.edit().clear().apply()
    }

    /** 界面显示的“当前源”：用户没选过就显示内置默认 */
    fun displayUrl(): String = if (isCustom()) currentUrl() else DEFAULT_URL
    fun displayName(): String = if (isCustom()) currentName() else DEFAULT_NAME

    companion object {
        private const val KEY_URL = "url"
        private const val KEY_NAME = "name"
        private const val KEY_CUSTOM = "custom"
    }
}
