package com.tvbox.autosource.core

/**
 * 候选源获取器
 *
 * 思路：不靠"猜地址/爬全网页"，而是从几个公开的接口索引仓库拉取候选清单，
 * 再交给 [SourceValidator] 逐个实测。任何一个索引挂了都不影响其它索引。
 */
class SourceCatalog(private val http: HttpFetcher) {

    data class IndexSite(val name: String, val url: String)

    /** 索引源：raw 仓库的 sources.yaml / list.json，均为社区公开维护 */
    private val indexes = listOf(
        "https://raw.githubusercontent.com/TVboxorg/TVbox/main/sources.yaml",
        "https://cdn.jsdelivr.net/gh/TVboxorg/TVbox@main/sources.yaml"
    )

    /** 兜底：索引全挂时至少给几个入口让用户能试 */
    private val fallbacks = listOf(
        CandidateSource("官方单仓聚合", "https://www.tvbox.org/cfg/official.json", true),
        CandidateSource("多仓列表", "https://www.tvbox.org/cfg/tvbox.json", true),
        CandidateSource("jsDelivr镜像", "https://cdn.jsdelivr.net/gh/TVboxorg/TVbox@main/dist/official.json", true)
    )

    /** 拉全部候选（已去重）；索引全失败时返回兜底列表 */
    suspend fun fetchAll(): List<CandidateSource> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<CandidateSource>()
        for (idx in indexes) {
            val txt = http.get(idx, 10000).body ?: continue
            val list = if (idx.endsWith(".yaml") || idx.endsWith(".yml")) parseYaml(txt) else parseJsonList(txt)
            for (s in list) {
                val u = normalize(s.url) ?: continue
                if (seen.add(u)) out.add(CandidateSource(s.name, u, true))
            }
            if (out.size >= 60) break
        }
        if (out.isEmpty()) {
            for (c in fallbacks) if (seen.add(c.url)) out.add(c)
        }
        return out
    }

    /** 解析 yaml 里的 - url: / - name: 条目（尽量宽松，不引第三方解析库） */
    private fun parseYaml(txt: String): List<IndexSite> {
        val out = mutableListOf<IndexSite>()
        var name = ""
        for (raw in txt.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("- name:") || line.startsWith("name:") ->
                    name = line.substringAfter(':').trim().trim('"', '\'')
                line.startsWith("- url:") || line.startsWith("url:") -> {
                    val u = line.substringAfter(':').trim().trim('"', '\'')
                    if (u.startsWith("http")) out.add(IndexSite(name.ifBlank { hostOf(u) }, u))
                    name = ""
                }
                line.startsWith("sources") || line.startsWith("#") -> Unit
            }
        }
        return out
    }

    /** 解析 list.json / 多仓 {"urls":[{name,url}]} / 单仓 {"sites":[]} */
    private fun parseJsonList(txt: String): List<IndexSite> {
        val out = mutableListOf<IndexSite>()
        val t = txt.trim()
        if (!t.startsWith("{") && !t.startsWith("[")) return out
        val objRegex = Regex("\\{\\s*\"name\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"url\"\\s*:\\s*\"([^\"]+)\"")
        for (m in objRegex.findAll(t)) {
            out.add(IndexSite(m.groupValues[1], m.groupValues[2]))
        }
        if (out.isNotEmpty()) return out
        val urlRegex = Regex("\"(https?://[^\"]+)\"")
        for (m in urlRegex.findAll(t)) {
            val u = m.groupValues[1]
            if (u.contains("json") || u.endsWith(".js")) out.add(IndexSite(hostOf(u), u))
        }
        return out
    }

    private fun normalize(u: String): String? {
        val s = u.trim()
        if (!s.startsWith("http://") && !s.startsWith("https://")) return null
        return s.replace(" ", "")
    }

    private fun hostOf(u: String): String = try {
        java.net.URI(u).host ?: u
    } catch (e: Exception) {
        u
    }
}
