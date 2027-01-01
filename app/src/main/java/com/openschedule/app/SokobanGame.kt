package com.openschedule.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.abs
import kotlin.math.min

private data class SokLevel(
    val cols: Int,
    val rows: Int,
    val walls: Set<Int>,
    val targets: Set<Int>,
    val boxes: Set<Int>,
    val player: Int,
    val inside: Set<Int>,
)

private data class SokSnap(val boxes: Set<Int>, val player: Int, val pushes: Int)

private fun parseSok(map: String): SokLevel {
    val lines = map.trimIndent().lines().filter { it.isNotEmpty() }
    val cols = lines.maxOf { it.length }
    val rows = lines.size
    val walls = mutableSetOf<Int>()
    val targets = mutableSetOf<Int>()
    val boxes = mutableSetOf<Int>()
    var player = 0
    lines.forEachIndexed { r, line ->
        for (c in 0 until cols) {
            val ch = line.getOrElse(c) { ' ' }
            val idx = r * cols + c
            when (ch) {
                '#' -> walls.add(idx)
                '.' -> targets.add(idx)
                '$' -> boxes.add(idx)
                '*' -> { boxes.add(idx); targets.add(idx) }
                '@' -> player = idx
                '+' -> { player = idx; targets.add(idx) }
            }
        }
    }
    val inside = mutableSetOf(player)
    val queue = mutableListOf(player)
    var head = 0
    while (head < queue.size) {
        val cur = queue[head++]
        val cr = cur / cols
        val cc = cur % cols
        for ((dr, dc) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
            val nr = cr + dr
            val nc = cc + dc
            if (nr !in 0 until rows || nc !in 0 until cols) continue
            val ni = nr * cols + nc
            if (ni !in walls && inside.add(ni)) queue.add(ni)
        }
    }
    return SokLevel(cols, rows, walls, targets, boxes, player, inside)
}

