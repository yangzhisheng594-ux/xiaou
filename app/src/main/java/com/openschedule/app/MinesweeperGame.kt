package com.openschedule.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos

private data class MineConfig(val n: Int, val mines: Int, val label: String)

private val MINE_CONFIGS = listOf(
    MineConfig(8, 10, "8×8 · 10 雷"),
    MineConfig(10, 20, "10×10 · 20 雷"),
)

@Composable
internal fun MinesweeperGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptic = LocalHapticFeedback.current
    var cfgIdx by rememberSaveable { mutableIntStateOf(0) }
    val cfg = MINE_CONFIGS[cfgIdx]
    var mines by remember(cfgIdx) { mutableStateOf(setOf<Int>()) }
    var revealed by remember(cfgIdx) { mutableStateOf(setOf<Int>()) }
    var flags by remember(cfgIdx) { mutableStateOf(setOf<Int>()) }
    var started by remember(cfgIdx) { mutableStateOf(false) }
    var over by remember(cfgIdx) { mutableStateOf("") }
    var seconds by remember(cfgIdx) { mutableIntStateOf(0) }
    var flagMode by remember(cfgIdx) { mutableStateOf(false) }
    var best by remember(cfgIdx) {
        mutableIntStateOf(prefs.getInt(if (cfg.n == 8) "best_minesweeper" else "best_mine10", 0))
    }
    val total = cfg.n * cfg.n

    fun reset(idx: Int = cfgIdx) {
        cfgIdx = idx
        val c = MINE_CONFIGS[idx]
        mines = emptySet()
        revealed = emptySet()
        flags = emptySet()
        started = false
        over = ""
        seconds = 0
        flagMode = false
        best = prefs.getInt(if (c.n == 8) "best_minesweeper" else "best_mine10", 0)
    }

    fun neighbors(idx: Int): List<Int> {
        val n = cfg.n
        val r = idx / n
        val c = idx % n
        val out = ArrayList<Int>(8)
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            val nr = r + dr
            val nc = c + dc
            if (nr in 0 until n && nc in 0 until n) out.add(nr * n + nc)
        }
        return out
    }

    fun mineCount(idx: Int): Int = neighbors(idx).count { it in mines }

    fun generate(safe: Int) {
        val zone = neighbors(safe).toSet() + safe
        val pool = (0 until total).filter { it !in zone }.shuffled()
        mines = pool.take(min(cfg.mines, pool.size)).toSet()
    }

    fun toggleFlag(idx: Int) {
        if (over != "" || idx in revealed) return
        flags = if (idx in flags) flags - idx else flags + idx
        GameSound.play(Sfx.TICK, 0.45f)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun reveal(idx: Int) {
        if (over != "" || idx in flags || idx in revealed) return
        if (!started) {
            generate(idx)
            started = true
        }
        if (idx in mines) {
            over = "lost"
            GameSound.play(Sfx.SAD_TROMBONE, 0.65f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            return
        }
        val queue = ArrayDeque<Int>()
        queue.add(idx)
        val opened = revealed.toMutableSet()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur in opened || cur in flags) continue
            opened.add(cur)
            if (mineCount(cur) == 0) {
                for (nb in neighbors(cur)) {
                    if (nb !in mines && nb !in opened && nb !in flags) queue.add(nb)
                }
            }
        }
        revealed = opened
        GameSound.play(if (mineCount(idx) == 0) Sfx.POP else Sfx.TICK, 0.45f)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (revealed.size >= total - cfg.mines) {
            over = "won"
            GameSound.play(Sfx.TADA, 0.7f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val key = if (cfg.n == 8) "best_minesweeper" else "best_mine10"
            if (best == 0 || seconds < best) {
                best = seconds
                prefs.edit().putInt(key, seconds).apply()
            }
        }
    }

    LaunchedEffect(started, over) {
        while (started && over == "") {
            delay(1000)
            seconds++
        }
    }

    val measurer = rememberTextMeasurer()
    val numColors = listOf(
        Color(0xFF1D4ED8), Color(0xFF15803D), Color(0xFFDC2626), Color(0xFF4338CA),
        Color(0xFF9A3412), Color(0xFF0E7490), Color(0xFF111827), Color(0xFF6B7280),
    )

    GameShell(
        title = "扫雷",
        onBack = onBack,
        subtitle = "第一次点开保证安全；数字表示周围 8 格的雷数。长按或切到插旗模式标雷。",
        trailing = { TextButton(onClick = { reset() }) { Text("重开") } },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MINE_CONFIGS.forEachIndexed { i, c ->
                FilterChip(selected = cfgIdx == i, onClick = { reset(i) }, label = { Text(c.label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            StatChip("剩余雷数", "${(cfg.mines - flags.size).coerceAtLeast(0)}", Modifier.weight(1f))
            StatChip("用时", "%02d:%02d".format(seconds / 60, seconds % 60), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            FilterChip(selected = flagMode, onClick = { flagMode = !flagMode }, label = { Text(if (flagMode) "插旗模式" else "翻格模式") })
            Text(
                if (best > 0) "最快 $best 秒" else "还没有通关记录",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFFB9CADB))
                .pointerInput(cfgIdx, over, revealed, flags, flagMode) {
                    fun idxAt(pos: Offset): Int? {
                        val n = cfg.n
                        val cell = min(size.width / n, size.height / n)
                        val ox = (size.width - cell * n) / 2f
                        val oy = (size.height - cell * n) / 2f
                        val c = ((pos.x - ox) / cell).toInt()
                        val r = ((pos.y - oy) / cell).toInt()
                        return if (c in 0 until n && r in 0 until n) r * n + c else null
                    }
                    detectTapGestures(
                        onTap = { pos ->
                            idxAt(pos)?.let { if (flagMode) toggleFlag(it) else reveal(it) }
                        },
                        onLongPress = { pos -> idxAt(pos)?.let { toggleFlag(it) } },
                    )
                },
        ) {
            val n = cfg.n
            val cell = min(size.width / n, size.height / n)
            val ox = (size.width - cell * n) / 2f
            val oy = (size.height - cell * n) / 2f
            val gap = cell * 0.045f
            for (r in 0 until n) for (c in 0 until n) {
                val idx = r * n + c
                val left = ox + c * cell + gap / 2f
                val top = oy + r * cell + gap / 2f
                val boxSize = cell - gap
                val isMineShown = over == "lost" && idx in mines
                val isOpen = idx in revealed || isMineShown
                if (!isOpen) {
                    drawRoundRect(
                        color = Color(0xFF5E86B0),
                        topLeft = Offset(left, top),
                        size = Size(boxSize, boxSize),
                        cornerRadius = CornerRadius(cell * 0.14f),
                    )
                    drawRoundRect(
                        color = Color(0xFF8EB1D4),
                        topLeft = Offset(left + boxSize * 0.1f, top + boxSize * 0.1f),
                        size = Size(boxSize * 0.8f, boxSize * 0.28f),
                        cornerRadius = CornerRadius(cell * 0.09f),
                    )
                    if (idx in flags) {
                        val cx = left + boxSize / 2f
                        val cy = top + boxSize / 2f
                        drawLine(
                            color = Color(0xFFF8FAFC),
                            start = Offset(cx - boxSize * 0.05f, cy + boxSize * 0.28f),
                            end = Offset(cx - boxSize * 0.05f, cy - boxSize * 0.28f),
                            strokeWidth = cell * 0.05f,
                        )
                        val tri = Path().apply {
                            moveTo(cx - boxSize * 0.05f, cy - boxSize * 0.28f)
                            lineTo(cx + boxSize * 0.28f, cy - boxSize * 0.12f)
                            lineTo(cx - boxSize * 0.05f, cy + boxSize * 0.04f)
                            close()
                        }
                        drawPath(tri, Color(0xFFE23D3D))
                        drawRoundRect(
                            color = Color(0xFFF8FAFC),
                            topLeft = Offset(cx - boxSize * 0.24f, cy + boxSize * 0.22f),
                            size = Size(boxSize * 0.38f, boxSize * 0.09f),
                            cornerRadius = CornerRadius(cell * 0.04f),
                        )
                    }
                    if (over == "lost" && idx !in mines && idx in flags) {
                        drawLine(
                            color = Color(0xFFDC2626),
                            start = Offset(left + boxSize * 0.22f, top + boxSize * 0.22f),
                            end = Offset(left + boxSize * 0.78f, top + boxSize * 0.78f),
                            strokeWidth = cell * 0.06f,
                        )
                        drawLine(
                            color = Color(0xFFDC2626),
                            start = Offset(left + boxSize * 0.78f, top + boxSize * 0.22f),
                            end = Offset(left + boxSize * 0.22f, top + boxSize * 0.78f),
                            strokeWidth = cell * 0.06f,
                        )
                    }
                } else {
                    drawRoundRect(
                        color = if (isMineShown) Color(0xFFF6C6C6) else Color(0xFFEAF0F6),
                        topLeft = Offset(left, top),
                        size = Size(boxSize, boxSize),
                        cornerRadius = CornerRadius(cell * 0.12f),
                    )
                    drawRoundRect(
                        color = Color(0xFFCBD5E1),
                        topLeft = Offset(left, top),
                        size = Size(boxSize, boxSize),
                        cornerRadius = CornerRadius(cell * 0.12f),
                        style = Stroke(width = cell * 0.025f),
                    )
                    val cx = left + boxSize / 2f
                    val cy = top + boxSize / 2f
                    if (isMineShown) {
                        drawCircle(color = Color(0xFF1F2937), radius = cell * 0.2f, center = Offset(cx, cy))
                        for (k in 0 until 8) {
                            val ang = k * Math.PI / 4.0
                            drawLine(
                                color = Color(0xFF1F2937),
                                start = Offset(cx + cos(ang).toFloat() * cell * 0.14f, cy + sin(ang).toFloat() * cell * 0.14f),
                                end = Offset(cx + cos(ang).toFloat() * cell * 0.3f, cy + sin(ang).toFloat() * cell * 0.3f),
                                strokeWidth = cell * 0.04f,
                            )
                        }
                    } else if (idx in revealed) {
                        val cnt = mineCount(idx)
                        if (cnt > 0) {
                            val layout = measurer.measure(
                                AnnotatedString(cnt.toString()),
                                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = (cell * 0.48f).toSp()),
                            )
                            drawText(
                                layout,
                                color = numColors[(cnt - 1) % numColors.size],
                                topLeft = Offset(cx - layout.size.width / 2f, cy - layout.size.height / 2f),
                            )
                        }
                    }
                }
            }
        }
        when (over) {
            "won" -> Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "雷区清空！用时 $seconds 秒${if (best == seconds) " · 新纪录" else ""}",
                    modifier = Modifier.padding(14.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            "lost" -> Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        "踩到雷了，再来一局。",
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Button(onClick = { reset() }) { Text("重开") }
                }
            }
            else -> Text(
                "点格子翻开；长按格子标旗。数字 1–8 是周围雷数。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}