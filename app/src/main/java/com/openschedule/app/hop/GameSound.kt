package com.openschedule.app.hop

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 小游戏共用的卡通音效。全部现场合成，不带素材文件。 */
enum class Sfx {
    BOING, POP, BLOOP, SLIDE_UP, SLIDE_DOWN, BONK, COIN, SAD_TROMBONE, TADA, SQUEAK, SWISH, KNOCK, CHIME, CHOIR, UH_OH, TICK, HIT,
    LASER, BOOM, POWERUP,
}

/** 小游戏共用的音效门面，实现与岱宗盒子一致：SoundPool + 现场合成的 WAV。 */
object GameSound {
    private const val PREF = "game_sound"
    private const val DIR = "game_sound"
    private const val VERSION = 3
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ids = ConcurrentHashMap<Sfx, Int>()
    private val loaded = ConcurrentHashMap.newKeySet<Int>()
    private var appContext: Context? = null
    private var prefsLoaded = false
    private var pool: SoundPool? = null
    private var preparing = false

    private var enabledState by mutableStateOf(true)

    var enabled: Boolean
        get() = enabledState
        set(value) {
            enabledState = value
            appContext?.getSharedPreferences("xiaou_games", Context.MODE_PRIVATE)?.edit()?.putBoolean(PREF, value)?.apply()
        }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!prefsLoaded) {
            prefsLoaded = true
            enabledState = runCatching {
                context.applicationContext.getSharedPreferences("xiaou_games", Context.MODE_PRIVATE)
                    .getBoolean(PREF, true)
            }.getOrDefault(true)
        }
    }

    fun toggle() { enabled = !enabled }

    /** 进跳一跳/小游戏大厅时调用，提前把声音备好。幂等。 */
    @Synchronized
    fun prepare() {
        val app = appContext ?: return
        if (pool != null || preparing) return
        preparing = true
        val p = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        p.setOnLoadCompleteListener { _, sampleId, status -> if (status == 0) loaded.add(sampleId) }
        pool = p
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        scope.launch {
            try {
                Sfx.entries.forEach { sfx ->
                    val f = File(dir, "$VERSION-${sfx.name.lowercase()}.wav")
                    if (!f.exists()) runCatching { writeWav(f, Synth.make(sfx)) }
                    if (f.exists() && f.length() > 44) runCatching {
                        val id = p.load(f.path, 1)
                        if (id != 0) ids[sfx] = id
                    }
                }
                // 全部加载失败时不锁死：释放当前 SoundPool，下次 play/prepare 还能重试
                if (ids.isEmpty()) synchronized(this@GameSound) {
                    if (pool === p) {
                        pool = null
                        runCatching { p.release() }
                    }
                }
            } finally {
                synchronized(this@GameSound) { preparing = false }
            }
        }
    }

    /** 返回流 id，给 [stop] 用；没开音效或还没加载好时返回 0。[rate] 变调，0.5～2。 */
    fun play(sfx: Sfx, volume: Float = 1f, rate: Float = 1f): Int {
        if (!enabled) return 0
        val p = pool ?: run { prepare(); return 0 }
        val id = ids[sfx] ?: return 0
        if (id !in loaded) return 0
        return runCatching { p.play(id, volume, volume, 1, 0, rate.coerceIn(0.5f, 2f)) }.getOrDefault(0)
    }

    fun stop(stream: Int) {
        if (stream != 0) runCatching { pool?.stop(stream) }
    }

    /** 大调音阶上第 [step] 级（从 0 起）的变调倍率，一个八度封顶，连击升调用。 */
    fun scale(step: Int): Float = SCALE[step.coerceIn(0, SCALE.lastIndex)]

    private val SCALE = floatArrayOf(1f, 9 / 8f, 5 / 4f, 4 / 3f, 3 / 2f, 5 / 3f, 15 / 8f, 2f)

    private fun writeWav(file: File, samples: FloatArray) {
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(Synth.wav(samples))
        if (!tmp.renameTo(file)) {
            try {
                tmp.copyTo(file, overwrite = true)
            } finally {
                tmp.delete()
            }
        }
    }
}