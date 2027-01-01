package com.openschedule.app.hop

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** 画面宽度对应多少个世界单位。 */
private const val VIEW_UNITS = 5.0f
/** 蓄满时台面最多被压下去多深。 */
private const val MAX_PRESS = 0.12f
private const val LANDMARK_EVERY = 12
private const val PREF_SKIN = "hop_skin"
private const val PREF_BEST = "hop_best"

/** 华农版远景地标，顺序与素材图一致。 */
val HZAU_LANDMARK_NAMES = listOf(
    "图书馆",
    "西大门",
    "主楼",
    "第三教学楼",
    "第三实验楼",
    "校训石",
    "第二运动场",
    "第四教学楼",
    "南湖 · 狮子山",
)

/** 从 assets/hop 读取 Kimi 生成的地标图；没有素材时返回空，改用程序绘制的华农剪影。 */
@Composable
internal fun rememberHopLandmarks(context: Context): List<ImageBitmap> = remember {
    val names = runCatching { context.assets.list("hop")?.toList().orEmpty() }.getOrDefault(emptyList())
        .filter { it.substringAfterLast('.', "").lowercase() in setOf("webp", "png", "jpg", "jpeg") }
        .sorted()
    names.mapNotNull { name ->
        runCatching {
            context.assets.open("hop/$name").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
    }
}

private fun hint(game: HopGame): String = when {
    game.phase == HopPhase.OVER || game.phase == HopPhase.FALLING || game.phase == HopPhase.WARPING -> ""
    game.targets.size > 1 -> "分叉路！按住屏幕，手指往左或往右挪，选要跳的那块\n金色台更小更远，跳上去 +$FORK_BONUS"
    game.springActive -> "弹簧台：这一跳力度 ×1.5，少蓄一点"
    game.current.kind == PadKind.CRUMBLE && game.crumbleLeft > 0 -> "易碎台：快跳，要塌了"
    game.current.kind == PadKind.SPIN -> "旋转台：站着会被带着转，看准再跳"
    stayBonusOf(game.current) > 0 && game.stayTime < STAY_TIME -> "在这上面停两秒有额外分"
    game.targets.any { it.kind == PadKind.ICE } -> "下一块是冰面，落地会往前滑，宁近勿远"
    game.targets.any { it.kind == PadKind.MOVING } -> "目标在来回晃，看准时机"
    game.targets.any { it.kind == PadKind.GHOST } -> "幽灵台忽隐忽现，实体时才踩得住"
    game.targets.any { it.kind == PadKind.PORTAL } -> "传送门：跳进去会被送到前面，+$PORTAL_BONUS"
    game.targets.any { it.kind == PadKind.TRAMPOLINE } -> "蹦床：落上去会自动弹到下一块"
    game.score == 0 -> "按住屏幕蓄力，松手起跳\n落在正中连续加分"
    else -> ""
}

@Composable
internal fun HopScreen(
    onBack: () -> Unit,
    landmarkImages: List<ImageBitmap> = emptyList(),
    landmarkNames: List<String> = HZAU_LANDMARK_NAMES,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("xiaou_games", Context.MODE_PRIVATE) }
    val haptics = rememberGameHaptics()
    val view = LocalView.current
    var game by remember { mutableStateOf(HopGame()) }
    var frame by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var over by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    val night = nightOf(score)
    val ink = if (night > 0.5f) Color.White else Color(0xFF2B2750)
    val panel = if (night > 0.5f) Color(0xFF232845) else Color.White
    var skin by remember {
        mutableStateOf(
            prefs.getString(PREF_SKIN, null)?.let { id -> HopSkin.entries.firstOrNull { it.id == id } } ?: HopSkin.PAWN,
        )
    }
    var picking by remember { mutableStateOf(false) }
    val landmarkCount = if (landmarkImages.isNotEmpty()) minOf(landmarkImages.size, landmarkNames.size) else landmarkNames.size
    val landmarkIndex = (score / LANDMARK_EVERY) % landmarkCount
    var landmarkShownAt by remember { mutableFloatStateOf(0f) }
    var streak by remember { mutableIntStateOf(0) }
    var best by remember { mutableIntStateOf(prefs.getInt(PREF_BEST, 0)) }
    var tip by remember { mutableStateOf(hint(game)) }
    var camX by remember { mutableFloatStateOf(game.focusX) }
    var camZ by remember { mutableFloatStateOf(game.focusZ) }
    val fx = remember(game) { HopFx() }
    val shownScore by animateIntAsState(score, tween(300), label = "score")
    val measurer = rememberTextMeasurer()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, game) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) game.cancelCharge() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(view, over) {
        view.keepScreenOn = !over
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        GameSound.init(context)
        GameSound.prepare()
    }

    fun restart() {
        game = HopGame()
        over = false
        paused = false
        score = 0
        streak = 0
        camX = game.focusX
        camZ = game.focusZ
        tip = hint(game)
    }

    fun restartKeepingScore() {
        if (!over && game.score > 0) {
            best = maxOf(best, game.score)
            prefs.edit().putInt(PREF_BEST, best).apply()
        }
        restart()
    }

    val inProgress = !over && score > 0
    fun leave() {
        if (inProgress) {
            game.cancelCharge()
            paused = true
        } else onBack()
    }
    BackHandler {
        when {
            picking -> picking = false
            paused -> paused = false
            else -> leave()
        }
    }
    LaunchedEffect(landmarkIndex) { landmarkShownAt = fx.time }

    LaunchedEffect(game) {
        val random = Random.Default
        var last = withFrameNanos { it }
        var gain = game.gainSerial
        var land = game.landSerial
        var release = game.releaseSerial
        var stayBonus = game.stayBonusSerial
        var wasFalling = false
        var wasCharging = false
        var chargeStream = 0
        try {
            while (game.phase != HopPhase.OVER) {
                withFrameNanos { now ->
                    val real = ((now - last) / 1e9f).coerceAtMost(0.05f)
                    val dt = if (paused || picking) 0f else real
                    last = now
                    game.update(dt)
                    fx.step(dt)
                    if (picking) fx.time += real
                    val k = (dt * 5f).coerceAtMost(1f)
                    camX += (game.focusX - camX) * k
                    camZ += (game.focusZ - camZ) * k
                    if (game.phase == HopPhase.CHARGING) fx.gather(game, random)
                }
                // 蓄力音跟着状态走：松手、切后台、打开选角色都会离开蓄力，统一在这里停
                val charging = game.phase == HopPhase.CHARGING
                if (charging != wasCharging) {
                    GameSound.stop(chargeStream)
                    chargeStream = if (charging) GameSound.play(Sfx.SLIDE_UP, 0.5f) else 0
                }
                wasCharging = charging
                if (game.releaseSerial != release) {
                    release = game.releaseSerial
                    fx.bouncePad = game.launchPad
                    fx.bounceAmp = game.launchCharge * MAX_PRESS
                    fx.bounceT = 0f
                    fx.gathered.clear()
                }
                if (game.stayBonusSerial != stayBonus) {
                    stayBonus = game.stayBonusSerial
                    score = game.score
                    haptics.success()
                    GameSound.play(Sfx.COIN)
                    fx.popups += Popup("+${game.lastStayBonus}", game.px, 0.75f, game.pz, 0f, Color(0xFFF2A413))
                }
                if (game.landSerial != land) {
                    land = game.landSerial
                    fx.sinceLand = 0f
                    val center = game.gainSerial != gain && game.lastWasCenter
                    fx.dust(game.px, game.pz, random, if (center) 14 else 8)
                    fx.ripples += Ripple(game.px, game.pz, 0f, 0f, center)
                    haptics.tick()
                    // 落正中「叮」，连击沿音阶往上爬；普通落地「啵嘤」一声
                    if (center) GameSound.play(Sfx.CHIME, 0.9f, GameSound.scale(game.streak - 1))
                    else GameSound.play(Sfx.BOING, 0.6f)
                }
                if (game.gainSerial != gain) {
                    gain = game.gainSerial
                    score = game.score
                    streak = game.streak
                    val gold = game.lastWasCenter || game.lastGain >= FORK_BONUS
                    if (gold) haptics.success()
                    fx.popups += Popup("+${game.lastGain}", game.px, 0.75f, game.pz, 0f, if (gold) Color(0xFFF2A413) else ink)
                }
                val falling = game.phase == HopPhase.FALLING
                if (falling && !wasFalling) {
                    streak = 0
                    GameSound.stop(chargeStream)
                    chargeStream = 0
                    GameSound.play(Sfx.SLIDE_DOWN, 0.8f)
                    if (game.current.fading) fx.debris(game.current, random)
                }
                wasFalling = falling
                tip = hint(game)
                frame++
            }
            over = true
            haptics.error()
            GameSound.play(Sfx.SAD_TROMBONE, 0.8f)
            if (game.score > 0) {
                best = maxOf(best, game.score)
                prefs.edit().putInt(PREF_BEST, best).apply()
            }
        } finally {
            GameSound.stop(chargeStream)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF86C5F0))) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(game) {
                val sideOf = { x: Float -> if (x < size.width / 2) -1 else 1 }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    game.press(sideOf(down.position.x))
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        game.aim(sideOf(change.position.x))
                    }
                    game.release()
                }
            },
        ) {
            if (frame < 0) return@Canvas
            drawSky(game.score, fx.time)
            val scale = minOf(size.width, size.height * 0.6f) / VIEW_UNITS
            if (landmarkImages.isNotEmpty() && landmarkIndex < landmarkImages.size) {
                drawLandmark(landmarkImages[landmarkIndex], (fx.time - landmarkShownAt) / 1.2f, night, -(camX - camZ) * scale * 0.05f)
            } else {
                drawHzauLandmark(landmarkIndex, (fx.time - landmarkShownAt) / 1.2f, night, -(camX - camZ) * scale * 0.05f)
            }
            val iso = Iso(
                size.width / 2 - (camX - camZ) * COS30 * scale,
                size.height * 0.62f + (camX + camZ) * SIN30 * scale,
                scale,
            )
            val charging = game.phase == HopPhase.CHARGING
            val squash = if (charging) game.charge / MAX_CHARGE else 0f
            fun pressOf(pad: Pad): Float = when {
                pad === game.current && charging -> squash * MAX_PRESS
                pad === fx.bouncePad -> bounceOffset(fx.bounceT, fx.bounceAmp)
                else -> 0f
            }
            game.pads.forEach { drawPadShadow(it, iso) }
            val standing = game.phase == HopPhase.IDLE || charging || game.phase == HopPhase.SLIDING || game.phase == HopPhase.WARPING
            val stay = if (standing && stayBonusOf(game.current) > 0 && game.stayTime < STAY_TIME) game.stayTime / STAY_TIME else -1f
            val playerKey = when {
                standing -> game.current.x + game.current.z - 0.001f
                game.phase == HopPhase.FLYING -> Float.NEGATIVE_INFINITY
                else -> game.px + game.pz
            }
            var playerDrawn = false
            val crumbleShake = if (game.current.kind == PadKind.CRUMBLE && game.crumbleLeft > 0f && standing) {
                sin(fx.time * 70f) * 0.012f * (1f - game.crumbleLeft / CRUMBLE_TIME)
            } else 0f
            for (pad in game.pads.sortedByDescending { it.x + it.z }) {
                if (!playerDrawn && pad.x + pad.z < playerKey) {
                    drawPlayer(game, skin, iso, squash, pressOf(game.current), fx)
                    playerDrawn = true
                }
                drawPad(pad, iso, pressOf(pad), if (pad === game.current) crumbleShake else 0f, fx.time, night, if (pad === game.current) stay else -1f)
                if (pad.bonus > 0 && !pad.fading) {
                    val label = measurer.measure("+$FORK_BONUS", TextStyle(fontFamily = FontFamily.Default, fontSize = 15.sp, fontWeight = FontWeight.Black, color = Color(0xFFE09A00)))
                    val at = iso.p(pad.x, pad.z, 0.42f + 0.04f * sin(fx.time * 4f))
                    drawText(label, topLeft = at - Offset(label.size.width / 2f, label.size.height / 2f))
                }
            }
            drawForkMarks(game, iso, fx.time)
            drawRipples(fx.ripples, iso)
            if (!playerDrawn) drawPlayer(game, skin, iso, squash, pressOf(game.current), fx)
            drawMotes(fx.motes, iso)
            drawMotes(fx.gathered, iso)
            for (p in fx.popups) {
                val layout = measurer.measure(p.text, TextStyle(fontFamily = FontFamily.Default, fontSize = 22.sp, fontWeight = FontWeight.Black, color = p.color))
                val at = iso.p(p.x, p.z, p.y + p.t * 0.5f)
                drawText(layout, topLeft = at - Offset(layout.size.width / 2f, layout.size.height / 2f), alpha = 1f - p.t * p.t)
            }
        }

        // 顶部：返回 / 分数 / 操作
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(ink.copy(alpha = 0.08f)).clickable {
                    haptics.tick()
                    leave()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (inProgress) Icons.Rounded.Pause else Icons.AutoMirrored.Rounded.ArrowBack, if (inProgress) "暂停" else "返回", tint = ink, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(shownScore.toString(), fontSize = 44.sp, fontWeight = FontWeight.Black, color = ink, lineHeight = 46.sp)
                Text("最高 ${if (inProgress) maxOf(best, score) else best}", fontSize = 12.sp, color = ink.copy(alpha = 0.55f))
                if (streak >= 2) Text("完美 ×$streak", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color(0xFFF2A413))
            }
            IconButton({ if (inProgress) restartKeepingScore() else restart() }) {
                Icon(Icons.Rounded.Refresh, "重新开始", tint = ink, modifier = Modifier.size(22.dp))
            }
            IconButton({ GameSound.toggle(); haptics.tick() }) {
                Icon(
                    if (GameSound.enabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    if (GameSound.enabled) "关闭音效" else "打开音效",
                    tint = ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            TextButton({ game.cancelCharge(); picking = true }) {
                Icon(Icons.Rounded.Style, null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(skin.title, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 换地标时浮出名字
        val sinceLandmark = fx.time - landmarkShownAt
        if (score > 0 && sinceLandmark < 2.6f) {
            Text(
                landmarkNames[landmarkIndex % landmarkNames.size],
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 118.dp)
                    .graphicsLayer { alpha = (minOf(sinceLandmark, 2.6f - sinceLandmark) / 0.4f).coerceIn(0f, 1f) },
            )
        }

        if (tip.isNotEmpty() && !over && !paused && !picking) {
            Text(
                tip, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, lineHeight = 20.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 118.dp)
                    .clip(RoundedCornerShape(18.dp)).background(panel.copy(alpha = 0.72f)).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        if (picking) {
            HopSkinPicker(skin, panel, ink, fx, frame) {
                skin = it
                prefs.edit().putString(PREF_SKIN, it.id).apply()
                picking = false
            }
        } else if (over) {
            HopDialog(panel, ink) {
                Text("掉下去了", color = ink.copy(alpha = 0.65f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(score.toString(), color = ink, fontSize = 56.sp, fontWeight = FontWeight.Black)
                Text(if (score >= best && score > 0) "新纪录！" else "最高 $best", color = ink.copy(alpha = 0.6f), fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        { restart() },
                        Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text("再来一局") }
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text("退出") }
                }
            }
        } else if (paused) {
            HopDialog(panel, ink) {
                Text("已暂停", color = ink.copy(alpha = 0.65f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(score.toString(), color = ink, fontSize = 52.sp, fontWeight = FontWeight.Black)
                Text("最高 ${maxOf(best, score)}", color = ink.copy(alpha = 0.6f), fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        { paused = false },
                        Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text("继续") }
                    TextButton(
                        { restartKeepingScore() },
                        Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text("重开") }
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text("退出") }
                }
            }
        }
    }
}

@Composable
private fun HopDialog(panel: Color, ink: Color, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(32.dp).clip(RoundedCornerShape(28.dp)).background(panel).padding(horizontal = 26.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** 选角色：每格角色在原地做待机动作。 */
@Composable
private fun HopSkinPicker(current: HopSkin, panel: Color, ink: Color, fx: HopFx, frame: Int, onPick: (HopSkin) -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { onPick(current) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).clip(RoundedCornerShape(28.dp)).background(panel).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("选角色", color = ink.copy(alpha = 0.7f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            HopSkin.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 5.dp)) {
                    row.forEach { s ->
                        Column(
                            Modifier.size(118.dp, 132.dp).clip(RoundedCornerShape(20.dp))
                                .background(if (s == current) Color(0xFF6C63FF).copy(alpha = 0.15f) else ink.copy(alpha = 0.05f))
                                .clickable { onPick(s) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Canvas(Modifier.size(104.dp)) {
                                if (frame < 0) return@Canvas
                                drawSkin(
                                    s,
                                    PieceState(
                                        feet = Offset(size.width / 2, size.height * 0.85f), scale = size.width * 0.9f,
                                        squash = 0f, flying = false, flight = 0f, side = 1, tilt = 0f,
                                        time = fx.time, sinceLand = 1f,
                                    ),
                                )
                            }
                            Text(s.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (s == current) Color(0xFF6C63FF) else ink)
                        }
                    }
                }
            }
        }
    }
}

/** 画角色：先在脚下落影子，再交给皮肤画。 */
private fun DrawScope.drawPlayer(game: HopGame, skin: HopSkin, iso: Iso, squash: Float, press: Float, fx: HopFx) {
    val flying = game.phase == HopPhase.FLYING
    val feetY = if (flying || game.phase == HopPhase.FALLING || game.phase == HopPhase.OVER) game.py else -press
    val under = game.pads.firstOrNull { !it.fading && it.contains(game.px, game.pz) }
    val surface = if (under != null) (if (under === game.current) -press else 0f) else -PAD_HEIGHT
    if (feetY >= surface - 0.01f) drawPieceShadow(iso.p(game.px, game.pz, surface), iso.scale, feetY - surface)
    val tilt = if (game.tipping && (game.phase == HopPhase.FALLING || game.phase == HopPhase.OVER)) {
        (if (game.tiltX - game.tiltZ >= 0) 85f else -85f) * (game.fallProgress / 0.35f).coerceAtMost(1f)
    } else 0f
    val side = when {
        flying -> game.jumpSide
        game.targets.isNotEmpty() -> if (game.aimTarget.axis == 0) 1 else -1
        else -> 1
    }
    val stretch = if (flying && game.flightProgress < 0.2f) -0.25f * (1f - game.flightProgress / 0.2f) else 0f
    val size = if (game.phase == HopPhase.WARPING) abs(1f - game.warpProgress * 2f) else 1f
    drawSkin(
        skin,
        PieceState(
            feet = iso.p(game.px, game.pz, feetY), scale = iso.scale, squash = squash + stretch,
            flying = flying, flight = game.flightProgress, side = side, tilt = tilt,
            time = fx.time, sinceLand = fx.sinceLand, size = size,
        ),
    )
    if (game.springActive && squash > 0f) {
        val c = iso.p(game.px, game.pz, feetY)
        drawCircle(Color(0xFFFF8FB1), iso.scale * 0.3f * squash, c, alpha = 0.4f, style = Stroke(iso.scale * 0.015f))
    }
}

/** 一局里的临时效果：粒子、波纹、飘字、台子回弹。 */
private class HopFx {
    val motes = mutableListOf<Mote>()
    val gathered = mutableListOf<Mote>()
    val ripples = mutableListOf<Ripple>()
    val popups = mutableListOf<Popup>()
    var bouncePad: Pad? = null
    var bounceAmp = 0f
    var bounceT = 1f
    var time = 0f
    var sinceLand = 1f

    fun step(dt: Float) {
        time += dt
        bounceT += dt
        sinceLand += dt
        stepMotes(motes, dt)
        stepMotes(gathered, dt)
        ripples.forEach { it.t += dt / 0.6f }
        ripples.removeAll { it.t >= 1f }
        popups.forEach { it.t += dt / 0.9f }
        popups.removeAll { it.t >= 1f }
    }

    fun dust(x: Float, z: Float, random: Random, count: Int) {
        repeat(count) {
            val a = random.nextFloat() * 6.283f
            val v = 0.5f + random.nextFloat() * 0.6f
            motes += Mote(x, 0.02f, z, cos(a) * v, 0.4f + random.nextFloat() * 0.5f, sin(a) * v, 0.45f, 0.45f, Color.White, 0.035f, 2.5f)
        }
    }

    fun gather(game: HopGame, random: Random) {
        if (random.nextFloat() > 0.5f) return
        val a = random.nextFloat() * 6.283f
        val r = 0.45f + random.nextFloat() * 0.3f
        val x = game.px + cos(a) * r
        val z = game.pz + sin(a) * r
        val y = 0.05f + random.nextFloat() * 0.5f
        val life = 0.35f
        gathered += Mote(x, y, z, (game.px - x) / life, (0.3f - y) / life, (game.pz - z) / life, life, life, Color.White, 0.025f, 0f)
    }

    fun debris(pad: Pad, random: Random) {
        repeat(16) {
            val x = pad.x + (random.nextFloat() - 0.5f) * pad.half * 2
            val z = pad.z + (random.nextFloat() - 0.5f) * pad.half * 2
            motes += Mote(x, -random.nextFloat() * PAD_HEIGHT, z, (random.nextFloat() - 0.5f) * 0.6f, random.nextFloat() * 0.8f, (random.nextFloat() - 0.5f) * 0.6f, 0.8f, 0.8f, Color(0xFFB09D86), 0.05f, 5f)
        }
    }
}

/**
 * 没有 Kimi 地标图时的占位远景：按索引画华农校园建筑剪影，
 * 白天淡粉插画、夜里深蓝剪影，位置与 drawLandmark 一致。
 */
private fun DrawScope.drawHzauLandmark(index: Int, fade: Float, night: Float, shift: Float) {
    val a = fade.coerceIn(0f, 1f)
    if (a <= 0.01f) return
    val maxW = size.width * 0.92f
    val h = minOf(size.height * 0.2f, maxW * 0.62f)
    val w = minOf(maxW, h * 1.75f)
    val left = (size.width - w) / 2 + shift
    val bottom = size.height * 0.42f
    val top = bottom - h
    val rx = left + w
    val base = if (night > 0.5f) Color(0xFF1B2146) else Color(0xFFE8A2B4)
    val dark = if (night > 0.5f) Color(0xFF2B335F) else Color(0xFFD989A0)
    val light = if (night > 0.5f) Color(0xFF3A4478) else Color(0xFFF3C3CF)
    val alpha = a * if (night > 0.5f) 0.82f else 0.62f
    val cx = (left + rx) / 2
    when (index % 9) {
        0 -> { // 主楼：中央高塔 + 两翼
            val bodyTop = top + h * 0.32f
            drawRect(base, Offset(left + w * 0.12f, bodyTop), Size(w * 0.76f, bottom - bodyTop), alpha = alpha)
            drawRect(dark, Offset(cx - w * 0.1f, top + h * 0.08f), Size(w * 0.2f, h * 0.3f), alpha = alpha)
            drawPath(Path().apply { moveTo(cx - w * 0.12f, top + h * 0.08f); lineTo(cx, top); lineTo(cx + w * 0.12f, top + h * 0.08f); close() }, dark, alpha = alpha)
            repeat(7) { i ->
                val x = left + w * (0.16f + i * 0.098f)
                drawRect(light, Offset(x, bodyTop + h * 0.14f), Size(w * 0.035f, h * 0.1f), alpha = alpha)
                drawRect(light, Offset(x, bodyTop + h * 0.36f), Size(w * 0.035f, h * 0.1f), alpha = alpha)
            }
        }
        1 -> { // 南门：两根门柱 + 横梁
            drawRect(base, Offset(left + w * 0.16f, top + h * 0.22f), Size(w * 0.12f, h * 0.78f), alpha = alpha)
            drawRect(base, Offset(rx - w * 0.28f, top + h * 0.22f), Size(w * 0.12f, h * 0.78f), alpha = alpha)
            drawRect(dark, Offset(left + w * 0.12f, top + h * 0.16f), Size(w * 0.76f, h * 0.12f), alpha = alpha)
            drawRect(light, Offset(left + w * 0.3f, top + h * 0.2f), Size(w * 0.4f, h * 0.025f), alpha = alpha)
        }
        2 -> { // 图书馆：层层退台
            val steps = listOf(0.78f to 0.25f, 0.58f to 0.48f, 0.38f to 0.7f)
            steps.forEach { (fw, topK) ->
                val y = top + h * topK
                drawRect(base, Offset(cx - w * fw / 2, y), Size(w * fw, bottom - y), alpha = alpha)
                repeat(5) { i ->
                    drawRect(light, Offset(cx - w * fw * 0.36f + i * w * fw * 0.16f, y + h * 0.07f), Size(w * fw * 0.08f, h * 0.06f), alpha = alpha)
                }
            }
        }
        3 -> { // 狮子山广场：山形体块 + 旗杆
            drawPath(Path().apply {
                moveTo(left + w * 0.08f, bottom); quadraticTo(cx, top + h * 0.1f, rx - w * 0.08f, bottom); close()
            }, base, alpha = alpha)
            drawRect(dark, Offset(cx - w * 0.008f, top + h * 0.35f), Size(w * 0.016f, h * 0.65f), alpha = alpha)
            drawPath(Path().apply { moveTo(cx + w * 0.008f, top + h * 0.38f); lineTo(cx + w * 0.14f, top + h * 0.45f); lineTo(cx + w * 0.008f, top + h * 0.52f); close() }, dark, alpha = alpha)
        }
        4 -> { // 体育馆：椭圆屋顶
            drawOval(base, Offset(left + w * 0.12f, top + h * 0.28f), Size(w * 0.76f, h * 0.72f), alpha = alpha)
            drawOval(light, Offset(left + w * 0.24f, top + h * 0.14f), Size(w * 0.52f, h * 0.34f), alpha = alpha)
            drawRect(dark, Offset(left + w * 0.2f, top + h * 0.58f), Size(w * 0.6f, h * 0.06f), alpha = alpha)
        }
        5 -> { // 荟园湖心桥：水面 + 拱桥
            drawRect(light, Offset(left + w * 0.06f, bottom - h * 0.14f), Size(w * 0.88f, h * 0.14f), alpha = alpha * 0.75f)
            val p = Path().apply {
                moveTo(left + w * 0.18f, bottom - h * 0.12f); quadraticTo(cx, top + h * 0.22f, rx - w * 0.18f, bottom - h * 0.12f)
                lineTo(rx - w * 0.18f, bottom); quadraticTo(cx, top + h * 0.46f, left + w * 0.18f, bottom); close()
            }
            drawPath(p, base, alpha = alpha)
        }
        6 -> { // 试验田：田垄 + 温室
            repeat(4) { i ->
                val y = bottom - h * (0.16f + i * 0.14f)
                drawRect(base, Offset(left + w * 0.08f, y), Size(w * 0.84f, h * 0.045f), alpha = alpha * (1f - i * 0.12f))
            }
            drawPath(Path().apply {
                moveTo(left + w * 0.62f, bottom - h * 0.1f); lineTo(left + w * 0.68f, top + h * 0.48f); lineTo(left + w * 0.9f, top + h * 0.48f); lineTo(rx - w * 0.02f, bottom - h * 0.1f); close()
            }, dark, alpha = alpha * 0.85f)
        }
        7 -> { // 第三教学楼：长条楼 + 窗户网格
            drawRect(base, Offset(left + w * 0.1f, top + h * 0.28f), Size(w * 0.8f, h * 0.72f), alpha = alpha)
            repeat(4) { r -> repeat(12) { c ->
                drawRect(light, Offset(left + w * (0.14f + c * 0.063f), top + h * (0.36f + r * 0.15f)), Size(w * 0.032f, h * 0.07f), alpha = alpha)
            } }
        }
        else -> { // 大学生活动中心：波浪屋顶
            drawPath(Path().apply {
                moveTo(left + w * 0.08f, bottom); lineTo(left + w * 0.14f, top + h * 0.38f)
                quadraticTo(cx, top + h * 0.08f, rx - w * 0.14f, top + h * 0.38f)
                lineTo(rx - w * 0.08f, bottom); close()
            }, base, alpha = alpha)
            drawLine(light, Offset(left + w * 0.2f, bottom - h * 0.16f), Offset(rx - w * 0.2f, bottom - h * 0.16f), h * 0.025f, alpha = alpha)
        }
    }
}
