package com.tvbox.autosource.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fake HTTP，返回预设响应，避免真实网络 */
class FakeHttp(private val handler: (String) -> HttpResponse) : HttpFetcher {
    override suspend fun get(url: String, timeoutMs: Int): HttpResponse = handler(url)
    override suspend fun probe(url: String, timeoutMs: Int): HttpResponse = handler(url)
}

class EngineTest {

    @Test
    fun `解析 TVBox 订阅 JSON 得到多仓与直播候选`() = runBlocking {
        val subJson = """
            {
              "spider":"http://example.com/spider.jar",
              "sites":[{"name":"站点A","api":"http://a.com/api/vod"},{"name":"站点B","api":"http://b.com/api"}],
              "lives":[{"name":"直播A","url":"http://live.com/iptv.m3u"}]
            }
        """.trimIndent()
        val http = FakeHttp { url ->
            if (url.contains("seed")) HttpResponse(200, subJson, 10)
            else HttpResponse(200, """{"sites":[],"class":[],"list":[]}""", 10)
        }
        val fetcher = SourceFetcher(http)
        val seeds = listOf(SeedRepository.Seed("http://seed/sub.json", "s",
            SeedRepository.Seed.Kind.SUBSCRIBE_LIST))
        val candidates = fetcher.fetchAll(seeds)
        // spider + 2 sites + 1 live = 4
        assertTrue(candidates.size >= 4, "候选数应>=4, 实际=${candidates.size}")
        assertTrue(candidates.any { it.hintType == SourceType.LIVE })
        assertTrue(candidates.any { it.hintType == SourceType.MULTI_REPO })
    }

    @Test
    fun `正则从文本抽取链接并过滤噪音`() = runBlocking {
        val page = """
            # 接口收集
            - https://raw.example.com/tvbox.json
            - http://a.com/api/vod
            图片 https://img.example.com/logo.png
            社交 https://t.me/somechannel
        """.trimIndent()
        val http = FakeHttp { HttpResponse(200, page, 5) }
        val fetcher = SourceFetcher(http)
        val seeds = listOf(SeedRepository.Seed("http://seed/list.md", "s",
            SeedRepository.Seed.Kind.INDEX_PAGE))
        val candidates = fetcher.fetchAll(seeds)
        val urls = candidates.map { it.url }
        assertTrue(urls.any { it.contains("tvbox.json") })
        assertTrue(urls.none { it.contains(".png") })
        assertTrue(urls.none { it.contains("t.me") })
    }

    @Test
    fun `校验器识别有效多仓与无效死链`() = runBlocking {
        val http = FakeHttp { url ->
            when {
                url.contains("good") -> HttpResponse(200,
                    """{"sites":[{"name":"x"},{"name":"y"}],"class":[]}""", 120)
                url.contains("dead") -> HttpResponse(404, null, 3000, error = "Not Found")
                url.contains("html") -> HttpResponse(200, "<html><body>404</body></html>", 50)
                else -> HttpResponse(200, """[]""", 20)
            }
        }
        val v = SourceValidator(http)
        val good = v.validate(CandidateSource("http://good/api", "g", hintType = SourceType.MULTI_REPO))
        assertTrue(good.valid && good.siteCount >= 2, "有效多仓应识别 siteCount>=2")

        val dead = v.validate(CandidateSource("http://dead/api", "d", hintType = SourceType.MULTI_REPO))
        assertTrue(!dead.valid)

        val html = v.validate(CandidateSource("http://html/api", "h", hintType = SourceType.MULTI_REPO))
        assertTrue(!html.valid, "HTML错误页应判无效")
    }

    @Test
    fun `校验器识别直播源频道数`() = runBlocking {
        val m3u = "#EXTINF:-1,央视1\nhttp://a/1.m3u8\n#EXTINF:-1,央视2\nhttp://a/2.m3u8\n"
        val http = FakeHttp { HttpResponse(200, m3u, 60) }
        val v = SourceValidator(http)
        val r = v.validate(CandidateSource("http://live.com/iptv.m3u", "l", hintType = SourceType.LIVE))
        assertTrue(r.valid && r.channelCount >= 2, "应识别>=2频道, 实际=${r.channelCount}")
    }

    @Test
    fun `配额分配最多保留10个且多仓直播各不超过5`() {
        val valid = (1..8).map {
            ValidatedSource("http://repo$it", "r$it", SourceType.MULTI_REPO, true, latencyMs = 100L, siteCount = 10)
        } + (1..8).map {
            ValidatedSource("http://live$it", "l$it", SourceType.LIVE, true, latencyMs = 100L, channelCount = 20)
        }
        val (repos, lives) = SourceScorer.allocate(valid)
        assertEquals(5, repos.size)
        assertEquals(5, lives.size)
        assertEquals(10, repos.size + lives.size)
    }

    @Test
    fun `配额在一类不足时由另一类补齐到10`() {
        val valid = listOf(
            ValidatedSource("http://live1", "l1", SourceType.LIVE, true, latencyMs = 100L, channelCount = 5)
        ) + (1..8).map {
            ValidatedSource("http://repo$it", "r$it", SourceType.MULTI_REPO, true, latencyMs = 100L, siteCount = 5)
        }
        val (repos, lives) = SourceScorer.allocate(valid)
        assertEquals(1, lives.size)
        assertEquals(9, repos.size)
        assertEquals(10, repos.size + lives.size)
    }

    @Test
    fun `打分延迟低的更高分`() {
        val fast = ValidatedSource("https://a", "a", SourceType.MULTI_REPO, true, latencyMs = 100, siteCount = 50)
        val slow = ValidatedSource("https://b", "b", SourceType.MULTI_REPO, true, latencyMs = 3000, siteCount = 50)
        val scored = SourceScorer().score(listOf(slow, fast))
        assertTrue(scored.first().url == "https://a", "低延迟应排前")
        assertTrue(scored.first().score > scored.last().score)
    }
}
