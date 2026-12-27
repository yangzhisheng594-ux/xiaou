package com.openschedule.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wangzan101.mika.core.trigger.nextCalendarAt
import java.time.*
import java.time.format.DateTimeFormatter

internal fun reminderAt(date: LocalDate, time: LocalTime, zone: ZoneId): Long =
    nextCalendarAt(time.toString(), zone.id, emptyList(), date.atStartOfDay(zone).toInstant().toEpochMilli() - 1)

@Composable
internal fun TaskItem(task: String, complete: () -> Unit) {
    val context = LocalContext.current
    val store = remember { TaskReminders(context) }
    var at by remember(task) { mutableLongStateOf(store.time(task)) }
    var frequency by remember(task) { mutableStateOf(store.frequency(task)) }
    var choice by remember { mutableStateOf(frequency) }
    DisposableEffect(store, task) {
        val unsubscribe = store.watch(task) { at = store.time(task); frequency = store.frequency(task) }
        onDispose { unsubscribe() }
    }
    var choosing by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    var date by remember { mutableStateOf(LocalDate.now(zone)) }
    var time by remember { mutableStateOf(LocalTime.NOON) }
    var error by remember { mutableStateOf("") }
    fun save() {
        if (!store.enabled()) { error = "请在系统设置中允许小U发送待办通知。"; return }
        val due = reminderAt(date, time, zone)
        if (due <= System.currentTimeMillis()) { error = "请选择将来的时间。"; return }
        runCatching { store.set(task, due, choice, zone) }.onSuccess {
            at = due
            frequency = choice
            choosing = false
            Toast.makeText(context, "提醒已设置", Toast.LENGTH_SHORT).show()
        }.onFailure { error = "系统未接受提醒，请检查系统设置。" }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && choosing) save() else error = "未授予通知权限，待办仍会保留。"
    }
    ListItem(headlineContent = { Text(task) }, leadingContent = {
        Checkbox(false, { store.cancel(task); complete() })
    }, supportingContent = {
        if (at != 0L) {
            val whenText = Instant.ofEpochMilli(kotlin.math.abs(at)).atZone(zone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            Text(if (at < 0 || at <= System.currentTimeMillis()) "已到期 · $whenText" else "${frequency.label} · 下次 $whenText")
        }
    }, trailingContent = { IconButton({
        error = ""; choice = frequency
        val start = if (at > System.currentTimeMillis()) Instant.ofEpochMilli(at).atZone(zone) else ZonedDateTime.now(zone).plusHours(1)
        date = start.toLocalDate(); time = start.toLocalTime().withSecond(0).withNano(0)
        choosing = true
    }) { Icon(Icons.Rounded.Alarm, "设置提醒") } })
    if (!choosing) return
    AlertDialog(onDismissRequest = { choosing = false }, title = { Text("设置待办提醒") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(task)
            Row {
                TextButton({
                    DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d); error = "" },
                        date.year, date.monthValue - 1, date.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() }.show()
                }) { Text(date.toString()) }
                TextButton({
                    TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m); error = "" }, time.hour, time.minute, true).show()
                }) { Text(time.toString()) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Repeat.entries.forEach { item -> FilterChip(choice == item, { choice = item }, { Text(item.label) }) }
            }
            if (choice == Repeat.WEEKLY) Text("每周${"一二三四五六日"[date.dayOfWeek.value - 1]} $time 提醒")
            Text("按设置时的时区提醒，系统省电可能推迟通知。完成待办会取消后续提醒。")
            if (at != 0L) TextButton({ store.cancel(task); at = 0; choosing = false }) { Text("移除提醒") }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton({
        if (reminderAt(date, time, zone) <= System.currentTimeMillis()) error = "请选择将来的时间。"
        else if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else save()
    }) { Text("确认提醒") } }, dismissButton = { TextButton({ choosing = false }) { Text("取消") } })
}