// 关卡选自 Microban（David W. Skinner，2000；作者允许自由再分发并署名）
private val SOK_LEVELS = listOf(
    parseSok(
        """
          ####
        ###  ####
        #     $ #
        # #  #$ #
        # . .#@ #
        #########
        """
    ),
    parseSok(
        """
         #######
         #     #
         # .$. #
        ## $@$ #
        #  .$. #
        #      #
        ########
        """
    ),
    parseSok(
        """
        #####
        #.  ##
        #@$$ #
        ##   #
         ##  #
          ##.#
           ###
        """
    ),
    parseSok(
        """
          ######
          #    #
          # ##@##
        ### # $ #
        # ..# $ #
        #       #
        #  ######
        ####
        """
    ),
    parseSok(
        """
        #####
        #   ##
        # $  #
        ## $ ####
         ###@.  #
          #  .# #
          #     #
          #######
        """
    ),
    parseSok(
        """
        #######
        #     #
        # # # #
        #. $*@#
        #   ###
        #####
        """
    ),
    parseSok(
        """
             ###
        ######@##
        #    .* #
        #   #   #
        #####$# #
            #   #
            #####
        """
    ),
    parseSok(
        """
        ########
        #   .. #
        #  @$$ #
        ##### ##
           #  #
           #  #
           #  #
           ####
        """
    ),
    parseSok(
        """
        #######
        #     ###
        #  @$$..#
        #### ## #
          #     #
          #  ####
          #  #
          ####
        """
    ),
    parseSok(
        """
        #######
        #  *  #
        #     #
        ## # ##
         #$@.#
         #   #
         #####
        """
    ),
    parseSok(
        """
         ####
         #  ###
         # $$ #
        ##... #
        #  @$ #
        #   ###
        #####
        """
    ),
    parseSok(
        """
        ####
        #  ###
        # $$ #
        #... #
        # @$ #
        #   ##
        #####
        """
    ),
    parseSok(
        """
          ####
         ##  #
        ##@$.##
        # $$  #
        # . . #
        ###   #
          #####
        """
    ),
    parseSok(
        """
         ####
        ##  ###
        #     #
        #.**$@#
        #   ###
        ##  #
         ####
        """
    ),
    parseSok(
        """
        #######
        #. #  #
        #  $  #
        #. $#@#
        #  $  #
        #. #  #
        #######
        """
    ),
    parseSok(
        """
          ####
         ##  #
         #. $#
         #.$ #
         #.$ #
         #.$ #
         #. $##
         #   @#
         ##   #
          #####
        """
    ),
    parseSok(
        """
              ###
        ##### #.#
        #   ###.#
        #   $ #.#
        # $  $  #
        #####@# #
            #   #
            #####
        """
    ),
    parseSok(
        """
        ##########
        #        #
        # ##.### #
        # # $$ . #
        # . @$## #
        #####    #
            ######
        """
    ),
    parseSok(
        """
         #####
         #   #
        ##   ##
        # $$$ #
        # .+. #
        #######
        """
    ),
    parseSok(
        """
             ####
             # @#
             #  #
        ###### .#
        #   $  .#
        #  $$# .#
        #    ####
        ###  #
          ####
        """
    ),
    parseSok(
        """
          ####
        ### @#
        #  $ #
        #  *.#
        #  *.#
        #  $ #
        ###  #
          ####
        """
    ),
    parseSok(
        """
         #########
         #       #
        ##@##### #
        #  #   # #
        #  #   $.#
        #  ##$##.#
        ##$##  #.#
        #   $  #.#
        #   #  ###
        ########
        """
    ),
    parseSok(
        """
         ######
        ##    #
        #   $ #
        #  $$ #
        ### .#####
          ##.# @ #
           #.  $ #
           #. ####
           ####
        """
    ),
    parseSok(
        """
          ######
          #    #
          #  $ #
         ####$ #
        ## $ $ #
        #....# ##
        #     @ #
        ##  #   #
         ########
        """
    ),
    parseSok(
        """
         #######
        ## ....##
        #   ######
        #   $ $ @#
        ###  $ $ #
          ###    #
            ######
        """
    ),
    parseSok(
        """
        ######
        #    ##
        # $ $ ##
        ## $$  #
         # #   #
         # ## ##
         #  . .#
         # @. .#
         #  ####
         ####
        """
    ),
    parseSok(
        """
        ##########
        #   ##   #
        # $  $@# #
        #### # $ #
           #.#  ##
         # #.# $#
         # #.   #
         # #.   #
           ######
        """
    ),
    parseSok(
        """
        #########
        # @ #   #
        # $ $   #
        ##$### ##
        #  ...  #
        #   #   #
        ######  #
             ####
        """
    ),
    parseSok(
        """
        #######
        # @#  #
        #.$   #
        #. # $##
        #.$#   #
        #. # $ #
        #  #   #
        ########
        """
    ),
    parseSok(
        """
          ####
          #  #
          # $####
        ###. .  #
        # $ # $ #
        #  . .###
        ####$ #
           # @#
           ####
        """
    ),
)

