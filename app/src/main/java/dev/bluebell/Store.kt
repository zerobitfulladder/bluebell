package dev.bluebell

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Check(val day: Long, val correct: Int, val averageMiss: Double)

/** One day of playing. [rightMs] adds up the response times of the right answers. */
data class Day(val asked: Int = 0, val right: Int = 0, val rightMs: Long = 0, val playedMs: Long = 0)

data class Saved(
    val learner: Learner = Learner(),
    val days: Map<Long, Day> = emptyMap(),
    val checks: List<Check> = emptyList(),
) {
    fun streak(today: Long): Int {
        var day = if (today in days) today else today - 1
        var n = 0
        while (day-- in days) n++
        return n
    }
}

class Store(file: File) {
    private val file = AtomicFile(file)

    fun load(): Saved {
        if (!file.baseFile.exists()) return Saved()
        val o = JSONObject(file.readFully().decodeToString())
        val skills = o.optJSONObject("skills")
        val days = o.optJSONObject("days")
        val checks = o.getJSONArray("checks")
        return Saved(
            // Files from before play mode have no skills; nothing had been learned yet.
            learner = if (skills == null) Learner() else Learner(
                skills.keys().asSequence().associate { k ->
                    k.toInt() to skills.getJSONObject(k).run {
                        Skill(getDouble("score"), getLong("day"), optInt("holds"),
                            if (has("firmDay")) getLong("firmDay") else null, optInt("answers"))
                    }
                },
                o.getInt("sinceNew"),
            ),
            days = days?.keys()?.asSequence()?.associate { k ->
                k.toLong() to days.getJSONObject(k).run { Day(getInt("asked"), getInt("right"), getLong("rightMs"), getLong("playedMs")) }
            }.orEmpty(),
            checks = List(checks.length()) { i ->
                checks.getJSONObject(i).run { Check(getLong("day"), getInt("correct"), getDouble("averageMiss")) }
            },
        )
    }

    fun save(s: Saved) {
        val o = JSONObject()
            .put("skills", JSONObject().apply {
                s.learner.skills.forEach { (n, k) -> put("$n", JSONObject().put("score", k.score).put("day", k.day)
                    .put("holds", k.holds).put("firmDay", k.firmDay).put("answers", k.answers)) }
            })
            .put("sinceNew", s.learner.sinceNew)
            .put("days", JSONObject().apply {
                s.days.forEach { (d, v) ->
                    put("$d", JSONObject().put("asked", v.asked).put("right", v.right).put("rightMs", v.rightMs).put("playedMs", v.playedMs))
                }
            })
            .put("checks", JSONArray().apply {
                s.checks.forEach {
                    put(JSONObject().put("day", it.day).put("correct", it.correct).put("averageMiss", it.averageMiss))
                }
            })
        val out = file.startWrite()
        try {
            out.write(o.toString().encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
