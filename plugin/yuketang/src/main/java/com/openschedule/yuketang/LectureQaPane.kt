package com.openschedule.yuketang

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.XiaouLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface LectureQaState {
    object Idle : LectureQaState
    object Loading : LectureQaState
    data class Hits(val query: String, val hits: List<LectureSearchHit>) : LectureQaState
    data class Answer(val answer: LectureAnswer) : LectureQaState
    data class Error(val message: String) : LectureQaState
}

/**
 * 雨课堂课件文本的检索与问答页（LecturePipeline 的 UI 入口）：
 * 文本来自课件页人工补充的文字（SlideTextSource.MANUAL）；
 * 检索 = 本地全文检索；问答 = 检索命中片段 + 小U AI 网关（未配置/失败时回退摘录式回答），回答始终带来源页。
 */
@Composable
internal fun LectureQaPane(courseName: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { LectureContentStore(context) }
    val answerer = remember { GatewayLectureAnswerer(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var state by remember { mutableStateOf<LectureQaState>(LectureQaState.Idle) }
    var textDocs by remember { mutableStateOf<Int?>(null) }
    BackHandler { onBack() }
    LaunchedEffect(Unit) {
        textDocs = withContext(Dispatchers.IO) {
            runCatching { store.documents().count { d -> d.pages.any { it.text.isNotBlank() } } }.getOrDefault(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        YktTop("课件搜索与问答", courseName, onBack = onBack)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(100) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("输入关键词检索，或直接提问") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = query.isNotBlank() && state != LectureQaState.Loading,
                    onClick = {
                        val q = query.trim()
                        state = LectureQaState.Loading
                        scope.launch {
                            val hits = withContext(Dispatchers.IO) { runCatching { store.search(q, 10) }.getOrDefault(emptyList()) }
                            state = LectureQaState.Hits(q, hits)
                        }
                    },
                ) { Text("检索课件") }
                OutlinedButton(
                    enabled = query.isNotBlank() && state != LectureQaState.Loading,
                    onClick = {
                        val q = query.trim()
                        state = LectureQaState.Loading
                        scope.launch {
                            state = runCatching { LectureQaState.Answer(answerLectureQuestion(store, q, answerer)) }
                                .getOrElse { LectureQaState.Error(it.message ?: "问答失败") }
                        }
                    },
                ) { Text("问 AI") }
            }
            Spacer(Modifier.height(10.dp))
            val n = textDocs
            if (n == 0) {
                Text(
                    "课件文本库还是空的：打开任意一份课件，在页面下方点「补充文字」录入这一页内容，就能在这里检索和提问。",
                    fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFF8A8F99),
                )
            } else if (n != null) {
                Text("已收录 $n 份带文字的课件", fontSize = 12.sp, color = Color(0xFF8A8F99))
            }
            when (val s = state) {
                LectureQaState.Idle -> Unit
                LectureQaState.Loading -> Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
                    XiaouLoader(size = 28.dp)
                }
                is LectureQaState.Error -> Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 14.dp))
                is LectureQaState.Hits -> LazyColumn(
                    Modifier.fillMaxSize().padding(top = 8.dp),
                    contentPadding = PaddingValues(bottom = LocalFloatingNavSpace.current + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (s.hits.isEmpty()) item { Text("课件文字里没有找到「${s.query}」", fontSize = 14.sp, color = Color(0xFF8A8F99)) }
                    items(s.hits) { hit ->
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F7FA))) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("《${hit.title}》第 ${hit.pageIndex} 页", fontSize = 12.sp, color = Color(0xFF3A7BF7), fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(hit.excerpt, fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFF222222))
                            }
                        }
                    }
                }
                is LectureQaState.Answer -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 2.dp)) {
                    Text("回答", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(s.answer.text, fontSize = 15.sp, lineHeight = 22.sp, color = Color(0xFF222222))
                    if (s.answer.sources.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text("来源", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        s.answer.sources.forEach { src ->
                            Text(
                                "· 《${src.title}》第 ${src.pageIndex} 页：${src.excerpt.take(60)}",
                                fontSize = 12.sp, lineHeight = 18.sp, color = Color(0xFF8A8F99),
                            )
                        }
                    }
                    Spacer(Modifier.height(LocalFloatingNavSpace.current + 24.dp))
                }
            }
        }
    }
}
