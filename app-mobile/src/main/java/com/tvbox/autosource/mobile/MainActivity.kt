package com.tvbox.autosource.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tvbox.autosource.core.AutoSearchEngine
import com.tvbox.autosource.core.SearchEvent
import com.tvbox.autosource.core.SearchProgress
import com.tvbox.autosource.core.SourceScorer
import com.tvbox.autosource.core.ValidatedSource
import com.tvbox.autosource.mobile.databinding.ActivityMainBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var store: AppSourceStore
    private lateinit var engine: AutoSearchEngine
    private val adapter = ListAdapter()
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        store = AppSourceStore(this)
        engine = AutoSearchEngine(OkHttpFetcher())

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter

        refreshCurrent()

        // ① 检测当前源
        b.btnCheckCurrent.setOnClickListener {
            val url = store.displayUrl()
            job?.cancel()
            job = lifecycleScope.launch {
                b.btnCheckCurrent.isEnabled = false
                b.tvCurState.text = "检测中…"
                val r = engine.checkCurrent(url)
                b.btnCheckCurrent.isEnabled = true
                if (r == null) {
                    b.tvCurState.text = "地址为空或检测失败"
                } else if (r.valid) {
                    val site = if (r.siteCount > 0) "${r.siteCount}个站点" else "${r.channelCount}个频道"
                    b.tvCurState.text = "✅ 可用：$site，延迟${r.latencyMs}ms"
                } else {
                    b.tvCurState.text = "❌ 已失效：${r.failReason}（建议点②搜索新源）"
                }
            }
        }

        // ② 搜索可用源并打分排序
        b.btnSearch.setOnClickListener {
            job?.cancel()
            b.btnSearch.isEnabled = false
            adapter.submit(emptyList())
            job = lifecycleScope.launch {
                engine.search(40).collect { ev ->
                    when (ev) {
                        is SearchEvent.Progress -> {
                            val p = ev.p
                            b.progressBar.isIndeterminate = false
                            b.progressBar.max = 100
                            b.progressBar.progress =
                                if (p.total > 0) p.done * 100 / p.total else 0
                            b.tvStatus.text = p.message
                        }
                        is SearchEvent.Done -> {
                            b.progressBar.progress = 100
                            b.tvStatus.text = "完成：可用 ${ev.ok} 个 / 共 ${ev.total} 个，排名第一的是最优源"
                            adapter.submit(ev.list)
                            b.btnSearch.isEnabled = true
                        }
                        is SearchEvent.Error -> {
                            b.progressBar.progress = 0
                            b.tvStatus.text = ev.msg
                            b.btnSearch.isEnabled = true
                        }
                    }
                }
            }
        }

        // 复制当前源地址，去 TVBox 里粘贴
        b.btnCopy.setOnClickListener {
            val url = store.displayUrl()
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("TVBox源地址", url))
            Toast.makeText(
                this,
                "已复制。去 TVBox：设置 → 配置地址，粘贴后确定",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun refreshCurrent() {
        b.tvCurName.text = store.displayName()
        b.tvCurUrl.text = store.displayUrl()
        b.tvCurState.text = if (store.isCustom()) "已采用自定义源" else "正在用内置默认源，还没替换过"
    }

    /** 结果列表：只在用户点“采用”时才写入本地 */
    private inner class ListAdapter : RecyclerView.Adapter<ListAdapter.VH>() {

        private val list = mutableListOf<ValidatedSource>()

        fun submit(items: List<ValidatedSource>) {
            list.clear()
            list.addAll(items)
            notifyDataSetChanged()
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.tvName)
            val type: TextView = v.findViewById(R.id.tvType)
            val url: TextView = v.findViewById(R.id.tvUrl)
            val meta: TextView = v.findViewById(R.id.tvMeta)
            val btn: Button = v.findViewById(R.id.btnUse)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_source, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = list.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val s = list[pos]
            h.name.text = s.name
            h.type.text = s.recommendLabel
            h.type.setTextColor(if (s.valid && s.score >= 70) 0xFF2E7D32.toInt() else 0xFF9E9E9E.toInt())
            h.url.text = s.url
            h.meta.text = "${s.scoreText}　评分${s.score}"
            h.meta.setTextColor(if (s.valid) 0xFF2E7D32.toInt() else 0xFFC62828.toInt())
            h.btn.isEnabled = s.valid
            h.btn.text = if (pos == 0 && s.valid) "采用最优" else "采用"
            h.btn.setOnClickListener {
                store.save(s.url, s.name)
                refreshCurrent()
                Toast.makeText(
                    this@MainActivity,
                    "已改为：${s.name}\n点下面的按钮复制地址，去TVBox粘贴",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
