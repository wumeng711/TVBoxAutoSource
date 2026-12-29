package com.tvbox.autosource.mobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tvbox.autosource.core.AutoSearchEngine
import com.tvbox.autosource.core.SearchProgress
import com.tvbox.autosource.mobile.databinding.ActivityMainBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var store: ConfigStore
    private lateinit var engine: AutoSearchEngine
    private val adapter = ResultAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        store = ConfigStore(this)
        engine = AutoSearchEngine(OkHttpFetcher())

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter

        b.swOnlyYear.isChecked = store.onlyCurrentYear
        b.swOnlyYear.setOnCheckedChangeListener { _, checked ->
            store.onlyCurrentYear = checked
        }

        // 后台自动搜寻按钮 -> 启动前台服务
        b.btnBackground.setOnClickListener {
            store.onlyCurrentYear = b.swOnlyYear.isChecked
            startSearchService()
            Toast.makeText(this, "已在后台开始搜寻，可查看通知栏进度", Toast.LENGTH_SHORT).show()
        }

        // 前台即时搜寻按钮（当前界面直接跑，便于查看实时进度）
        b.btnForeground.setOnClickListener {
            store.onlyCurrentYear = b.swOnlyYear.isChecked
            runForegroundSearch()
        }

        // 导出配置
        b.btnExport.setOnClickListener {
            val cfg = store.loadConfigJson()
            if (cfg == null) {
                Toast.makeText(this, "还没有配置，请先搜寻", Toast.LENGTH_SHORT).show()
            } else {
                shareText(cfg)
            }
        }

        // 展示上次结果
        store.loadResult()?.let { showResult(it.multiRepoSources + it.liveSources) }
    }

    private fun startSearchService() {
        val intent = Intent(this, SearchService::class.java).apply {
            putExtra(SearchService.EXTRA_ONLY_YEAR, b.swOnlyYear.isChecked)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
    }

    private fun runForegroundSearch() {
        engine.setCustomSeeds(store.loadCustomSeeds())
        b.btnForeground.isEnabled = false
        lifecycleScope.launch {
            launch {
                engine.progress.collectLatest { p ->
                    b.tvStatus.text = p.message
                    b.progressBar.progress = p.percent()
                }
            }
            val result = engine.run(onlyCurrentYear = b.swOnlyYear.isChecked)
            store.saveResult(result)
            val cfg = engine.buildTvBoxConfig(result)
            store.saveConfigJson(cfg)
            showResult(result.multiRepoSources + result.liveSources)
            b.btnForeground.isEnabled = true
            Toast.makeText(this@MainActivity,
                "保留 ${result.keptCount} 个有效接口", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showResult(list: List<com.tvbox.autosource.core.ValidatedSource>) {
        adapter.submit(list)
        b.tvCount.text = "有效接口：${list.size} / 10"
    }

    private fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "导出 TVBox 配置"))
    }
}

private fun SearchProgress.percent(): Int =
    if (total > 0 && stage != SearchProgress.Stage.DONE)
        (done * 100 / total).coerceIn(0, 99)
    else if (stage == SearchProgress.Stage.DONE) 100 else -1
