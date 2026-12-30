package com.openschedule.app.games

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * 开放投稿小游戏的本地仓库：filesDir/minigames/<id>/<version>/，
 * 安装前做 manifest / zip 路径穿越 / 大小 / 文件数预检（与 Worker 同一套规则）。
 */
class MinigameStore(private val context: Context) {
    private val root: File get() = File(context.filesDir, "minigames").apply { mkdirs() }

    fun dirOf(id: String, version: String): File = File(root, "$id/$version")

    fun readManifest(dir: File): MinigameManifest? =
        runCatching { MinigameRules.parseManifest(File(dir, "manifest.json").readText()) }.getOrNull()
            ?.takeIf { MinigameRules.validateManifest(it) == null }

    fun listInstalled(): List<MinigameManifest> {
        val byId = linkedMapOf<String, MinigameManifest>()
        root.listFiles()?.forEach { idDir ->
            for (verDir in idDir.listFiles().orEmpty()) {
                val m = readManifest(verDir) ?: continue
                val existing = byId[m.id]
                if (existing == null || compareVersions(m.version, existing.version) > 0) byId[m.id] = m
            }
        }
        return byId.values.sortedWith(compareBy({ it.id != BUILTIN_ID }, { it.name }))
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = Regex("\\d+").findAll(a).map { it.value.toLongOrNull() ?: 0L }.toList()
        val pb = Regex("\\d+").findAll(b).map { it.value.toLongOrNull() ?: 0L }.toList()
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0L }
            val y = pb.getOrElse(i) { 0L }
            if (x != y) return x.compareTo(y)
        }
        return a.compareTo(b)
    }

    private fun pruneOldVersions(dest: File) {
        val parent = dest.parentFile ?: return
        parent.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name != dest.name && !child.name.startsWith(".")) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    fun uninstall(id: String) {
        File(root, id).deleteRecursively()
    }

    /** 把内置模板（点点星光）铺到私有目录；每次覆盖，跟随版本更新。 */
    fun installBuiltin(): MinigameManifest? = runCatching {
        val json = context.assets.open("minigames/template/manifest.json").bufferedReader().use { it.readText() }
        val html = context.assets.open("minigames/template/index.html").bufferedReader().use { it.readText() }
        val m = MinigameRules.parseManifest(json) ?: return null
        if (MinigameRules.validateManifest(m) != null) return null
        val dir = dirOf(m.id, m.version).apply { mkdirs() }
        File(dir, "manifest.json").writeText(json)
        File(dir, m.entry).writeText(html)
        pruneOldVersions(dir)
        m
    }.getOrNull()

    /** 把随包内置的小游戏资源目录（如 minigames/drop2026）铺到私有目录；每次覆盖，跟随版本更新。 */
    fun installAssetDir(assetDir: String): Pair<MinigameManifest, File>? {
        val json = runCatching {
            context.assets.open("$assetDir/manifest.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return null
        val m = MinigameRules.parseManifest(json) ?: return null
        if (MinigameRules.validateManifest(m) != null) return null
        return runCatching {
            val dest = dirOf(m.id, m.version)
            val tmp = File(root, ".asset-${System.nanoTime()}").apply { mkdirs() }
            try {
                copyAssetTree(assetDir, tmp, "")
                if (!File(tmp, m.entry).isFile) error("missing_entry")
                if (dest.exists()) dest.deleteRecursively()
                dest.parentFile?.mkdirs()
                if (!tmp.renameTo(dest)) {
                    tmp.copyRecursively(dest, overwrite = true)
                    tmp.deleteRecursively()
                }
                pruneOldVersions(dest)
                m to dest
            } catch (t: Throwable) {
                tmp.deleteRecursively()
                throw t
            }
        }.getOrNull()
    }

    private fun copyAssetTree(assetDir: String, outDir: File, rel: String) {
        val prefix = if (rel.isEmpty()) assetDir else "$assetDir/$rel"
        val names = context.assets.list(prefix) ?: return
        for (n in names) {
            val childRel = if (rel.isEmpty()) n else "$rel/$n"
            val childPrefix = "$assetDir/$childRel"
            val children = context.assets.list(childPrefix)
            if (!children.isNullOrEmpty()) {
                copyAssetTree(assetDir, outDir, childRel)
            } else {
                val f = File(outDir, childRel)
                f.parentFile?.mkdirs()
                context.assets.open(childPrefix).use { input -> f.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    /** 校验并安装 zip（整包 ≤5MB）。返回（manifest, 安装目录）。 */
    fun installZip(input: InputStream): Result<Pair<MinigameManifest, File>> = runCatching {
        val bytes = readLimited(input, MinigameRules.MAX_ZIP_BYTES + 1)
        if (bytes.size > MinigameRules.MAX_ZIP_BYTES) error("zip_too_large")
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4b.toByte()) error("not_zip")
        installZipBytes(bytes)
    }

    fun installZipBytes(bytes: ByteArray): Pair<MinigameManifest, File> {
        if (bytes.size > MinigameRules.MAX_ZIP_BYTES) error("zip_too_large")
        // 第一遍只读条目名：先卡路径穿越/文件数，再落盘
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                names += e.name
            }
        }
        MinigameRules.validateZipEntries(names)?.let { error(it) }
        if (names.none { it == "manifest.json" }) error("missing_manifest")

        val tmp = File(root, ".tmp-${System.nanoTime()}").apply { mkdirs() }
        try {
            val tmpCanon = tmp.canonicalPath + File.separator
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    val name = e.name
                    if (e.isDirectory || name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) continue
                    val out = File(tmp, name)
                    if (!out.canonicalPath.startsWith(tmpCanon)) error("bad_zip_entry")
                    out.parentFile?.mkdirs()
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = zis.read(chunk)
                        if (n <= 0) break
                        total += n
                        if (total > MinigameRules.MAX_UNZIPPED_BYTES) error("unzipped_too_large")
                        buf.write(chunk, 0, n)
                    }
                    out.writeBytes(buf.toByteArray())
                }
            }
            val manifestFile = File(tmp, "manifest.json")
            val manifest = MinigameRules.parseManifest(manifestFile.readText()) ?: error("bad_manifest")
            MinigameRules.validateManifest(manifest)?.let { error(it) }
            if (!File(tmp, manifest.entry).isFile) error("missing_entry")
            val dest = dirOf(manifest.id, manifest.version)
            dest.parentFile?.mkdirs()
            if (dest.exists()) dest.deleteRecursively()
            if (!tmp.renameTo(dest)) {
                tmp.copyRecursively(dest, overwrite = true)
                tmp.deleteRecursively()
            }
            pruneOldVersions(dest)
            return manifest to dest
        } catch (t: Throwable) {
            tmp.deleteRecursively()
            throw t
        }
    }

    fun best(id: String): Int =
        context.getSharedPreferences(GameCloud.PREF, Context.MODE_PRIVATE).getInt("minigame_best_$id", 0)

    fun recordBest(id: String, score: Int): Int {
        val prefs = context.getSharedPreferences(GameCloud.PREF, Context.MODE_PRIVATE)
        val cur = prefs.getInt("minigame_best_$id", 0)
        if (score > cur) prefs.edit().putInt("minigame_best_$id", score).apply()
        return maxOf(cur, score)
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            out.write(buf, 0, n)
            if (out.size() > max) break
        }
        return out.toByteArray()
    }

    companion object {
        const val BUILTIN_ID = "youyou.demo.tap"
        const val DROP2026_ID = "youyou.newyear.drop2026"
        const val DROP2026_ASSET_DIR = "minigames/drop2026"
    }
}