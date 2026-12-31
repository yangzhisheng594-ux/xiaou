package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.openschedule.R
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

private val puzzleClassicPalette = listOf(
    Color(0xFF2F7F72), Color(0xFF3A8B7D), Color(0xFF4F9C86),
    Color(0xFF3B7F93), Color(0xFF4A709C), Color(0xFF6A7BA8),
    Color(0xFF8A74A6), Color(0xFFB07A72),
)

private data class PuzzleSkin(
    val id: String,
    val name: String,
    val subtitle: String,
    val resId: Int = 0,
)

// 默认小U官方 logo（已裁成脸部特写，避开大面积蓝底），备选华农校徽 / 主楼 / 油菜花 / 经典数字
private val puzzleSkins = listOf(
    PuzzleSkin("xiaou", "小U", "官方 logo 特写", R.drawable.puzzle_skin_xiaou),
    PuzzleSkin("badge", "华农校徽", "狮山绿 · 1898", R.drawable.puzzle_skin_badge),
    PuzzleSkin("building", "华农主楼", "狮子山南麓", R.drawable.puzzle_skin_building),
    PuzzleSkin("rapeseed", "华农油菜花", "国家油菜试验田", R.drawable.puzzle_skin_rapeseed),
    PuzzleSkin("classic", "经典数字", "彩色数字块"),
)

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
    var grid by rememberSaveable { mutableIntStateOf(3) }
    var tiles by remember { mutableStateOf(slideShuffle(3)) }
    var moves by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var won by remember { mutableStateOf(false) }
    var best by remember { mutableIntStateOf(prefs.getInt("best_slide3", 0)) }
    var skinId by rememberSaveable { mutableStateOf(prefs.getString("slide_skin", "xiaou") ?: "xiaou") }
    var showSkins by remember { mutableStateOf(false) }
    val skin = puzzleSkins.firstOrNull { it.id == skinId } ?: puzzleSkins.first()
    val skinImage = if (skin.resId != 0) ImageBitmap.imageResource(skin.resId) else null

    fun reset(n: Int = grid) {
        grid = n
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
        val dx = abs(idx % grid - blank % grid)
        val dy = abs(idx / grid - blank / grid)
        if (dx + dy != 1) return
        tiles = tiles.copyOf().also {
            it[blank] = it[idx]
            it[idx] = 0
        }
        moves++
        started = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        GameSound.play(if (idx % 2 == 0) Sfx.POP else Sfx.TICK, 0.45f)
        if (tiles.contentEquals(slideSolved(grid))) {
            won = true
            GameSound.play(Sfx.TADA, 0.7f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (best == 0 || moves < best) {
                best = moves
                prefs.edit().putInt("best_slide$grid", moves).apply()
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
        trailing = {
            TextButton(onClick = { showSkins = true }) { Text("换肤") }
            TextButton(onClick = { reset() }) { Text("重开") }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                listOf(3, 4).forEach { n ->
                    FilterChip(selected = grid == n, onClick = { if (grid != n) reset(n) }, label = { Text("${n}×${n}") })
                }
            }
            Text(
                skin.name,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatChip("步数", "$moves", Modifier.weight(1f))
            StatChip("用时", "%02d:%02d".format(seconds / 60, seconds % 60), Modifier.weight(1f))
        }
        Text(
            if (best > 0) "${grid}×${grid} 最少步数：$best" else "${grid}×${grid} 还没有记录，先来一局",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val gap = if (grid == 3) 10.dp else 7.dp
        val boardColor = if (skinImage == null) Color(0xFFD9D2C1) else Color(0xFFE6E1D6)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(boardColor)
                .padding(gap)
                .pointerInput(tiles, won, dragThreshold, grid) {
                    var sumX = 0f
                    var sumY = 0f
                    detectDragGestures(
                        onDragStart = { sumX = 0f; sumY = 0f },
                        onDrag = { _, drag -> sumX += drag.x; sumY += drag.y },
                        onDragEnd = {
                            if (won || (abs(sumX) < dragThreshold && abs(sumY) < dragThreshold)) return@detectDragGestures
                            val blank = tiles.indexOf(0)
                            val bx = blank % grid
                            val by = blank / grid
                            val tx: Int
                            val ty: Int
                            if (abs(sumX) > abs(sumY)) {
                                tx = bx + if (sumX < 0) 1 else -1
                                ty = by
                            } else {
                                tx = bx
                                ty = by + if (sumY < 0) 1 else -1
                            }
                            if (tx in 0 until grid && ty in 0 until grid) trySwap(ty * grid + tx)
                        },
                    )
                },
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0 until grid) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        for (c in 0 until grid) {
                            val idx = r * grid + c
                            val v = tiles[idx]
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(if (grid == 3) 16.dp else 12.dp))
                                    .background(
                                        when {
                                            v == 0 -> Color.Transparent
                                            skinImage == null -> puzzleClassicPalette[(v - 1) % puzzleClassicPalette.size]
                                            else -> Color(0xFFF5F4F0)
                                        },
                                    )
                                    .then(if (v != 0) Modifier.clickable(enabled = !won) { trySwap(idx) } else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (v != 0) {
                                    if (skinImage != null) {
                                        val cells = grid
                                        Canvas(Modifier.matchParentSize()) {
                                            val pos = v - 1
                                            val col = pos % cells
                                            val row = pos / cells
                                            val x0 = col * skinImage.width / cells
                                            val x1 = (col + 1) * skinImage.width / cells
                                            val y0 = row * skinImage.height / cells
                                            val y1 = (row + 1) * skinImage.height / cells
                                            drawImage(
                                                image = skinImage,
                                                srcOffset = IntOffset(x0, y0),
                                                srcSize = IntSize(x1 - x0, y1 - y0),
                                                dstOffset = IntOffset.Zero,
                                                dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                                                filterQuality = FilterQuality.Medium,
                                            )
                                        }
                                        Box(
                                            Modifier
                                                .align(Alignment.TopStart)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.Black.copy(alpha = 0.42f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text("$v", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        Text(
                                            "$v",
                                            color = Color.White,
                                            fontSize = if (grid == 3) 32.sp else 24.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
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
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (skin.resId != 0) {
                        SkinPreview(skin, Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (skin.resId != 0) "拼好了 · ${skin.name}" else "拼好了！",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "用时 ${seconds / 60} 分 ${seconds % 60} 秒 · $moves 步",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                        )
                    }
                }
            }
        }
    }

    if (showSkins) {
        Dialog(onDismissRequest = { showSkins = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("换皮肤", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        TextButton({ showSkins = false }) { Text("关闭") }
                    }
                    puzzleSkins.forEach { item ->
                        val selected = item.id == skin.id
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            ),
                            modifier = Modifier.fillMaxWidth().clickable {
                                skinId = item.id
                                prefs.edit().putString("slide_skin", item.id).apply()
                                showSkins = false
                            },
                        ) {
                            Row(
                                Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SkinPreview(item, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected) {
                                    Text("使用中", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkinPreview(skin: PuzzleSkin, modifier: Modifier) {
    if (skin.resId != 0) {
        Image(
            painter = painterResource(skin.resId),
            contentDescription = skin.name,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().background(puzzleClassicPalette[0]))
                Box(Modifier.weight(1f).fillMaxHeight().background(puzzleClassicPalette[1]))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().background(puzzleClassicPalette[3]))
                Box(Modifier.weight(1f).fillMaxHeight().background(puzzleClassicPalette[6]))
            }
        }
    }
}
