package com.openschedule.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 属性测试：版本号比较必须构成全序（自反/反对称/传递/等价类一致），且解析-渲染可往返。 */
class UpdateVersionPropertyTest {

    private val labels = listOf("", "alpha", "beta", "rc", "dev", "a", "b")

    private fun randomVersion(random: Random): AppVersion {
        val label = labels[random.nextInt(labels.size)]
        return AppVersion(
            major = random.nextInt(0, 4),
            minor = random.nextInt(0, 4),
            patch = random.nextInt(0, 4),
            preLabel = label,
            // 正式版没有预发布序号；预发布版允许 0 或 1..14。
            preNumber = if (label.isEmpty() || random.nextInt(3) == 0) 0 else random.nextInt(1, 15),
        )
    }

    private fun render(v: AppVersion) = buildString {
        append("${v.major}.${v.minor}.${v.patch}")
        if (!v.stable) append("-${v.preLabel}${v.preNumber}")
    }

    @Test fun comparisonIsATotalPreorder() {
        val random = Random(20261228L)
        repeat(3000) { round ->
            val a = randomVersion(random)
            val b = randomVersion(random)
            val c = randomVersion(random)
            assertEquals("自反性 round=$round a=$a", 0L, a.compareTo(a).toLong())
            assertEquals("反对称性 round=$round a=$a b=$b", Integer.signum(a.compareTo(b)).toLong(), (-Integer.signum(b.compareTo(a))).toLong())
            if (a <= b && b <= c) assertTrue("传递性 round=$round a=$a b=$b c=$c", a <= c)
            if (a.compareTo(b) == 0) assertEquals("相等版本与第三个比较必须一致 round=$round a=$a b=$b c=$c", a.compareTo(c).toLong(), b.compareTo(c).toLong())
        }
    }

    @Test fun parseRenderRoundTripsAndLeadingZerosInPrereleaseNumberCompareEqual() {
        val random = Random(20261228L)
        repeat(3000) { round ->
            val v = randomVersion(random)
            val raw = render(v)
            val parsed = parseAppVersion(raw)
            assertNotNull("标准版本号必须可解析：$raw round=$round", parsed)
            assertEquals("解析-渲染必须往返一致：$raw round=$round", v, parsed)
            assertEquals("v 前缀与大小写不应改变版本：$raw", 0, parseAppVersion("v$raw")!!.compareTo(v).toLong())
            if (!v.stable) {
                val padded = "${v.major}.${v.minor}.${v.patch}-${v.preLabel}${v.preNumber.toString().padStart(2, '0')}"
                assertEquals("预发布序号前导零不应改变版本：$padded vs $raw", 0, parseAppVersion(padded)!!.compareTo(v).toLong())
            }
        }
    }
}
