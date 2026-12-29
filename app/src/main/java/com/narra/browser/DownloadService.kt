package com.narra.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** 保存の待機中と実行中に常駐通知を出して、画面を閉じてもアプリが終了されにくくする */
class DownloadService : Service() {
    companion object {
        private const val CANCEL = "com.narra.browser.CANCEL_DOWNLOADS"
        private val main = Handler(Looper.getMainLooper())
        private var count = 0
        private var instance: DownloadService? = null

        /** 画面の操作(メインスレッド)から呼ぶ */
        fun begin(ctx: Context) {
            count++
            runCatching { ctx.startForegroundService(Intent(ctx, DownloadService::class.java)) }
        }

        fun end() {
            main.post {
                if (count > 0) count--
                if (count == 0) instance?.stopSelf()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("media_dl", "ダウンロード", NotificationManager.IMPORTANCE_LOW))
        val cancel = PendingIntent.getService(this, 0,
            Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, "media_dl")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("動画・音声の保存")
            .setContentText("待機中または保存中です")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "すべて中止", cancel).build())
            .build()
        startForeground(7300, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == CANCEL) {
            MediaGrabber.cancel()
            YtGrabber.cancel()
        }
        // 通知を出す前に終わっていた場合は、すぐ閉じる
        if (count == 0) stopSelf()
        return START_NOT_STICKY
    }

    /** Android 15 以降は、この種類の常駐に時間の上限がある */
    override fun onTimeout(startId: Int, fgsType: Int) {
        MediaGrabber.cancel()
        YtGrabber.cancel()
        stopSelf()
    }
}