@Composable
internal fun SokobanGame(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { gamePrefs(context) }
    val haptic = LocalHapticFeedback.current
    val dragThreshold = with(LocalDensity.current) { 24.dp.toPx() }
    val savedCleared = remember { prefs.getInt("sokoban_cleared", 0) }
    var levelIndex by rememberSaveable { mutableIntStateOf(savedCleared.coerceIn(0, SOK_LEVELS.lastIndex)) }
    val level = SOK_LEVELS[levelIndex]
    var boxes by remember(levelIndex) { mutableStateOf(level.boxes) }
    var player by remember(levelIndex) { mutableStateOf(level.player) }
    var history by remember(levelIndex) { mutableStateOf(listOf<SokSnap>()) }
    var pushes by remember(levelIndex) { mutableIntStateOf(0) }
    var won by remember(levelIndex) { mutableStateOf(false) }
    var levelMenu by remember { mutableStateOf(false) }
    val moves = history.size

    fun resetLevel(idx: Int = levelIndex) {
        val lv = SOK_LEVELS[idx]
        boxes = lv.boxes
        player = lv.player
        history = emptyList()
        pushes = 0
        won = false
    }

    fun step(dx: Int, dy: Int) {
        if (won) return
        val cols = level.cols
        val px = player % cols
        val py = player / cols
        val nx = px + dx
        val ny = py + dy
        if (nx !in 0 until cols || ny !in 0 until level.rows) return
        val ni = ny * cols + nx
        if (ni in level.walls) return
        val before = SokSnap(boxes, player, pushes)
        if (ni in boxes) {
            val bx = nx + dx
            val by = ny + dy
            if (bx !in 0 until cols || by !in 0 until level.rows) return
            val bi = by * cols + bx
            if (bi in level.walls || bi in boxes) return
            history = history + before
            boxes = (boxes - ni) + bi
            player = ni
            pushes++
            GameSound.play(Sfx.KNOCK, 0.6f)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (boxes.all { it in level.targets }) {
                won = true
                GameSound.play(Sfx.TADA, 0.7f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val cleared = maxOf(prefs.getInt("sokoban_cleared", 0), levelIndex + 1)
                prefs.edit().putInt("sokoban_cleared", cleared).apply()
            }
        } else {
            history = history + before
            player = ni
            GameSound.play(Sfx.TICK, 0.35f)
        }
    }

    fun undo() {
        if (won || history.isEmpty()) return
        val last = history.last()
        history = history.dropLast(1)
        boxes = last.boxes
        player = last.player
        pushes = last.pushes
        GameSound.play(Sfx.SWISH, 0.4f)
    }

    GameShell(
        title = "推箱子",
        onBack = onBack,
        trailing = {
            Box {
                TextButton(onClick = { levelMenu = true }) { Text("选关") }
                DropdownMenu(expanded = levelMenu, onDismissRequest = { levelMenu = false }) {
                    for (i in SOK_LEVELS.indices) {
                        DropdownMenuItem(
                            text = { Text("第 ${i + 1} 关") },
                            onClick = {
                                levelMenu = false
                                levelIndex = i
                                resetLevel(i)
                            },
                        )
                    }
                }
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatChip("关卡", "${levelIndex + 1}/${SOK_LEVELS.size}", Modifier.weight(1f))
            StatChip("步数", "$moves", Modifier.weight(1f))
            StatChip("推动", "$pushes", Modifier.weight(1f))
        }
        val cols = level.cols
        val rows = level.rows
        Canvas(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .aspectRatio(cols.toFloat() / rows)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFFDCE3EC))
                .pointerInput(levelIndex, won, boxes, player, dragThreshold) {
                    var sx = 0f
                    var sy = 0f
                    detectDragGestures(
                        onDragStart = { sx = 0f; sy = 0f },
                        onDrag = { _, d -> sx += d.x; sy += d.y },
                        onDragEnd = {
                            if (abs(sx) < dragThreshold && abs(sy) < dragThreshold) return@detectDragGestures
                            if (abs(sx) > abs(sy)) step(if (sx > 0) 1 else -1, 0)
                            else step(0, if (sy > 0) 1 else -1)
                        },
                    )
                },
        ) {
            val cell = min(size.width / cols, size.height / rows)
            val ox = (size.width - cell * cols) / 2f
            val oy = (size.height - cell * rows) / 2f
            drawRoundRect(
                color = Color(0xFFF3F6FA),
                topLeft = Offset(ox + 3f, oy + 3f),
                size = Size(cell * cols - 6f, cell * rows - 6f),
                cornerRadius = CornerRadius(cell * 0.25f),
            )
            for (r in 0 until rows) for (c in 0 until cols) {
                val idx = r * cols + c
                val left = ox + c * cell
                val top = oy + r * cell
                val pad = cell * 0.06f
                if (idx in level.walls) {
                    drawRoundRect(
                        color = Color(0xFF27354A),
                        topLeft = Offset(left + pad, top + pad),
                        size = Size(cell - pad * 2, cell - pad * 2),
                        cornerRadius = CornerRadius(cell * 0.16f),
                    )
                    drawRoundRect(
                        color = Color(0xFF4A5E7A),
                        topLeft = Offset(left + pad * 1.8f, top + pad * 1.8f),
                        size = Size(cell - pad * 3.6f, cell - pad * 3.6f),
                        cornerRadius = CornerRadius(cell * 0.1f),
                        style = Stroke(width = cell * 0.04f),
                    )
                } else if (idx in level.inside) {
                    drawRoundRect(
                        color = Color(0xFFFFFFFF),
                        topLeft = Offset(left + pad, top + pad),
                        size = Size(cell - pad * 2, cell - pad * 2),
                        cornerRadius = CornerRadius(cell * 0.14f),
                    )
                    if (idx in level.targets) {
                        drawCircle(
                            color = Color(0xFF2F6FD6),
                            radius = cell * 0.13f,
                            center = Offset(left + cell / 2f, top + cell / 2f),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = cell * 0.055f,
                            center = Offset(left + cell / 2f, top + cell / 2f),
                        )
                    }
                }
                if (idx in boxes) {
                    val onTarget = idx in level.targets
                    val bpad = cell * 0.13f
                    drawRoundRect(
                        color = if (onTarget) Color(0xFF2E8B6E) else Color(0xFF2F6FD6),
                        topLeft = Offset(left + bpad, top + bpad),
                        size = Size(cell - bpad * 2, cell - bpad * 2),
                        cornerRadius = CornerRadius(cell * 0.13f),
                    )
                    drawRoundRect(
                        color = if (onTarget) Color(0xFFA8E0C8) else Color(0xFF9FC2F5),
                        topLeft = Offset(left + bpad * 1.7f, top + bpad * 1.7f),
                        size = Size(cell - bpad * 3.4f, cell - bpad * 3.4f),
                        cornerRadius = CornerRadius(cell * 0.07f),
                        style = Stroke(width = cell * 0.035f),
                    )
                }
                if (idx == player) {
                    val cx = left + cell / 2f
                    val cy = top + cell / 2f
                    drawCircle(color = Color(0xFF1F3554), radius = cell * 0.3f, center = Offset(cx, cy))
                    drawCircle(color = Color.White, radius = cell * 0.065f, center = Offset(cx - cell * 0.1f, cy - cell * 0.05f))
                    drawCircle(color = Color.White, radius = cell * 0.065f, center = Offset(cx + cell * 0.1f, cy - cell * 0.05f))
                    drawCircle(color = Color(0xFF0F1E33), radius = cell * 0.03f, center = Offset(cx - cell * 0.1f, cy - cell * 0.04f))
                    drawCircle(color = Color(0xFF0F1E33), radius = cell * 0.03f, center = Offset(cx + cell * 0.1f, cy - cell * 0.04f))
                }
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(56.dp))
                FilledTonalIconButton(onClick = { step(0, -1) }, modifier = Modifier.size(56.dp), enabled = !won) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上")
                }
                Spacer(Modifier.size(56.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { step(-1, 0) }, modifier = Modifier.size(56.dp), enabled = !won) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "左")
                }
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = { undo() },
                    enabled = !won && history.isNotEmpty(),
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "撤销") }
                }
                FilledTonalIconButton(onClick = { step(1, 0) }, modifier = Modifier.size(56.dp), enabled = !won) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "右")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(56.dp))
                FilledTonalIconButton(onClick = { step(0, 1) }, modifier = Modifier.size(56.dp), enabled = !won) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下")
                }
                Spacer(Modifier.size(56.dp))
            }
        }
        if (won) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (levelIndex < SOK_LEVELS.lastIndex) "第 ${levelIndex + 1} 关完成！" else "全部 ${SOK_LEVELS.size} 关完成！",
                        Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (levelIndex < SOK_LEVELS.lastIndex) {
                        Button(onClick = {
                            val next = levelIndex + 1
                            levelIndex = next
                            resetLevel(next)
                        }) { Text("下一关") }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { resetLevel() }, modifier = Modifier.weight(1f)) { Text("重开本关") }
                OutlinedButton(onClick = { undo() }, modifier = Modifier.weight(1f), enabled = history.isNotEmpty()) { Text("撤销一步") }
            }
        }
        Text(
            "蓝色圆点是目标，绿色箱子表示已到位。",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "关卡选自 Microban · David W. Skinner",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}