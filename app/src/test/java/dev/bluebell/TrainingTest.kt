package dev.bluebell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class TrainingTest {
    private fun knowing(count: Int, score: Double = 0.5) =
        Learner(NOTE_ORDER.take(count).associateWith { Skill(score, 0) })

    private fun questions(l: Learner, n: Int, random: Random): List<Trial> {
        var previous: Int? = null
        return List(n) { l.ask(previous, 0, random).also { previous = it.midi } }
    }

    /** Plays [n] questions with [reply] giving the pick and the time taken; returns the learner after each. */
    private fun train(n: Int, seed: Int, from: Learner = Learner(), reply: (Learner, Trial, Random) -> Pair<Int, Long>): List<Learner> {
        val random = Random(seed)
        var l = from
        var previous: Int? = null
        return List(n) {
            val t = l.ask(previous, 0, random)
            previous = t.midi
            val (pick, ms) = reply(l, t, random)
            l = l.answered(t, pick, ms, 0, 0)
            if (l.roomForNew(0)) l = l.withNew(0)
            l
        }
    }

    @Test fun learnedNotesAreAlwaysNeighbours() {
        assertEquals((0..11).toSet(), NOTE_ORDER.toSet())
        for (n in 2..12) assertTrue(NOTE_ORDER.take(n - 1).any { semitonesApart(it, NOTE_ORDER[n - 1]) == 1 })
    }

    @Test fun questionsAreInRangeAndLabelledCorrectly() {
        for (n in 1..12) {
            val l = knowing(n)
            val trials = questions(l, 2000, Random(n))
            trials.forEach {
                assertTrue(it.midi in LOWEST..HIGHEST)
                assertEquals(if (it.note in l.notes) it.note else OUTSIDE, it.answer)
            }
            trials.zipWithNext { a, b -> assertTrue(abs(a.midi - b.midi) >= 6) }
            assertEquals(3, trials.map { it.midi / 12 }.distinct().size)
            val commonest = trials.groupingBy { it.answer }.eachCount().values.max() / 2000.0
            assertTrue("$n notes: $commonest", commonest < 0.54)
        }
    }

    @Test fun previousOctaveGivesNoClue() {
        questions(Learner(), 30_000, Random(1)).zipWithNext().groupBy { it.first.midi / 12 }.values.forEach { l ->
            assertEquals(0.5, l.count { it.second.answer == 5 } / l.size.toDouble(), 0.03)
        }
    }

    @Test fun shakyNotesComeUpMoreButFirmOnesStay() {
        val l = Learner(NOTE_ORDER.take(6).associateWith { Skill(if (it == 2) 0.2 else 0.95, 0) })
        val counts = questions(l, 20_000, Random(3)).groupingBy { it.answer }.eachCount()
        assertTrue(counts.getValue(2) > 2 * counts.getValue(5))
        assertTrue(counts.getValue(5) > 20_000 * 0.04)
        assertTrue("one note must not dominate", counts.getValue(2) < 20_000 * 0.3)
    }

    @Test fun guessingAlmostNeverUnlocksAnything() {
        val strategies = listOf<(Learner, Trial, Random) -> Int>(
            { _, _, _ -> 5 },
            { _, _, _ -> OUTSIDE },
            { l, _, r -> (l.notes + OUTSIDE).random(r) },
        )
        strategies.forEachIndexed { i, s ->
            val fooled = (1..2000).count { seed -> train(1000, seed) { l, t, r -> s(l, t, r) to 1000 }.last().notes.size > 1 }
            println("strategy $i fooled it in $fooled of 2000 runs")
            assertTrue("strategy $i: $fooled of 2000", fooled <= 10)
        }
    }

    @Test fun slowOrReplayedAnswersCannotFirmUpANote() {
        assertEquals(1, train(2000, 1) { _, t, _ -> t.answer to 6000L }.last().notes.size)
        var l = Learner()
        repeat(500) { l = l.answered(Trial(53, 5), 5, 1000, replays = 1, 0) }
        assertEquals(SLOW_WORTH, l.skill(5, 0), 0.01)
    }

    @Test fun aGoodEarGetsAllTwelveOneAtATime() {
        val run = train(2500, 1) { _, t, _ -> t.answer to 1500L }
        assertEquals(12, run.last().notes.size)
        run.zipWithNext { a, b -> assertTrue(b.notes.size - a.notes.size in 0..1) }
        val firstJoin = run.indexOfFirst { it.notes.size == 2 }
        assertTrue("second note after $firstJoin questions", firstJoin in 25..90)
    }

    @Test fun ninetyFivePercentIsEnoughToAdvance() {
        for (seed in 1..20) {
            val l = train(4000, seed) { l, t, r -> (if (r.nextDouble() < 0.95) t.answer else (l.notes + OUTSIDE - t.answer).random(r)) to 1800L }.last()
            assertTrue("seed $seed: ${l.notes.size}", l.notes.size >= 8)
        }
    }

    @Test fun oneStubbornNoteDoesNotBlockTheRest() {
        // D# is always called "none of these".
        val l = train(3000, 5) { _, t, _ -> (if (t.answer == 3) OUTSIDE else t.answer) to 1500L }.last()
        assertEquals(12, l.notes.size)
        assertEquals(listOf(3), l.shaky(0))
    }

    @Test fun twoShakyNotesStopNewOnes() {
        val l = Learner(NOTE_ORDER.take(4).associateWith { Skill(if (it in listOf(3, 6)) 0.4 else 0.95, 0) }, sinceNew = 500)
        assertFalse(l.roomForNew(0))
    }

    @Test fun aWrongPickCountsAgainstBothNotes() {
        val l = knowing(3).answered(Trial(52, 4), 5, 1000, 0, 0)
        assertEquals(0.465, l.skill(4, 0), 1e-9)
        assertEquals(0.4475, l.skill(5, 0), 1e-9)
        assertEquals(0.5, l.skill(6, 0), 1e-9)
    }

    private fun Skill.right(times: Int, day: Long) = (1..times).fold(this) { s, _ -> s.after(1.0, STEP, day) }
    private fun Skill.wrong(times: Int, day: Long) = (1..times).fold(this) { s, _ -> s.after(0.0, STEP, day) }

    @Test fun aNewNoteFadesOvernightAndHoldingSlowsIt() {
        var s = Skill(NEW_SKILL, 0).right(40, 0)
        assertEquals(0, s.holds)
        assertTrue(s.on(0) > 0.95)
        assertTrue("shaky the next day", s.on(1) < FIRM)
        assertEquals("firm again after a few", 7, (1..50).first { s.right(it, 1).score >= FIRM })
        val kept = mutableListOf<Double>()
        for (day in 1L..6L) {
            s = s.right(12, day)
            kept += s.on(day + 1) / s.on(day)
        }
        assertEquals(listOf(0.9, 0.95, 0.975, 0.9875, 0.99375, 0.99375), kept.map { Math.round(it * 100000) / 100000.0 })
    }

    @Test fun fadingStopsWhereANewNoteStarts() {
        assertEquals(NEW_SKILL, Learner().skill(5, 20_813), 1e-9)
        assertEquals(NEW_SKILL, Skill(0.9, 100).on(500), 1e-9)
        assertEquals(0.1, Skill(0.1, 100).on(500), 1e-9)
    }

    @Test fun manyRoundsInOneDayAreStillOneHold() {
        val s = Skill(NEW_SKILL, 0).right(500, 0).right(500, 1)
        assertEquals(1, s.holds)
    }

    @Test fun oneLuckyAnswerIsNotAHold() {
        val s = Skill(0.99, 10, holds = 3, firmDay = 10)
        assertTrue(s.on(11) >= FIRM)
        assertEquals(3, s.right(4, 11).holds)
        assertEquals(4, s.right(5, 11).holds)
    }

    @Test fun aForgottenNoteStartsOver() {
        val s = Skill(0.95, 10, holds = 4, firmDay = 10).wrong(12, 11)
        assertEquals(0, s.holds)
        assertEquals("not again the same day", 0, s.right(60, 11).holds)
        assertEquals(1, s.right(60, 11).right(20, 12).holds)
        assertEquals("a slip or two is fine", 4, Skill(0.95, 10, 4, 10).wrong(2, 11).holds)
    }

    @Test fun aNewDayStartsWithYesterdaysNotes() {
        val l = train(400, 1) { _, t, _ -> t.answer to 1500L }.last()
        assertTrue(l.notes.size > 2)
        assertFalse(l.copy(sinceNew = 500).roomForNew(1))
    }

    @Test fun worthFallsWithTime() {
        assertEquals(1.0, worth(true, 1000, 0), 1e-9)
        assertEquals(1.0, worth(true, 2500, 0), 1e-9)
        assertEquals(0.8, worth(true, 3750, 0), 1e-9)
        assertEquals(0.6, worth(true, 9000, 0), 1e-9)
        assertEquals(0.0, worth(false, 500, 0), 1e-9)
    }

    @Test fun checkCoversTwelveNotesWithWideJumps() {
        for (s in 1..300) {
            val trials = checkTrials(Random(s))
            assertEquals((0..11).toSet(), trials.map { it.answer }.toSet())
            trials.zipWithNext { a, b -> assertTrue(abs(a.midi - b.midi) > 12) }
        }
    }

    @Test fun semitoneDistanceWrapsAround() {
        assertEquals(1, semitonesApart(11, 0))
        assertEquals(3.0, (0..11).map { semitonesApart(0, it) }.average(), 1e-9)
    }
}
