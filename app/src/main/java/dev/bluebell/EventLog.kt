package dev.bluebell

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime

/**
 * Everything that happens, raw, one JSON object a line, only ever added to. [TrialLog] is the tidy
 * table of answers; this is for the questions nobody has thought of yet.
 */
class EventLog(private val file: File, private val build: String) {
    /** Set while a session runs, and written on every line of it. */
    var session: OffsetDateTime? = null

    fun add(event: String, vararg details: Pair<String, Any?>) {
        val o = JSONObject()
            .put("time", OffsetDateTime.now().toString())
            // Never jumps, unlike the time of day: use it for the time between two events.
            .put("clock_ms", SystemClock.elapsedRealtime())
            .put("build", build)
            .put("event", event)
        session?.let { o.put("session", it.toString()) }
        details.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        file.appendText("$o\n")
    }
}

/** The whole state of the training, so any moment can be reconstructed without rerunning the rules. */
fun Learner.toJson(today: Long): JSONArray = JSONArray(notes.map { n ->
    val s = skills.getValue(n)
    JSONObject().put("note", NOTE_NAMES[n]).put("skill", s.on(today)).put("holds", s.holds)
        .put("firm_day", s.firmDay ?: JSONObject.NULL).put("answers_today", if (s.day == today) s.answers else 0)
})
