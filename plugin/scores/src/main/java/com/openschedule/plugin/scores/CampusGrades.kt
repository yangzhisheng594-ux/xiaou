package com.openschedule.plugin.scores

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.CampusAccountStore
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun CampusGrades(store: CampusAccountStore, login: () -> Unit) {
    val account by store.account.collectAsStateWithLifecycle()
    val snapshot by store.scores.collectAsStateWithLifecycle()
    if (!account.isConfigured) {
        Text("登录后可查询各学期成绩，包括等级制课程。")
        Button(login) { Text("去登录华农账号") }
        Text("也可以在 GPA 页手动添加课程。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val scope = rememberCoroutineScope()
    var loading by remember(account.username) { mutableStateOf(false) }
    LaunchedEffect(snapshot.unread) { if (snapshot.unread) store.markScoresRead() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("智慧狮山 · ${snapshot.rows.size} 条成绩", style = MaterialTheme.typography.titleMedium)
            val stamp = if (snapshot.checkedAt == 0L) "尚未同步" else Instant.ofEpochMilli(snapshot.checkedAt)
                .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            Text(stamp, style = MaterialTheme.typography.bodySmall)
        }
        FilledTonalButton({
            loading = true
            scope.launch {
                try { store.fetchScoresFromLion() } finally { loading = false }
            }
        }, enabled = !loading) { Text(if (loading) "查询中…" else "查询成绩") }
    }
    if (snapshot.failed && !loading) {
        val reason = snapshot.lastError.ifBlank { "请连接校园网或 aTrust，检查登录状态后重试。" }
        Text("查询失败，未更新本机记录。$reason", color = MaterialTheme.colorScheme.error)
        TextButton(login) { Text("检查登录状态") }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("成绩更新红点")
            Text("进入学堂时检查，每 6 小时最多一次。仅应用内提示。", style = MaterialTheme.typography.bodySmall)
        }
        Switch(snapshot.enabled, store::enableScoreChecks, enabled = snapshot.checkedAt != 0L || snapshot.enabled)
    }
    Text(if (snapshot.checkedAt == 0L) "首次查询后可开启更新提醒。" else "成绩已加密保存在本机，退出账号后清除。GPA 页单独计算。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (snapshot.checkedAt > 0 && snapshot.rows.isEmpty()) Text("教务系统尚无成绩记录。")
    val terms = remember(snapshot.rows) { snapshot.rows.groupBy { it.term }.toSortedMap(reverseOrder()) }
    terms.forEach { (term, rows) ->
        Text(term.ifBlank { "未标学期" }, Modifier.padding(top = 16.dp),
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.name)
                    if (row.credit > 0) Text("${row.credit} 学分", style = MaterialTheme.typography.bodySmall)
                }
                Text(row.rawScore.ifBlank { "待公布" }, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider()
        }
    }
}
