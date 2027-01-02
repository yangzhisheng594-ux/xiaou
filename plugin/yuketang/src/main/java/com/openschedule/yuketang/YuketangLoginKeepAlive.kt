package com.openschedule.yuketang

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * 扫码跳去微信期间保活：ColorOS 会把后台的小U立即冻结并掐断 /app-web-login 长轮询连接，
 * 微信确认后服务端一次性结果就丢了（真机日志：切微信后 SocketException: Software caused connection abort）。
 * 用前台服务让进程在微信授权期间保持存活，原长连接才能收到确认结果。
 */
object YuketangLoginKeepAlive {
    private const val CHANNEL_ID = "ykt_login_wait"
    private const val NOTICE_ID = 0x594B54
    internal const val SERVICE_NOTICE_ID = NOTICE_ID

    fun start(context: Context) {
        runCatching {
            val intent = Intent(context, YuketangLoginKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        }
    }

    fun stop(context: Context) {
        runCatching { context.stopService(Intent(context, YuketangLoginKeepAliveService::class.java)) }
    }

    internal fun buildNotification(context: Context): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager?.getNotificationChannel(CHANNEL_ID) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "雨课堂登录", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "等待微信扫码授权期间保持登录连接"
                    setShowBadge(false)
                },
            )
        }
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("正在等待雨课堂扫码确认")
            .setContentText("在微信授权后切回小U即可完成登录")
            .setOngoing(true)
            .build()
    }
}

class YuketangLoginKeepAliveService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notice = YuketangLoginKeepAlive.buildNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(YuketangLoginKeepAlive.SERVICE_NOTICE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(YuketangLoginKeepAlive.SERVICE_NOTICE_ID, notice)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
