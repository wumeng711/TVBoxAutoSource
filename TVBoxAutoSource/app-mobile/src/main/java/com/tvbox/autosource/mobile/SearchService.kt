package com.tvbox.autosource.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.tvbox.autosource.core.AutoSearchEngine
import com.tvbox.autosource.core.SearchProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 后台搜寻前台服务：点击“后台自动搜寻”按钮后启动。
 * 在后台完成 抓取→校验→删无效→保留10个→写入配置，全程通知栏显示进度。
 */
class SearchService : Service() {

    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null
    private lateinit var engine: AutoSearchEngine
    private lateinit var store: ConfigStore

    override fun onCreate() {
        super.onCreate()
        engine = AutoSearchEngine(OkHttpFetcher())
        store = ConfigStore(this)
        createChannel()
        startForeground(NOTIF_ID, buildNotification("准备搜寻…", 0))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val onlyYear = intent?.getBooleanExtra(EXTRA_ONLY_YEAR, true) ?: true
        engine.setCustomSeeds(store.loadCustomSeeds())
        job?.cancel()
        job = scope.launch {
            // 监听进度更新通知
            launch {
                engine.progress.collectLatest { p ->
                    updateNotification(p.message, p.percent())
                }
            }
            val result = engine.run(onlyCurrentYear = onlyYear)
            store.saveResult(result)
            val cfg = engine.buildTvBoxConfig(result)
            store.saveConfigJson(cfg)
            // 完成后常驻通知提示
            val doneMsg = "完成：保留 ${result.keptCount} 个有效接口（多仓${result.multiRepoSources.size}/直播${result.liveSources.size}）"
            updateNotification(doneMsg, 100)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(CH_ID, "接口搜寻", NotificationManager.IMPORTANCE_LOW)
            ch.description = "后台自动搜寻数据源接口进度"
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String, progress: Int): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("TVBox 自动搜寻")
            .setContentText(text)
            .setProgress(100, progress, progress < 0)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotification(text: String, progress: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text, progress))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CH_ID = "autosearch"
        const val NOTIF_ID = 1001
        const val EXTRA_ONLY_YEAR = "only_year"
    }
}

private fun SearchProgress.percent(): Int =
    if (total > 0 && stage != SearchProgress.Stage.DONE)
        (done * 100 / total).coerceIn(0, 99)
    else if (stage == SearchProgress.Stage.DONE) 100 else -1
