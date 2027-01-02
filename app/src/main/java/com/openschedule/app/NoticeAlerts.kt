package com.openschedule.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.openschedule.R
import com.openschedule.core.data.NoticeItem

/**
 * 新公告系统提醒：同步后发现已订阅分类的新公告时发一条汇总通知，点击进入通知公告页。
 * 同类提醒合并为一条（固定通知 id），不会因为一次同步抓回多条而刷屏。
 */
internal class NoticeAlertNotifier(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    fun notify(items: List<NoticeItem>) {
        if (items.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "新公告提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val first = items.first()
        val title = if (items.size == 1) "小U公告 · ${first.category.label}" else "小U公告 · 新发布 ${items.size} 条"
        val body = if (items.size == 1) {
            first.title
        } else {
            items.take(3).joinToString("；") { it.title } + if (items.size > 3) " 等" else ""
        }
        val open = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "notices"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val message = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_task_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        notifications.notify(NOTICE_ID, 1, message)
    }

    private companion object {
        const val CHANNEL = "campus_notices"
        const val NOTICE_ID = "xiaou_notices"
    }
}
