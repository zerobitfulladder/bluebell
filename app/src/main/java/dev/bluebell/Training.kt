package dev.bluebell

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/** The rules of the training. Notes are pitch classes: 0 is C, 11 is B. */

const val OUTSIDE = -1
const val LOWEST = 48 // C3
const val HIGHEST = 83 // B5
const val TONE_MS = 800L

val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/** Starts on F and grows outward, so the learned notes are always neighbours. */
val NOTE_ORDER = listOf(5, 4, 6, 3, 7, 2, 8, 1, 9, 0, 10, 11)

/** Unlearned notes up to two semitones either side of the learned ones. */
fun neighbours(notes: Collection<Int>): List<Int> =
    notes.flatMap { n -> listOf(-2, -1, 1, 2).map { (n + it).mod(12) } }.distinct() - notes.toSet()

fun semitonesApart(a: Int, b: Int): Int = abs(a - b).let { min(it, 12 - it) }

data class Trial(val midi: Int, val answer: Int) {
    val note get() = midi % 12
}

/**
 * How well a note is known, from 0 to 1, as of [day].
 *
 * One good evening proves little, so a new note fades by a fifth overnight. Each later day
 * on which it is firm again counts as a [holds], and halves how fast it fades.
 */
data class Skill(
    val score: Double,
    val day: Long,
    val holds: Int = 0,
    /** The last day it was firm, null if it never was. */
    val firmDay: Long? = null,
    /** Answers that moved this score on [day]. */
    val answers: Int = 0,
) {
    /** Time alone never takes a note below where a new one starts; only misses do. */
    fun on(today: Long): Double {
        val dailyLoss = 0.2 / (1 shl holds)
        val faded = score * (1 - dailyLoss).pow((today - day).coerceAtLeast(0).toDouble())
        return maxOf(faded, minOf(score, NEW_SKILL))
    }

    /** Moves part of the way toward what the latest answer was worth. */
    fun after(worth: Double, step: Double, today: Long): Skill {
        val now = on(today)
        val next = Skill(now + step * (worth - now), today, holds, firmDay, if (today == day) answers + 1 else 1)
        return when {
            // Forgotten: back to fading like a new note. It can earn a hold again from tomorrow.
            worth == 0.0 && next.score < FORGOTTEN && firmDay != null -> next.copy(holds = 0, firmDay = today)
            next.score < FIRM -> next
            firmDay == null -> next.copy(firmDay = today)
            today > firmDay && next.answers >= HOLD_ANSWERS -> next.copy(holds = minOf(holds + 1, MAX_HOLDS), firmDay = today)
            else -> next
        }
    }
}

const val FORGOTTEN = 0.5
/** Answers needed on a day before being firm counts as having held. */
const val HOLD_ANSWERS = 5
/** Fades by 0.6% a day at most holds. */
const val MAX_HOLDS = 5
const val NEW_SKILL = 0.2
/** How far one answer moves a score. With these, always pressing F unlocks a note in about 0.1% of 1000-question runs. */
const val STEP = 0.07
const val FALSE_ALARM_STEP = 0.105
/** Around nine in ten right, and quick. */
const val FIRM = 0.85
const val QUICK_MS = 2500L
const val SLOW_MS = 5000L
/** What a slow or replayed right answer is worth: too little to ever make a note firm. */
const val SLOW_WORTH = 0.6

fun worth(right: Boolean, responseMs: Long, replays: Int): Double = when {
    !right -> 0.0
    replays > 0 -> SLOW_WORTH
    else -> 1 - (1 - SLOW_WORTH) * ((responseMs - QUICK_MS).toDouble() / (SLOW_MS - QUICK_MS)).coerceIn(0.0, 1.0)
}

/** The notes in play and how well each is known. */
data class Learner(
    val skills: Map<Int, Skill> = mapOf(NOTE_ORDER[0] to Skill(NEW_SKILL, 0)),
    /** Questions answered since the last note joined. */
    val sinceNew: Int = 0,
) {
    val notes: List<Int> get() = NOTE_ORDER.filter { it in skills }
    val nextNote: Int? get() = NOTE_ORDER.firstOrNull { it !in skills }

    fun skill(note: Int, today: Long) = skills[note]?.on(today) ?: 0.0
    fun shaky(today: Long) = notes.filter { skill(it, today) < FIRM }

    fun answered(trial: Trial, picked: Int, responseMs: Long, replays: Int, today: Long): Learner {
        val right = picked == trial.answer
        val next = skills.toMutableMap()
        fun update(note: Int, worth: Double, step: Double) {
            next[note]?.let { next[note] = it.after(worth, step, today) }
        }
        update(trial.answer, worth(right, responseMs, replays), STEP)
        // Hearing E and pressing F says something about F too. Without this, always pressing F would look like skill.
        if (!right) update(picked, 0.0, FALSE_ALARM_STEP)
        return copy(skills = next, sinceNew = sinceNew + 1)
    }

    /**
     * Whether the next note should join. The first note has to be firm. After that one note
     * may stay shaky without holding up the rest, so at most two are being learned at a time.
     */
    fun roomForNew(today: Long): Boolean {
        if (nextNote == null) return false
        val shaky = shaky(today).size
        return if (skills.size == 1) shaky == 0 else shaky <= 1 && sinceNew >= 20
    }

    fun withNew(today: Long): Learner =
        nextNote?.let { Learner(skills + (it to Skill(NEW_SKILL, today)), sinceNew = 0) } ?: this

    /** The next question: shaky notes come up more often, firm ones less, but never rarely enough to give it away. */
    fun ask(previousMidi: Int?, today: Long, random: Random): Trial {
        val around = neighbours(notes)
        // Never more than half: otherwise "none of these" would be a good guess every time.
        val outsideShare = min(0.5, around.size.toDouble() / (around.size + notes.size))
        if (random.nextDouble() < outsideShare)
            return Trial(voice(around.random(random), previousMidi, 6, random), OUTSIDE)
        val weights = notes.map { it to 0.3 + (1 - skill(it, today)) }
        var left = random.nextDouble() * weights.sumOf { it.second }
        val note = weights.firstOrNull { (_, w) -> left -= w; left <= 0 }?.first ?: notes.last()
        return Trial(voice(note, previousMidi, 6, random), note)
    }
}

/** Every note once, with jumps of more than an octave so intervals are little help. */
fun checkTrials(random: Random): List<Trial> {
    var previous: Int? = null
    return (0..11).shuffled(random).map { note -> Trial(voice(note, previous, 13, random), note).also { previous = it.midi } }
}

/** Chooses an octave for a note, keeping away from the one before it. */
private fun voice(note: Int, previous: Int?, minJump: Int, random: Random): Int {
    val octaves = (LOWEST..HIGHEST).filter { it % 12 == note }
    if (previous == null) return octaves.random(random)
    return octaves.filter { abs(it - previous) >= minJump }.ifEmpty { octaves - previous }.random(random)
}
