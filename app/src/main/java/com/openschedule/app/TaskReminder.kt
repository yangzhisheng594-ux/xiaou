package com.openschedule.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.openschedule.R
import com.wangzan101.mika.core.trigger.nextCalendarAt
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

private const val CHANNEL = "campus_tasks"
private const val ALARM = "com.youyou.xiaou.REMIND"
private const val KEY = "alarm:"

internal enum class Repeat(val label: String) {
    ONCE("一次"), DAILY("每天"), WEEKLY("每周");

    fun next(first: Long, zone: ZoneId, now: Long): Long? {
        if (this == ONCE) return null
        val original = Instant.ofEpochMilli(first).atZone(zone)
        val days = if (this == WEEKLY) listOf(original.dayOfWeek.value) else emptyList()
        return nextCalendarAt(original.toLocalTime().toString(), zone.id, days, maxOf(first, now))
    }
}

internal class TaskReminders(private val context: Context) {
    private val prefs = context.getSharedPreferences("campus", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private fun alarm(id: String) = PendingIntent.getBroadcast(context, 0,
        Intent(context, TaskReminderReceiver::class.java).setAction(ALARM).setData(Uri.parse("xiaou://task/$id")),
        PendingIntent.FLAG_IMMUTABLE)

    fun enabled(): Boolean {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "待办提醒", NotificationManager.IMPORTANCE_DEFAULT))
        return notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    }

    fun time(task: String) = prefs.getLong(KEY + task, 0L)
    fun frequency(task: String) = Repeat.entries.find { it.name == prefs.getString("repeat:$task", null) } ?: Repeat.ONCE
    fun watch(task: String, changed: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY + task || key == "repeat:$task") changed()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    private fun id(task: String) = prefs.getString("taskId:" + task, null)

    fun set(task: String, at: Long, frequency: Repeat = Repeat.ONCE, zone: ZoneId = ZoneId.systemDefault()) {
        require(task.isNotBlank() && at > System.currentTimeMillis())
        val id = id(task) ?: UUID.randomUUID().toString()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(id))
        prefs.edit().putLong(KEY + task, at).putString("taskId:" + task, id)
            .putString("repeat:$task", frequency.name).putLong("first:$task", at).putString("zone:$task", zone.id).apply()
        notifications.cancel(id, 1)
    }

    fun cancel(task: String) {
        val id = id(task) ?: return
        alarms.cancel(alarm(id))
        notifications.cancel(id, 1)
        prefs.edit().remove(KEY + task).remove("taskId:" + task)
            .remove("repeat:$task").remove("first:$task").remove("zone:$task").apply()
    }

    fun receive(fired: String?, now: Long = System.currentTimeMillis()) {
        for (task in prefs.getString("tasks", "").orEmpty().lines()) {
            val id = id(task) ?: continue
            if (fired != null && fired != id) continue
            val at = time(task)
            if (at <= 0) continue
            if (at > now) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(id))
                continue
            }
            val zone = prefs.getString("zone:$task", null)?.let { ZoneId.of(it) } ?: ZoneId.systemDefault()
            val next = frequency(task).next(prefs.getLong("first:$task", at), zone, now)
            if (next != null) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(id))
            prefs.edit().putLong(KEY + task, next ?: -at).apply()
            if (!enabled() || (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) continue
            val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "todos"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val message = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_task_reminder)
                .setContentTitle("小U · 待办提醒").setContentText(task).setContentIntent(open)
                .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build()
            notifications.notify(id, 1, message)
        }
    }
}

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = when (intent.action) {
            ALARM -> intent.data?.lastPathSegment ?: return
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> null
            else -> return
        }
        TaskReminders(context).receive(id)
    }
}
