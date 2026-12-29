package com.tvbox.autosource.mobile

import android.content.Context
import android.content.SharedPreferences
import com.tvbox.autosource.core.AutoConfigResult
import com.tvbox.autosource.core.SeedRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 本地存储：保存搜寻结果、自定义种子、是否仅本年度 */
class ConfigStore(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("autosource", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    var onlyCurrentYear: Boolean
        get() = sp.getBoolean("only_year", true)
        set(v) = sp.edit().putBoolean("only_year", v).apply()

    fun saveResult(result: AutoConfigResult) {
        sp.edit().putString("last_result", json.encodeToString(result)).apply()
    }

    fun loadResult(): AutoConfigResult? =
        sp.getString("last_result", null)?.let {
            runCatching { json.decodeFromString<AutoConfigResult>(it) }.getOrNull()
        }

    fun saveCustomSeeds(seeds: List<SeedRepository.Seed>) {
        sp.edit().putString("custom_seeds", json.encodeToString(seeds)).apply()
    }

    fun loadCustomSeeds(): List<SeedRepository.Seed> =
        sp.getString("custom_seeds", null)?.let {
            runCatching { json.decodeFromString<List<SeedRepository.Seed>>(it) }.getOrNull()
        } ?: emptyList()

    /** 保存/读取生成的 TVBox 配置 JSON（供导出或写入 TVBox） */
    fun saveConfigJson(cfg: String) {
        sp.edit().putString("last_config", cfg).apply()
    }

    fun loadConfigJson(): String? = sp.getString("last_config", null)
}
