package dev.bluebell

import java.io.File
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/**
 * Every question ever asked, one CSV line each, written as soon as it is answered.
 * Lines are only ever added.
 */
class TrialLog(private val file: File) {
    data class Row(
        val time: OffsetDateTime,
        /** The same for every line of a session: when it started. */
        val session: OffsetDateTime,
        /** play, check, or listen (a note played from the home screen, no question). */
        val mode: String,
        /** The notes in play, in the order they joined. */
        val notes: List<Int>,
        val feedback: Boolean?,
        val question: Int,
        val questions: Int?,
        val midi: Int,
        val previousMidi: Int?,
        val take: Int,
        val expected: String,
        /** Empty when time ran out, or the app paused because nobody answered. */
        val answer: String,
        /** Null when the question didn't count. */
        val right: Boolean?,
        /** From the first start of the note to the press. */
        val responseMs: Long?,
        val limitMs: Long?,
        /** speaker, wired or bluetooth. Bluetooth adds a delay to every response time. */
        val output: String,
        val replays: Int? = null,
        /** The skill score of the note that played, after this answer. */
        val skill: Double? = null,
    )

    init {
        // Older files have fewer columns: pad them, keeping every line.
        if (file.exists()) {
            val lines = file.readLines()
            if (lines.first() != HEADER) {
                val columns = HEADER.count { it == ',' }
                val temp = File(file.path + ".new")
                temp.writeText((listOf(HEADER) + lines.drop(1).map { it + ",".repeat(columns - it.count { c -> c == ',' }) })
                    .joinToString("") { "$it\n" })
                check(temp.renameTo(file)) { "Couldn't update the log" }
            }
        }
    }

    fun add(r: Row) {
        if (!file.exists()) file.writeText("$HEADER\n")
        file.appendText(
            listOf(
                r.time.truncatedTo(ChronoUnit.MILLIS), r.session.truncatedTo(ChronoUnit.MILLIS), r.mode, null,
                r.notes.size, r.feedback, r.question, r.questions, r.midi, NOTE_NAMES[r.midi % 12], r.midi / 12 - 1,
                r.previousMidi, r.take, r.expected, r.answer, r.right, r.responseMs, r.limitMs, r.output,
                r.replays, r.skill?.let { "%.3f".format(java.util.Locale.ROOT, it) },
                r.notes.joinToString(" ") { NOTE_NAMES[it] },
            ).joinToString(",") { it?.toString() ?: "" } + "\n"
        )
    }

    companion object {
        const val HEADER = "time,round,mode,step,notes_learned,hints,question,questions,midi,note,octave," +
            "previous_midi,take,expected,answer,right,response_ms,limit_ms,output,replays,skill,notes"
    }
}
