package com.openschedule.app

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.R
import com.openschedule.app.hop.GameSound
import com.openschedule.app.hop.Sfx
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private data class SokLevel(
    val cols: Int,
    val rows: Int,
    val walls: Set<Int>,
    val targets: Set<Int>,
    val boxes: Set<Int>,
    val player: Int,
    val inside: Set<Int>,
)

private data class SokSnap(val boxes: List<Int>, val player: Int, val pushes: Int)

// 华农本土化贴图图集 v2（6 列 × 4 行，格 128px，格间距 1px，淡彩少噪点）：
// 0 淡绿草地A 1 淡绿草地B 2 备用 3 奶油主楼墙 4 浅木箱 5 淡金油菜花目标
// 6 入位木箱 7 备用；12..14 角色下、15..17 上、18..20 右、21..23 左（三帧行走）。
private const val SOK_ATLAS_PITCH = 129
private const val SOK_ATLAS_TILE = 128
private const val SOK_SPR_FLOOR_A = 0
private const val SOK_SPR_FLOOR_B = 1
private const val SOK_SPR_FLOOR_C = 2
private const val SOK_SPR_WALL_FACADE = 3
private const val SOK_SPR_BOX = 4
private const val SOK_SPR_GOAL = 5
private const val SOK_SPR_BOX_PLACED = 6
private const val SOK_SPR_WALL_CREST = 7
private const val SOK_FACE_UP = 0
private const val SOK_FACE_RIGHT = 1
private const val SOK_FACE_DOWN = 2
private const val SOK_FACE_LEFT = 3
private const val SOK_FRAME_NANOS = 166_666_666L
private const val SOK_WALK_KEEP_NANOS = 180_000_000L

private val SokBlueDeep = Color(0xFF1E56B8)
private val SokBlue = Color(0xFF2F6FD6)
private val SokGold = Color(0xFFF5B21A)
private val SokCream = Color(0xFFFFFBF0)
private val SokInk = Color(0xFF352E25)
private val SokMuted = Color(0xFF8A7A66)
private val SokBrandBlue = Color(0xFF2F6FD6)

// 30 关的华农坐标命名（关卡地图仍为 Microban，仅做校园场景命名本土化）
private val SOK_LEVEL_NAMES = listOf(
    "西大门", "狮子山广场", "主楼前", "百年树人", "张之洞广场",
    "老图书馆", "新图书馆", "第一教学楼", "第二教学楼", "第三教学楼",
    "荟园食堂", "博园食堂", "梦泽园", "南湖晚风", "油菜花田",
    "国家油菜基地", "作物改良楼", "园艺试验田", "水产学院", "动物医院",
    "银杏大道", "狮山林荫道", "校训石", "狮山绿道", "南湖绿道",
    "体育馆", "东运动场", "华农酸奶站", "狮子山顶", "勤读力耕",
)

