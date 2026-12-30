package com.tvbox.autosource.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.tvbox.autosource.core.AutoSearchEngine
import com.tvbox.autosource.core.SearchProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object TvSearchEngineHolder {
    private val engine = AutoSearchEngine(OkHttpFetcher())
    private val running = MutableStateFlow(false)

    fun isRunning() = running.value

    /** 前台调用：返回搜寻结果（可空） */
    suspend fun run(ctx: Context, onlyYear: Boolean, onProgress: (SearchProgress) -> Unit): String? {
        if (running.value) return null
        running.value = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        return try {
            val job = scope.launch {
                engine.progress.collect { onProgress(it) }
            }
            try {
                val result = engine.run(onlyCurrentYear = onlyYear, keepTotal = 10)
                if (result == null) {
                    null
                } else {
                    val msg = "保留 ${result.keptCount} 个有效接口"
                    TvConfigStore.save(ctx, msg, engine.buildConfig(result))
                    msg
                }
            } finally {
                job.cancel()
            }
        } catch (t: Throwable) {
            onProgress(SearchProgress(SearchProgress.Stage.ERROR, 0, 0, t.message ?: "搜寻失败"))
            null
        } finally {
            running.value = false
            scope.cancel()
        }
    }
}

class TvSearchService : LifecycleService() {
    companion object {
        const val CH_ID = "tv_autosearch"
        const val NOTIF_ID = 1002
        const val EXTRA_ONLY_YEAR = "only_year"

        fun start(ctx: Context, onlyYear: Boolean) {
            val i = Intent(ctx, TvSearchService::class.java).putExtra(EXTRA_ONLY_YEAR, onlyYear)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = NotificationManagerCompat.from(this)
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CH_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("后台搜寻接口").build()
        )
        val notif = NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("盒子源助手")
            .setContentText("搜寻中…")
            .setProgress(100, 0, true)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, notif)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val onlyYear = intent?.getBooleanExtra(EXTRA_ONLY_YEAR, true) ?: true
        lifecycleScope.launch(Dispatchers.Default) {
            try {
                TvSearchEngineHolder.run(this@TvSearchService, onlyYear) { /* 后台仅通知，不更新界面 */ }
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
}
