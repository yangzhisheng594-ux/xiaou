package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.core.ui.LocalFloatingNavSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 小游戏全服排行榜（前 100 名 + 我的名次 + 改昵称）。失败不弹窗，只在页内提示重试。 */
@Composable
internal fun LeaderboardPage(
    game: String,
    title: String,
    uid: String,
    localBest: Int = 0,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onBack() }
    var board by remember { mutableStateOf<GamesApi.Board?>(null) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var autoSubmitted by remember { mutableStateOf(false) }
    var nick by remember { mutableStateOf(GameCloud.nick(context)) }
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refresh) {
        loading = true
        failed = false
        val first = withContext(Dispatchers.IO) { GamesApi.board(game, uid) }.getOrNull()
        if (first == null) {
            failed = true
            loading = false
            return@LaunchedEffect
        }
        var b = first
        // 还没结束过整局 / 上次没提交成功：进榜页自动把本地最高分补交一次，自己的成绩不能消失
        if (b.me == null && localBest > 0 && !autoSubmitted && GameCloud.enabled) {
            autoSubmitted = true
            val submitName = GameCloud.nick(context).ifBlank { "匿名玩家" }
            val after = withContext(Dispatchers.IO) {
                GamesApi.submitScore(game, uid, submitName, localBest)
                GamesApi.board(game, uid)
            }
            after.onSuccess { b = it }
        }
        board = b
        loading = false
    }

    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 16.dp, bottom = LocalFloatingNavSpace.current + 12.dp),
    ) {
        CampusTitle("$title · 排行榜", onBack, trailing = {
            if (nick.isNotBlank()) TextButton({ editing = true }) { Text("改昵称") }
        })
        Text(
            "全服前 100 名 · 只上传分数、昵称和匿名设备 ID",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
        )
        Spacer(Modifier.height(10.dp))
        when {
            loading && board == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            failed && board == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("网络开小差了", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ refresh++ }) { Text("重试") }
            }
            else -> {
                val b = board
                if (b != null) {
                    if (b.list.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                if (localBest > 0) "本地最高 $localBest 分，正在提交上榜" else "还没有人上榜，打完一局自动上榜",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp,
                            )
                        }
                    } else {
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(b.list.size, key = { index -> "${index}-${b.list[index].rank}-${b.list[index].name}" }) { index ->
                                LeaderboardRow(b.list[index])
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val me = b.me
                            Column(Modifier.weight(1f)) {
                                Text(if (me != null) "我的名次：全服第 ${me.rank} 名" else "还没上榜", fontWeight = FontWeight.SemiBold)
                                Text(
                                    when {
                                        me != null -> "${me.name} · ${me.score} 分"
                                        localBest > 0 -> "本地最高 $localBest 分 · 点右侧提交"
                                        else -> "打完一局自动提交（需联网）"
                                    },
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (me == null) {
                                if (localBest > 0) {
                                    TextButton({
                                        scope.launch {
                                            val submitName = nick.ifBlank { "匿名玩家" }
                                            val res = withContext(Dispatchers.IO) {
                                                GamesApi.submitScore(game, uid, submitName, localBest)
                                            }
                                            if (res.isSuccess) {
                                                autoSubmitted = true
                                                refresh++
                                            }
                                        }
                                    }) { Text("上榜") }
                                } else {
                                    TextButton({ editing = true }) { Text(if (nick.isBlank()) "设昵称" else "改昵称") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editing) {
        NickDialog(
            current = nick,
            onDismiss = { editing = false },
            onSave = { newName ->
                editing = false
                nick = newName
                GameCloud.setNick(context, newName)
                // 已上榜的人改名：用现有最高分补交一次，服务端分数不变也会更新昵称
                val score = board?.me?.score ?: localBest
                if (score > 0) {
                    scope.launch {
                        withContext(Dispatchers.IO) { GamesApi.submitScore(game, uid, newName, score) }
                        refresh++
                    }
                }
            },
        )
    }
}

@Composable
private fun LeaderboardRow(e: GamesApi.BoardEntry) {
    val highlight = e.me
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val medal = when (e.rank) {
                1 -> "🥇"
                2 -> "🥈"
                3 -> "🥉"
                else -> "${e.rank}"
            }
            Text(medal, fontWeight = FontWeight.Bold, fontSize = if (e.rank <= 3) 18.sp else 15.sp, modifier = Modifier.width(40.dp))
            Text(
                if (e.me) "${e.name}（我）" else e.name,
                Modifier.weight(1f),
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${e.score} 分", fontWeight = FontWeight.Bold)
        }
    }
}

/** 上榜昵称弹窗：最多 12 个字，去控制字符；留空则按匿名玩家处理。 */
@Composable
internal fun NickDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("上榜昵称") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw ->
                        text = raw.filter { it >= ' ' && it != '<' && it != '>' }.take(12)
                    },
                    singleLine = true,
                    placeholder = { Text("最多 12 个字，可匿名") },
                )
                Spacer(Modifier.height(6.dp))
                Text("只展示昵称，不会上传学号、姓名或手机号", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton({
                val name = text.trim().ifBlank { "匿名玩家" }
                onSave(name)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}