private fun DrawScope.drawSokSprite(
    atlas: ImageBitmap,
    index: Int,
    left: Float,
    top: Float,
    cell: Float,
    alpha: Float = 1f,
) {
    val col = index % 6
    val row = index / 6
    drawImage(
        image = atlas,
        srcOffset = IntOffset(col * SOK_ATLAS_PITCH, row * SOK_ATLAS_PITCH),
        srcSize = IntSize(SOK_ATLAS_TILE, SOK_ATLAS_TILE),
        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(cell.roundToInt(), cell.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.High,
    )
}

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
    val atlas = remember {
        BitmapFactory.decodeResource(context.resources, R.drawable.sok_hzau_tilesheet).asImageBitmap()
    }
    val prefs = remember { gamePrefs(context) }
    val haptic = LocalHapticFeedback.current
    val dragThreshold = with(LocalDensity.current) { 24.dp.toPx() }
    val savedCleared = remember { prefs.getInt("sokoban_cleared", 0) }
    var clearedCount by remember { mutableIntStateOf(savedCleared.coerceIn(0, SOK_LEVELS.size)) }
    var levelIndex by rememberSaveable { mutableIntStateOf(savedCleared.coerceIn(0, SOK_LEVELS.lastIndex)) }
    val level = SOK_LEVELS[levelIndex]
    val cols = level.cols
    val rows = level.rows
    val levelName = SOK_LEVEL_NAMES.getOrElse(levelIndex) { "狮山" }

    var boxCells by remember(levelIndex) { mutableStateOf(level.boxes.toList().sorted()) }
    var playerCell by remember(levelIndex) { mutableIntStateOf(level.player) }
    var history by remember(levelIndex) { mutableStateOf(listOf<SokSnap>()) }
    var pushes by remember(levelIndex) { mutableIntStateOf(0) }
    var won by remember(levelIndex) { mutableStateOf(false) }
    var levelMenu by remember { mutableStateOf(false) }
    var facing by remember(levelIndex) { mutableIntStateOf(SOK_FACE_DOWN) }
    var playerFrame by remember(levelIndex) { mutableIntStateOf(0) }
    var animStartNanos by remember(levelIndex) { mutableLongStateOf(0L) }
    var animUntilNanos by remember(levelIndex) { mutableLongStateOf(0L) }
    var pulseCell by remember(levelIndex) { mutableIntStateOf(-1) }
    var pulseStartNanos by remember(levelIndex) { mutableLongStateOf(0L) }
    var pulseT by remember(levelIndex) { mutableFloatStateOf(0f) }

    // 与 sokoban-rs 的 smooth_tile_motion 一致：逻辑格先落位，画面按每帧 0.3 的系数平滑追过去。
    val playerFx = remember(levelIndex) { mutableFloatStateOf((level.player % cols).toFloat()) }
    val playerFy = remember(levelIndex) { mutableFloatStateOf((level.player / cols).toFloat()) }
    val startBoxes = remember(levelIndex) { level.boxes.toList().sorted() }
    val boxFx = remember(levelIndex) {
        mutableStateListOf<Float>().apply { addAll(startBoxes.map { (it % cols).toFloat() }) }
    }
    val boxFy = remember(levelIndex) {
        mutableStateListOf<Float>().apply { addAll(startBoxes.map { (it / cols).toFloat() }) }
    }
    val moves = history.size
    val placedCount = boxCells.count { it in level.targets }

    LaunchedEffect(levelIndex) {
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            val k = (1f - 0.7f.pow(dt * 60f)).coerceIn(0f, 1f)

            val ptx = (playerCell % cols).toFloat()
            val pty = (playerCell / cols).toFloat()
            val pdx = ptx - playerFx.floatValue
            val pdy = pty - playerFy.floatValue
            if (abs(pdx) > 0.001f) playerFx.floatValue += pdx * k else playerFx.floatValue = ptx
            if (abs(pdy) > 0.001f) playerFy.floatValue += pdy * k else playerFy.floatValue = pty

            val cells = boxCells
            if (boxFx.size != cells.size) {
                boxFx.clear(); boxFy.clear()
                for (b in cells) {
                    boxFx.add((b % cols).toFloat())
                    boxFy.add((b / cols).toFloat())
                }
            } else {
                for (i in cells.indices) {
                    val tx = (cells[i] % cols).toFloat()
                    val ty = (cells[i] / cols).toFloat()
                    val dx = tx - boxFx[i]
                    val dy = ty - boxFy[i]
                    if (abs(dx) > 0.001f) boxFx[i] += dx * k else boxFx[i] = tx
                    if (abs(dy) > 0.001f) boxFy[i] += dy * k else boxFy[i] = ty
                }
            }

            playerFrame = if (now < animUntilNanos) {
                (((now - animStartNanos) / SOK_FRAME_NANOS) % 3L).toInt()
            } else {
                0
            }

            if (pulseCell >= 0) {
                val pt = ((now - pulseStartNanos) / 1_000_000_000f) / 0.44f
                if (pt >= 1f) {
                    pulseCell = -1
                    pulseT = 0f
                } else if (pt >= 0f) {
                    pulseT = pt
                }
            }
        }
    }

    fun resetLevel() {
        val start = level.boxes.toList().sorted()
        boxCells = start
        playerCell = level.player
        history = emptyList()
        pushes = 0
        won = false
        facing = SOK_FACE_DOWN
        playerFrame = 0
        animStartNanos = 0L
        animUntilNanos = 0L
        pulseCell = -1
        pulseT = 0f
        playerFx.floatValue = (level.player % cols).toFloat()
        playerFy.floatValue = (level.player / cols).toFloat()
        boxFx.clear(); boxFy.clear()
        for (b in start) {
            boxFx.add((b % cols).toFloat())
            boxFy.add((b / cols).toFloat())
        }
    }

    fun step(dx: Int, dy: Int) {
        if (won) return
        val px = playerCell % cols
        val py = playerCell / cols
        val nx = px + dx
        val ny = py + dy
        if (nx !in 0 until cols || ny !in 0 until rows) return
        val ni = ny * cols + nx
        if (ni in level.walls) return
        val dir = when {
            dy < 0 -> SOK_FACE_UP
            dx > 0 -> SOK_FACE_RIGHT
            dy > 0 -> SOK_FACE_DOWN
            else -> SOK_FACE_LEFT
        }
        val now = System.nanoTime()
        if (ni in boxCells) {
            val bx = nx + dx
            val by = ny + dy
            if (bx !in 0 until cols || by !in 0 until rows) return
            val bi = by * cols + bx
            if (bi in level.walls || bi in boxCells) return
            history = history + SokSnap(boxCells, playerCell, pushes)
            val nextBoxes = boxCells.toMutableList()
            nextBoxes[nextBoxes.indexOf(ni)] = bi
            boxCells = nextBoxes
            playerCell = ni
            pushes++
            facing = dir
            // sokoban-rs 角色动画：每步朝向切换，连续移动时按 6fps 播 3 帧。
            if (now >= animUntilNanos) animStartNanos = now
            animUntilNanos = now + SOK_WALK_KEEP_NANOS
            val landedOnGoal = bi in level.targets
            if (landedOnGoal) {
                pulseCell = bi
                pulseStartNanos = now
                pulseT = 0f
            }
            GameSound.play(if (landedOnGoal) Sfx.POP else Sfx.KNOCK, 0.6f)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (boxCells.all { it in level.targets }) {
                won = true
                GameSound.play(Sfx.TADA, 0.7f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val cleared = maxOf(clearedCount, levelIndex + 1)
                if (cleared > clearedCount) clearedCount = cleared
                if (cleared > savedCleared) prefs.edit().putInt("sokoban_cleared", cleared).apply()
            }
        } else {
            history = history + SokSnap(boxCells, playerCell, pushes)
            playerCell = ni
            facing = dir
            if (now >= animUntilNanos) animStartNanos = now
            animUntilNanos = now + SOK_WALK_KEEP_NANOS
            GameSound.play(Sfx.TICK, 0.35f)
        }
    }

    fun undo() {
        if (history.isEmpty()) return
        val last = history.last()
        history = history.dropLast(1)
        boxCells = last.boxes
        playerCell = last.player
        pushes = last.pushes
        won = false
        animUntilNanos = 0L
        playerFrame = 0
        pulseCell = -1
        pulseT = 0f
        GameSound.play(Sfx.SWISH, 0.4f)
    }

    GameShell(
        title = "狮山推箱子",
        onBack = onBack,
        trailing = {
            TextButton(onClick = { levelMenu = true }) {
                Text("选关", color = SokBlueDeep, fontWeight = FontWeight.SemiBold)
            }
        },
    ) {
        // 一条轻量状态栏：关卡名 + 步数 + 入位进度，不放任何说明文字
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFFFFFDF8),
            border = BorderStroke(1.dp, Color(0xFFF0E3CC)),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "第 ${levelIndex + 1} 关 · $levelName",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = SokBlueDeep,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("步数", fontSize = 11.sp, color = SokMuted)
                Spacer(Modifier.width(3.dp))
                Text("$moves", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SokInk)
                Spacer(Modifier.width(10.dp))
                Text("入位", fontSize = 11.sp, color = SokMuted)
                Spacer(Modifier.width(3.dp))
                Text("$placedCount/${level.targets.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SokBlueDeep)
            }
        }

        val boardShape = RoundedCornerShape(20.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .aspectRatio(cols.toFloat() / rows)
                .clip(boardShape)
                .background(Color(0xFFEAF6FF)),
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(levelIndex, dragThreshold) {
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
                // 干净的淡天蓝底，不放置任何干扰元素
                drawRect(Brush.verticalGradient(listOf(Color(0xFFE8F5FF), Color(0xFFF7FCFF))))

                val cell = min(size.width / cols, size.height / rows)
                val ox = (size.width - cell * cols) / 2f
                val oy = (size.height - cell * rows) / 2f

                // 1) 极淡草地棋盘
                for (r in 0 until rows) for (c in 0 until cols) {
                    val idx = r * cols + c
                    if (idx in level.inside && idx !in level.walls) {
                        val spr = if ((r + c) % 2 == 0) SOK_SPR_FLOOR_A else SOK_SPR_FLOOR_B
                        drawSokSprite(atlas, spr, ox + c * cell, oy + r * cell, cell)
                    }
                }

                // 2) 统一的奶油主楼墙块（不再混排多种立面）
                for (r in 0 until rows) for (c in 0 until cols) {
                    val idx = r * cols + c
                    if (idx in level.walls) {
                        drawSokSprite(atlas, SOK_SPR_WALL_FACADE, ox + c * cell, oy + r * cell, cell)
                    }
                }

                // 3) 空目标：淡金油菜花环
                for (idx in level.targets) {
                    if (idx !in boxCells) {
                        val r = idx / cols
                        val c = idx % cols
                        drawSokSprite(atlas, SOK_SPR_GOAL, ox + c * cell, oy + r * cell, cell)
                    }
                }

                // 4) 木箱 / 入位木箱
                for (i in boxCells.indices) {
                    if (i < boxFx.size) {
                        val placed = boxCells[i] in level.targets
                        drawSokSprite(
                            atlas,
                            if (placed) SOK_SPR_BOX_PLACED else SOK_SPR_BOX,
                            ox + boxFx[i] * cell, oy + boxFy[i] * cell, cell,
                        )
                    }
                }

                // 5) 入位时一圈很轻的淡金涟漪
                if (pulseCell >= 0 && pulseT < 1f) {
                    val pr = pulseCell / cols
                    val pc = pulseCell % cols
                    val cx = ox + (pc + 0.5f) * cell
                    val cy = oy + (pr + 0.5f) * cell
                    val t = pulseT.coerceIn(0f, 1f)
                    val fade = 1f - t
                    val radius = cell * (0.33f + 0.28f * t)
                    drawCircle(Color(0xFFF6CE72).copy(alpha = fade * 0.85f), radius, Offset(cx, cy), style = Stroke(width = cell * 0.05f))
                }

                // 6) 角色：脚下轻影 + 蓝衫华农绿帽小人
                val pxl = ox + playerFx.floatValue * cell
                val pyl = oy + playerFy.floatValue * cell
                drawOval(
                    Color(0xFF3A4660).copy(alpha = 0.16f),
                    topLeft = Offset(pxl + cell * 0.26f, pyl + cell * 0.80f),
                    size = Size(cell * 0.48f, cell * 0.14f),
                )
                val base = when (facing) {
                    SOK_FACE_UP -> 15
                    SOK_FACE_RIGHT -> 18
                    SOK_FACE_DOWN -> 12
                    else -> 21
                }
                drawSokSprite(atlas, base + playerFrame, pxl, pyl, cell)
            }

            if (won) {
                WinPetalRain(Modifier.matchParentSize(), seed = levelIndex + 1)
            }
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(58.dp))
                SokRemoteKey("上", onClick = { step(0, -1) }, enabled = !won) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上", modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.size(58.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SokRemoteKey("左", onClick = { step(-1, 0) }, enabled = !won) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "左", modifier = Modifier.size(30.dp))
                }
                SokRemoteKey("撤销", onClick = { undo() }, enabled = !won && history.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "撤销", modifier = Modifier.size(26.dp))
                }
                SokRemoteKey("右", onClick = { step(1, 0) }, enabled = !won) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "右", modifier = Modifier.size(30.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(58.dp))
                SokRemoteKey("下", onClick = { step(0, 1) }, enabled = !won) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下", modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.size(58.dp))
            }
        }

        if (won) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFFFFFBEC),
                border = BorderStroke(1.dp, Color(0xFFF0D892)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(SokBlue),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✓", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                "「$levelName」通关！",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = SokBlueDeep,
                            )
                            Text(
                                "步数 $moves · 推动 $pushes",
                                fontSize = 11.sp,
                                color = SokMuted,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { resetLevel() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFFD8E5F8)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SokBlueDeep),
                        ) { Text("再玩一次") }
                        if (levelIndex < SOK_LEVELS.lastIndex) {
                            Button(
                                onClick = { levelIndex += 1 },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SokBlue, contentColor = Color.White),
                            ) { Text("下一关") }
                        } else {
                            Button(
                                onClick = { levelIndex = 0 },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SokBlue, contentColor = Color.White),
                            ) { Text("回到第 1 关") }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { resetLevel() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFFD8E5F8)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SokBlueDeep),
                ) { Text("重开本关") }
                OutlinedButton(
                    onClick = { undo() },
                    modifier = Modifier.weight(1f),
                    enabled = history.isNotEmpty(),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFFD8E5F8)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = SokBlueDeep,
                        disabledContentColor = Color(0xFFB9C6DA),
                    ),
                ) { Text("撤销一步") }
            }
        }
    }

    if (levelMenu) {
        Dialog(
            onDismissRequest = { levelMenu = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFFFFFDF8),
                    border = BorderStroke(1.dp, Color(0xFFF0E3CC)),
                    shadowElevation = 8.dp,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("选择关卡", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = SokBlueDeep)
                            Text(
                                "已通关 $clearedCount/${SOK_LEVELS.size}",
                                fontSize = 11.sp,
                                color = SokMuted,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { levelMenu = false }) {
                                Text("关闭", color = SokBlueDeep, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(SOK_LEVEL_NAMES.size) { i ->
                                val isCurrent = i == levelIndex
                                val isCleared = i < clearedCount
                                val bg = when {
                                    isCurrent -> Color(0xFFEAF2FF)
                                    isCleared -> Color(0xFFFFFBEF)
                                    else -> Color.White
                                }
                                val borderColor = when {
                                    isCurrent -> SokBlue
                                    isCleared -> Color(0xFFF0DA9F)
                                    else -> Color(0xFFEEE6D6)
                                }
                                val shape = RoundedCornerShape(13.dp)
                                Column(
                                    Modifier
                                        .clip(shape)
                                        .background(bg)
                                        .border(if (isCurrent) 1.5.dp else 1.dp, borderColor, shape)
                                        .clickable {
                                            levelMenu = false
                                            levelIndex = i
                                        }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            (i + 1).toString().padStart(2, '0'),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isCleared) Color(0xFFB88A2C) else SokMuted,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (isCleared && !isCurrent) {
                                            Text("✓", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SokBlue)
                                        } else if (isCurrent) {
                                            Text("◆", fontSize = 8.sp, color = SokBlue)
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        SOK_LEVEL_NAMES[i],
                                        fontSize = 12.sp,
                                        fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = if (isCurrent) SokBlueDeep else SokInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class SokPetal(
    val x: Float,
    val delay: Float,
    val speed: Float,
    val sway: Float,
    val size: Float,
    val rot: Float,
    val color: Color,
)

/** 通关时的淡色花瓣雨：轻量、不抢戏、不拦截触控。 */
@Composable
private fun WinPetalRain(modifier: Modifier = Modifier, seed: Int) {
    val petals = remember(seed) {
        val rnd = kotlin.random.Random(seed * 131 + 17)
        val palette = listOf(
            Color(0xFFFFE08A),
            Color(0xFFFFEDB8),
            Color.White,
            Color(0xFFBBD8FF),
        )
        List(18) { i ->
            SokPetal(
                x = rnd.nextFloat(),
                delay = rnd.nextFloat() * 1.6f,
                speed = 0.55f + rnd.nextFloat() * 0.4f,
                sway = 0.018f + rnd.nextFloat() * 0.022f,
                size = 0.55f + rnd.nextFloat() * 0.55f,
                rot = rnd.nextFloat() * 360f,
                color = palette[i % palette.size],
            )
        }
    }
    var t by remember(seed) { mutableFloatStateOf(0f) }
    LaunchedEffect(seed) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now -> t = (now - start) / 1_000_000_000f }
        }
    }
    Canvas(modifier) {
        for (p in petals) {
            val cycle = 1.55f
            val prog = ((t * p.speed + p.delay) % cycle) / cycle
            val y = -size.height * 0.08f + prog * (size.height * 1.16f)
            val x = p.x * size.width + sin((t * 1.3f + p.delay * 5f) * 2f * PI.toFloat()) * p.sway * size.width
            val r = p.size * size.width * 0.014f
            val alpha = ((1f - prog) * 1.2f).coerceIn(0f, 0.82f)
            rotate(degrees = p.rot + t * 80f * (if (p.size > 0.85f) 1f else -1f), pivot = Offset(x, y)) {
                drawOval(
                    color = p.color.copy(alpha = alpha),
                    topLeft = Offset(x - r, y - r * 0.55f),
                    size = Size(r * 2f, r * 1.1f),
                )
            }
        }
    }
}

/** 白色磨砂圆形遥控键：白键 + 华农绿图标；按下缩放 + 即触即走，保留零延迟手感。 */
@Composable
private fun SokRemoteKey(
    desc: String,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val liveEnabled by rememberUpdatedState(enabled)
    val liveClick by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(80),
        label = "sokKeyScale",
    )
    Surface(
        modifier = Modifier
            .size(58.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        if (liveEnabled) {
                            pressed = true
                            liveClick()
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                        }
                    },
                )
            },
        shape = CircleShape,
        color = if (enabled) Color.White else Color(0xFFFFFDF8),
        contentColor = if (enabled) SokBlueDeep else Color(0xFFB9C4D6),
        border = BorderStroke(1.dp, if (enabled) Color(0xFFD7E3F7) else Color(0xFFE9EEF8)),
        shadowElevation = if (enabled) 4.dp else 1.dp,
        tonalElevation = 0.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}
