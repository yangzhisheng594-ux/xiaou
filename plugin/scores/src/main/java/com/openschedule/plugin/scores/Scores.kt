package com.openschedule.plugin.scores

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
data class GpaCourse(
    val id: String,
    val name: String,
    val credit: Double,
    val score: Double,
    val term: String = "",
    /** User-controlled switch: some courses are not part of the GPA. */
    val countsInGpa: Boolean = true,
)

data class GpaResult(
    val gpa: Double,
    val credits: Double,
    val courseCount: Int,
    val weightedScore: Double = 0.0,
)

data class GpaTermResult(
    val term: String,
    val result: GpaResult,
)

object GpaCalculator {

    /**
     * Common 4.0 band table. HZAU states a 4.0 scale and 89-point scores map to
     * 3.7; the lower bands still need to be checked against an official
     * transcript before this app is relied on.
     */
    fun gradePoint(score: Double): Double = when {
        score >= 90 -> 4.0
        score >= 85 -> 3.7
        score >= 82 -> 3.3
        score >= 78 -> 3.0
        score >= 75 -> 2.7
        score >= 72 -> 2.3
        score >= 68 -> 2.0
        score >= 64 -> 1.5
        score >= 60 -> 1.0
        else -> 0.0
    }

    fun calculate(courses: List<GpaCourse>): GpaResult {
        val included = courses.filter { it.countsInGpa }
        val credits = included.sumOf { it.credit }
        if (credits <= 0.0) {
            return GpaResult(0.0, 0.0, included.size, 0.0)
        }
        val weighted = included.sumOf { it.credit * gradePoint(it.score) }
        val weightedScore = included.sumOf { it.credit * it.score } / credits
        return GpaResult(
            gpa = weighted / credits,
            credits = credits,
            courseCount = included.size,
            weightedScore = weightedScore,
        )
    }

    fun termResults(courses: List<GpaCourse>): List<GpaTermResult> {
        val included = courses.filter { it.countsInGpa }
        return included
            .groupBy { it.term.ifBlank { "未分学期" } }
            .toSortedMap(compareBy { if (it == "未分学期") "\uFFFF" else it })
            .map { (term, group) -> GpaTermResult(term, calculate(group)) }
    }
}

/** 学期成绩评语：按 4.0 制 GPA 整体分档，满绩给最高夸赞。 */
data class GradeComment(
    /** 主评语（大字）。 */
    val title: String,
    /** 副文案（小字鼓励）。 */
    val sub: String,
    /** 档位：0 未公布，1 加油，2 发力，3 中游，4 中上，5 优秀，6 学霸，7 满绩。 */
    val level: Int,
)

object GradeComments {
    /** 按学期/总体 GPA 取评语；gpa 为空或未公布时返回 null。 */
    fun forGpa(gpa: Double?): GradeComment? {
        if (gpa == null || gpa <= 0.0) return null
        return when {
            gpa >= 4.0 -> GradeComment("满绩收官，这学期你就是学神", "继续保持，2027 接着门门满绩、顺利上岸", 7)
            gpa >= 3.7 -> GradeComment("学霸档，离满绩只差一步", "势头很猛，再顶一顶就摸到天花板", 6)
            gpa >= 3.3 -> GradeComment("这学期学得很扎实，优秀", "薄弱课再补补，排名还能往上走一档", 5)
            gpa >= 3.0 -> GradeComment("稳稳中上，节奏不错", "保持住，把拖后腿的课拉上来就能进阶", 4)
            gpa >= 2.7 -> GradeComment("中规中矩，上升空间还很大", "先找出拖分的课，下学期往前追一追", 3)
            gpa >= 2.0 -> GradeComment("这学期差了点火候，别泄气", "抓重点、刷真题，下学期把绩点拉回来", 2)
            else -> GradeComment("形势有点紧，该上劲了", "先保证不挂科，一门一门补回来，2027 翻身", 1)
        }
    }

    /** 无数字成绩/尚未公布时的兜底提示。 */
    val PENDING = GradeComment("成绩还没出", "等公布了再来看看你的战绩", 0)
}

enum class PeGender { MALE, FEMALE }

data class PeItemScores(
    val bmi: Double = 0.0,
    val vitalCapacity: Double = 0.0,
    val sprint: Double = 0.0,
    val sitAndReach: Double = 0.0,
    val longJump: Double = 0.0,
    val strength: Double = 0.0,
    val endurance: Double = 0.0,
)

object PeCalculator {

    const val BMI_WEIGHT = 0.15
    const val VITAL_WEIGHT = 0.15
    const val SPRINT_WEIGHT = 0.20
    const val SIT_WEIGHT = 0.10
    const val JUMP_WEIGHT = 0.10
    const val STRENGTH_WEIGHT = 0.10
    const val ENDURANCE_WEIGHT = 0.20

    fun standardScore(scores: PeItemScores): Double =
        scores.bmi * BMI_WEIGHT +
            scores.vitalCapacity * VITAL_WEIGHT +
            scores.sprint * SPRINT_WEIGHT +
            scores.sitAndReach * SIT_WEIGHT +
            scores.longJump * JUMP_WEIGHT +
            scores.strength * STRENGTH_WEIGHT +
            scores.endurance * ENDURANCE_WEIGHT

    fun totalScore(scores: PeItemScores, bonus: Double): Double =
        (standardScore(scores) + bonus.coerceIn(0.0, 20.0)).coerceAtMost(120.0)

    fun grade(total: Double): String = when {
        total >= 90 -> "优秀"
        total >= 80 -> "良好"
        total >= 60 -> "及格"
        else -> "不及格"
    }

    /** 毕业当年占 50%，其余学年平均分占 50%。 */
    fun graduationScore(yearTotals: List<Double>): Double {
        if (yearTotals.isEmpty()) return 0.0
        if (yearTotals.size == 1) return yearTotals.first()
        val senior = yearTotals.last()
        val previous = yearTotals.dropLast(1).average()
        return (senior * 0.5 + previous * 0.5).coerceAtMost(120.0)
    }

    fun percentage(total: Double): Int = total.roundToInt()
}
