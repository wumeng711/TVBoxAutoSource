package com.tvbox.autosource.tv

import android.content.Context
import org.json.JSONObject
import java.io.File

object TvConfigStore {
    private const val PREF = "tv_autosource"
    private const val KEY_RESULT = "last_result"
    private const val KEY_CONFIG = "last_config"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun save(ctx: Context, summary: String, configJson: String) {
        prefs(ctx).edit().putString(KEY_RESULT, summary).putString(KEY_CONFIG, configJson).apply()
        try {
            File(getConfigPath(ctx)).writeText(configJson)
        } catch (_: Throwable) {
        }
    }

    fun loadSummary(ctx: Context): String =
        prefs(ctx).getString(KEY_RESULT, null) ?: "尚未搜寻"

    fun loadConfig(ctx: Context): String? = prefs(ctx).getString(KEY_CONFIG, null)

    fun getConfigPath(ctx: Context): String =
        File(ctx.filesDir, "tvbox_auto_config.json").absolutePath

    /** 将配置合并进 TVBox 原有配置（若存在），写入外部可读取的应用目录 */
    fun mergeInto(ctx: Context, tvboxConfig: JSONObject?): String {
        val auto = loadConfig(ctx)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return ""
        val out = tvboxConfig ?: JSONObject()
        val lives = auto.optJSONArray("lives")
        if (lives != null && lives.length() > 0) out.put("lives", lives)
        val apis = out.optJSONArray("sites") ?: org.json.JSONArray()
        val autoApis = auto.optJSONArray("autoApis")
        if (autoApis != null) {
            for (i in 0 until autoApis.length()) apis.put(autoApis.opt(i))
        }
        out.put("sites", apis)
        out.put("autoMeta", auto.optJSONObject("autoMeta"))
        val text = out.toString(2)
        File(getConfigPath(ctx)).writeText(text)
        return text
    }
}
