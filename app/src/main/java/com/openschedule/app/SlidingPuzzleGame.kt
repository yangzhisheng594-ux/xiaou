package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

private fun slideSolved(n: Int) = IntArray(n * n) { if (it == n * n - 1) 0 else it + 1 }

private fun slideShuffle(n: Int): IntArray {
    val a = slideSolved(n)
    var blank = n * n - 1
    var last = -1
    repeat(n * n * 40) {
        val bx = blank % n
        val by = blank / n
        val next = buildList {
            if (bx > 0) add(blank - 1)
            if (bx < n - 1) add(blank + 1)
            if (by > 0) add(blank - n)
            if (by < n - 1) add(blank + n)
        }.filter { it != last }
        val pick = next[Random.nextInt(next.size)]
        a[blank] = a[pick].also { a[pick] = 0 }
        last = blank
        blank = pick
    }
    if (a.contentEquals(slideSolved(n))) a[blank] = a[blank - 1].also { a[blank - 1] = 0 }
    return a
}

@Composable
internal fun SlidingPuzzleGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptic = LocalHapticFeedback.current
    val dragThreshold = with(LocalDensity.current) { 28.dp.toPx() }
    var size by rememberSaveable { mutableIntStateOf(3) }
    var tiles by remember { mutableStateOf(slideShuffle(3)) }
    var moves by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var won by remember { mutableStateOf(false) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_slide3", 0)) }

    fun reset(n: Int = size) {
        size = n
        tiles = slideShuffle(n)
        moves = 0
        seconds = 0
        started = false
        won = false
        best = prefs.getInt("best_slide$n", 0)
    }

    fun trySwap(idx: Int) {
        if (won) return
        val blank = tiles.indexOf(0)
        val dx = abs(idx % size - blank % size)
        val dy = abs(idx / size - blank / size)
        if (dx + dy != 1) return
        tiles = tiles.copyOf().also {
            it[blank] = it[idx]
            it[idx] = 0
        }
        moves++
        started = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        GameSound.play(if (idx % 2 == 0) Sfx.POP else Sfx.TICK, 0.45f)
        if (tiles.contentEquals(slideSolved(size))) {
            won = true
            GameSound.play(Sfx.TADA, 0.7f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (best == 0 || moves < best) {
                best = moves
                prefs.edit().putInt("best_slide$size", moves).apply()
            }
        }
    }

    LaunchedEffect(started, won) {
        while (started && !won) {
            delay(1000)
            seconds++
        }
    }

    GameShell(
        title = "数字华容道",
        onBack = onBack,
        trailing = { TextButton(onClick = { reset() }) { Text("重开") } },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3, 4).forEach { n ->
                FilterChip(selected = size == n, onClick = { if (size != n) reset(n) }, label = { Text("${n}×${n}") })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatChip("步数", "$moves", Modifier.weight(1f))
            StatChip("用时", "%02d:%02d".format(seconds / 60, seconds % 60), Modifier.weight(1f))
        }
        Text(
            if (best > 0) "${size}×${size} 最少步数：$best" else "${size}×${size} 还没有记录，先来一局",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val gap = if (size == 3) 10.dp else 7.dp
        val palette = listOf(
            Color(0xFF2F7F72), Color(0xFF3A8B7D), Color(0xFF4F9C86),
            Color(0xFF3B7F93), Color(0xFF4A709C), Color(0xFF6A7BA8),
            Color(0xFF8A74A6), Color(0xFFB07A72),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFFD9D2C1))
                .padding(gap)
                .pointerInput(tiles, won, dragThreshold) {
                    var sumX = 0f
                    var sumY = 0f
                    detectDragGestures(
                        onDragStart = { sumX = 0f; sumY = 0f },
                        onDrag = { _, drag -> sumX += drag.x; sumY += drag.y },
                        onDragEnd = {
                            if (won || (abs(sumX) < dragThreshold && abs(sumY) < dragThreshold)) return@detectDragGestures
                            val blank = tiles.indexOf(0)
                            val bx = blank % size
                            val by = blank / size
                            val tx: Int
                            val ty: Int
                            if (abs(sumX) > abs(sumY)) {
                                tx = bx + if (sumX < 0) 1 else -1
                                ty = by
                            } else {
                                tx = bx
                                ty = by + if (sumY < 0) 1 else -1
                            }
                            if (tx in 0 until size && ty in 0 until size) trySwap(ty * size + tx)
                        },
                    )
                },
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0 until size) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        for (c in 0 until size) {
                            val idx = r * size + c
                            val v = tiles[idx]
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(if (size == 3) 16.dp else 12.dp))
                                    .background(if (v == 0) Color.Transparent else palette[(v - 1) % palette.size])
                                    .then(if (v != 0) Modifier.clickable(enabled = !won) { trySwap(idx) } else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (v != 0) Text(
                                    "$v",
                                    color = Color.White,
                                    fontSize = if (size == 3) 32.sp else 24.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (won) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "拼好了！用时 ${seconds / 60} 分 ${seconds % 60} 秒 · $moves 步",
                    modifier = Modifier.padding(14.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}