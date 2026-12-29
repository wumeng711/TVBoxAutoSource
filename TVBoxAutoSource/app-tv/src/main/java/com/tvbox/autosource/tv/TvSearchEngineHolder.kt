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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object TvSearchEngineHolder {
    private val engine = AutoSearchEngine(OkHttpFetcher())
    private val running = MutableStateFlow(false)

    fun isRunning() = running.value

    suspend fun run(ctx: Context, onlyYear: Boolean, onProgress: (SearchProgress) -> Unit) {
        if (running.value) return
        running.value = true
        try {
            val job = kotlinx.coroutines.launch(Dispatchers.Default) {
                engine.progress.collect { onProgress(it) }
            }
            try {
                val result = engine.run(onlyCurrentYear = onlyYear, keepTotal = 10)
                TvConfigStore.save(ctx, "保留 ${result.keptCount} 个有效接口",
                    engine.buildConfig(result))
            } finally {
                job.cancel()
            }
        } catch (t: Throwable) {
            onProgress(SearchProgress(SearchProgress.Stage.ERROR, 0, 0, t.message ?: "搜寻失败"))
        } finally {
            running.value = false
        }
    }

    internal suspend fun runInService(ctx: Context, onlyYear: Boolean) {
        val nm = NotificationManagerCompat.from(ctx)
        run(ctx, onlyYear) { p ->
            val notif = NotificationCompat.Builder(ctx, TvSearchService.CH_ID)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentTitle("盒子源助手")
                .setContentText(p.message)
                .setProgress(p.total.coerceAtLeast(0), p.done, p.total <= 0)
                .setOngoing(true)
                .build()
            try {
                nm.notify(TvSearchService.NOTIF_ID, notif)
            } catch (_: SecurityException) {
            }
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
            TvSearchEngineHolder.runInService(this@TvSearchService, onlyYear)
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
