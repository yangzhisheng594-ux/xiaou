package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import com.openschedule.app.hop.rememberGameHaptics

private data class QuizQuestion(val clue: String, val answer: String, val options: List<String>, val note: String)

private val HZAU_QUIZ = listOf(
    QuizQuestion(
        "刻着「勤读力耕，立己达人」八个字的校园地标是什么？",
        "校训石",
        listOf("校训石", "主楼", "图书馆", "西大门"),
        "「勤读力耕，立己达人」是华农校训。",
    ),
    QuizQuestion(
        "华农人查资料、自习常去的「知识仓库」是哪里？",
        "图书馆",
        listOf("图书馆", "第二运动场", "第三实验楼", "西大门"),
        "图书馆是校园里借阅和自习的主要场所。",
    ),
    QuizQuestion(
        "新生报到时最爱拍照打卡的校园大门是哪一座？",
        "西大门",
        listOf("西大门", "校训石", "南湖·狮子山", "主楼"),
        "西大门是华农校园的经典打卡地标。",
    ),
    QuizQuestion(
        "狮子山脚下、名字里带「湖」的校园地标是哪一个？",
        "南湖·狮子山",
        listOf("南湖·狮子山", "图书馆", "第三教学楼", "第二运动场"),
        "华农依狮子山、傍南湖，「南湖·狮子山」是标志性风景。",
    ),
    QuizQuestion(
        "「勤读力耕，____」——华农校训的下半句是？",
        "立己达人",
        listOf("立己达人", "实事求是", "自强不息", "厚德载物"),
        "完整校训：勤读力耕，立己达人。",
    ),
    QuizQuestion(
        "名字里带「第三」、很多公共课会去的教学楼是哪一座？",
        "第三教学楼",
        listOf("第三教学楼", "第三实验楼", "第二运动场", "西大门"),
        "第三教学楼是华农校园地标之一。",
    ),
    QuizQuestion(
        "做实验、上实践课常去的「第三实验楼」是哪一座？",
        "第三实验楼",
        listOf("第三实验楼", "第三教学楼", "主楼", "图书馆"),
        "第三实验楼是华农校园地标之一。",
    ),
    QuizQuestion(
        "体测、跑步和运动会常用的运动场是哪一座？",
        "第二运动场",
        listOf("第二运动场", "南湖·狮子山", "第三实验楼", "校训石"),
        "第二运动场是华农校园地标之一。",
    ),
    QuizQuestion(
        "华农校园里名字带「第四」的教学楼是哪一座？",
        "第四教学楼",
        listOf("第四教学楼", "第三教学楼", "主楼", "西大门"),
        "第四教学楼是华农校园地标之一。",
    ),
    QuizQuestion(
        "华农校园紧邻的山是哪一座？",
        "狮子山",
        listOf("狮子山", "喻家山", "南望山", "桂子山"),
        "华农坐落于狮子山脚下。",
    ),
)

private data class QuizRound(val question: QuizQuestion, val options: List<String>)

private fun newQuizRounds(): List<QuizRound> = HZAU_QUIZ.shuffled().map { q ->
    QuizRound(q, q.options.shuffled())
}

@Composable
internal fun HzauQuizGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptics = rememberGameHaptics()
    var rounds by remember { mutableStateOf(newQuizRounds()) }
    var index by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<String?>(null) }
    var score by remember { mutableIntStateOf(0) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_guess", 0)) }
    val question = rounds.getOrNull(index) ?: rounds.first()
    val finished = index >= rounds.size

    fun restart() {
        rounds = newQuizRounds()
        index = 0
        selected = null
        score = 0
    }

    GameShell(
        "华农猜一猜",
        onBack,
        "看线索从四个选项里选出答案，共 ${rounds.size} 题，答对越多越好",
        trailing = { TextButton({ restart() }) { Text("重开") } },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("进度", if (finished) "已完成" else "${index + 1}/${rounds.size}", Modifier.weight(1f))
            StatChip("答对", score.toString(), Modifier.weight(1f))
            StatChip("最高", if (best > 0) "$best 题" else "-", Modifier.weight(1f))
        }
        if (finished) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            ) {
                Column(Modifier.padding(20.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    Text("答对了 $score / ${rounds.size} 题", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            score == rounds.size -> "华农活地图，全对！"
                            score >= rounds.size * 0.7 -> "很懂华农，新生问路可以找你。"
                            else -> "再玩一局，把华农地标认全。"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Button({ restart() }, Modifier.fillMaxWidth()) { Text("再来一局") }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("第 ${index + 1} 题", color = Color(0xFF2E9B6E), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(question.question.clue, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                }
            }
            question.options.forEach { option ->
                val isAnswer = option == question.question.answer
                val picked = selected == option
                val bg = when {
                    selected == null -> MaterialTheme.colorScheme.surface
                    isAnswer -> Color(0xFFDCFCE7)
                    picked -> Color(0xFFFEE2E2)
                    else -> MaterialTheme.colorScheme.surface
                }
                val border = when {
                    selected == null -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    isAnswer -> Color(0xFF16A34A)
                    picked -> Color(0xFFDC2626)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                }
                Surface(
                    onClick = {
                        if (selected == null) {
                            selected = option
                            if (isAnswer) {
                                score++
                                haptics.success()
                                GameSound.play(Sfx.CHIME, 0.85f, if (score % 5 == 0) 1.25f else 1f)
                            } else {
                                haptics.error()
                                GameSound.play(Sfx.SQUEAK, 0.7f)
                            }
                            if (score > best) {
                                best = score
                                prefs.edit().putInt("best_guess", best).apply()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = bg,
                    border = BorderStroke(1.5.dp, border),
                ) {
                    Text(option, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (selected != null) {
                val correct = selected == question.question.answer
                Text(
                    (if (correct) "答对了！" else "正确答案：${question.question.answer}。") + " ${question.question.note}",
                    color = if (correct) Color(0xFF166534) else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
                Button(
                    onClick = {
                        index++
                        selected = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (index == rounds.lastIndex) "查看结果" else "下一题") }
            }
        }
    }
}