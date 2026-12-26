package dev.bluebell

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.random.Random

private class FakePlayer : Player {
    val played = mutableListOf<Int>()
    var longWashes = 0
    var silent = false
    var onLost: (() -> Unit)? = null
    override suspend fun ready() {}
    override fun note(midi: Int, take: Int): Int { played += midi; return 0 }
    override fun output() = "wired"
    override fun wash() = 2
    override fun devices() = "Test headphones"
    override fun volume() = 0.5
    override fun longWash() { longWashes++ }
    override fun stop() {}
    override fun takeFocus(onLost: () -> Unit) { this.onLost = onLost }
    override fun dropFocus() {}
    override fun muted() = silent
    override fun release() {}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class AppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val file = File.createTempFile("progress", ".json").apply { delete() }
    private val csv = File.createTempFile("answers", ".csv").apply { delete() }
    private val jsonl = File.createTempFile("events", ".jsonl").apply { delete() }
    private val player = FakePlayer()
    private fun events() = jsonl.readLines().map { org.json.JSONObject(it) }
    private fun events(name: String) = events().filter { it.getString("event") == name }

    /** The log as maps from column to value. */
    private fun rows(): List<Map<String, String>> {
        val lines = csv.readLines().map { it.split(",") }
        return lines.drop(1).map { assertEquals(lines[0].size, it.size); lines[0].zip(it).toMap() }
    }

    private var today = 20_000L

    private fun model(saved: Saved? = null): Model {
        if (saved != null) Store(file).save(saved)
        return Model(Store(file), player, TrialLog(csv), EventLog(jsonl, "test"), Random(7)) { today }
    }

    private fun show(m: Model) = compose.setContent { HudTheme { App(m) } }

    private fun pass(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(b)) }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(m: Model, phase: Phase) {
        repeat(3000) { if (m.live?.phase == phase || m.live == null) return; pass(20) }
        error("never reached $phase")
    }

    private fun heard() = player.played.last() % 12

    /** Answers one question in play, [afterMs] after the note. */
    private fun reply(m: Model, afterMs: Long = 1000, choose: (Int) -> Int) {
        waitFor(m, Phase.LISTEN)
        pass(afterMs)
        m.answer(choose(heard()))
        pass(20)
    }

    private fun truth(m: Model): (Int) -> Int = { if (it in m.saved.learner.notes) it else OUTSIDE }

    private fun knowing(count: Int, score: Double = 0.6) =
        Learner(NOTE_ORDER.take(count).associateWith { Skill(score, today) })

    @Test fun firstRunThroughTheScreens() {
        val m = model()
        show(m)
        shot("2-home")
        compose.onNodeWithText("PLAY").performScrollTo().performClick()
        waitFor(m, Phase.LISTEN)
        shot("3-first-question")
        compose.onNodeWithText(if (heard() == 5) "F" else "NOT F").performClick()
        pass(20)
        assertTrue(m.live!!.last!!.right)
        repeat(9) { reply(m, 1400, truth(m)) }
        shot("4-right")
        compose.onNodeWithText("STOP").performClick()
        compose.onNodeWithText("10 of 10 right").assertIsDisplayed()
        shot("5-session")
        assertEquals("saved to disk", m.saved, Store(file).load())
        assertEquals(10, m.saved.days[today]!!.asked)
        assertEquals(10, m.saved.days[today]!!.right)
        val rows = rows()
        assertEquals(10, rows.size)
        assertEquals(player.played, rows.map { it["midi"]!!.toInt() })
        assertEquals((1..10).map { "$it" }, rows.map { it["question"] })
        assertTrue(rows.all { it["right"] == "true" && it["mode"] == "play" && it["notes"] == "F" && it["replays"] == "0" })
        assertTrue(rows.drop(1).all { it["response_ms"]!!.toLong() in 1390..1450 })
    }

    @Test fun wrongAnswerShowsAndRepeatsTheNote() {
        val m = model(Saved(knowing(5)))
        show(m)
        m.play()
        waitFor(m, Phase.LISTEN)
        while (heard() == 5 || heard() !in m.saved.learner.notes) reply(m, choose = truth(m)).also { waitFor(m, Phase.LISTEN) }
        shot("6-keyboard")
        val n = player.played.size
        val note = heard()
        compose.onNodeWithContentDescription("F").performClick()
        pass(400)
        assertFalse(m.live!!.last!!.right)
        assertEquals("the note is repeated", n + 1, player.played.size)
        assertEquals(note, heard())
        assertTrue(m.saved.learner.skill(note, today) < 0.6)
        shot("7-wrong")
        m.stop()
        shot("8-session-misses")
    }

    @Test fun hearingItAgain() {
        val m = model(Saved(knowing(1)))
        show(m)
        m.play()
        waitFor(m, Phase.LISTEN)
        val midi = player.played.single()
        pass(10_000)
        compose.onNodeWithText("AGAIN").performClick()
        pass(10_000)
        assertEquals("a replay restarts the wait", Phase.LISTEN, m.live!!.phase)
        assertEquals(listOf(midi, midi), player.played)
        reply(m, choose = truth(m))
        assertEquals("1", rows().single()["replays"])
        assertTrue(rows().single()["response_ms"]!!.toLong() > 20_000)
    }

    @Test fun walkingAwayPausesWithoutPenalty() {
        val m = model(Saved(knowing(3)))
        show(m)
        m.play()
        reply(m, choose = truth(m))
        waitFor(m, Phase.LISTEN)
        val before = m.saved
        pass(IDLE_MS + 100)
        assertEquals(Phase.PAUSED, m.live!!.phase)
        assertEquals(before, m.saved)
        assertEquals("", rows().last()["right"])
        shot("9-paused")
        val played = player.played.size
        pass(60_000)
        assertEquals("quiet while paused", played, player.played.size)
        compose.onNodeWithText("GO ON").performClick()
        reply(m, choose = truth(m))
        m.stop()
        assertEquals("the whole sitting", 2, m.result!!.answers.size)
    }

    @Test fun aNewNoteJoinsWhilePlaying() {
        val m = model(Saved(knowing(1, 0.84)))
        show(m)
        m.play()
        for (i in 1..60) {
            reply(m, choose = truth(m))
            while (m.live!!.phase == Phase.ANSWERED) pass(20)
            if (m.live!!.phase == Phase.NEW_NOTE) break
        }
        assertEquals(Phase.NEW_NOTE, m.live!!.phase)
        shot("10-new-note")
        waitFor(m, Phase.LISTEN)
        assertEquals(listOf(5, 4), m.live!!.choices)
        assertEquals(3, rows().count { it["mode"] == "listen" && it["note"] == "E" })
        m.stop()
        assertEquals(listOf(4), m.result!!.newNotes)
        assertEquals("saved to disk", m.saved, Store(file).load())
        val f = m.saved.learner.skills.getValue(5)
        assertEquals(today, f.firmDay)
        today++
        m.refresh()
        assertFalse("yesterday's note has to prove itself", m.saved.learner.skill(5, m.day) >= FIRM)
    }

    @Test fun checkHidesAnswersAndChangesNoSkill() {
        val skills = NOTE_ORDER.take(7).withIndex().associate { (i, n) -> n to Skill(0.95 - i * 0.13, today) }
        val m = model(Saved(Learner(skills), checks = listOf(Check(today - 28, 0, 3.0), Check(today - 14, 3, 2.1)),
            days = (0L..3L).associate { today - it to Day(140, 118, 118 * 1700, 900_000) }))
        show(m)
        shot("11-home-later")
        compose.onNodeWithText("RUN CHECK").performScrollTo()
        shot("12-home-bottom")
        compose.onNodeWithText("RUN CHECK").performClick()
        pass(100)
        assertEquals("ear is cleared after playing", 1, player.longWashes)
        waitFor(m, Phase.WASH)
        compose.mainClock.autoAdvance = false
        waitFor(m, Phase.LISTEN)
        compose.mainClock.advanceTimeBy(2000)
        shot("13-check")
        compose.mainClock.autoAdvance = true
        m.replay()
        while (m.live != null) {
            waitFor(m, Phase.LISTEN)
            if (m.live == null) break
            if (heard() == 0) pass(CHECK_WINDOW_MS) else { pass(500); m.answer(if (heard() < 6) heard() else (heard() + 1) % 12) }
            pass(20)
            while (m.live?.phase == Phase.ANSWERED) pass(50)
        }
        assertEquals(Check(today, 5, 0.75), m.saved.checks.last())
        assertEquals(12, player.played.size)
        assertEquals(skills, m.saved.learner.skills)
        assertEquals(4, m.saved.streak(today))
    }

    @Test fun everythingIsInTheEventLog() {
        val m = model(Saved(knowing(3)))
        show(m)
        m.refresh()
        m.play()
        waitFor(m, Phase.WASH)
        m.answer(5) // too early
        waitFor(m, Phase.LISTEN)
        pass(2000)
        m.replay()
        pass(1000)
        m.answer(if (heard() == 5) 4 else 5)
        pass(500)
        m.answer(OUTSIDE) // too late
        waitFor(m, Phase.WASH)
        m.leave()
        assertEquals(listOf("app_opened", "session_started", "wash", "tapped", "note_played", "tapped", "note_played", "tapped",
            "answered", "note_played", "tapped", "wash", "session_stopped", "app_left"), events().map { it.getString("event") })
        assertEquals(listOf("wash", "listen", "listen", "answered"), events("tapped").map { it.getString("phase") })
        assertEquals(listOf("question", "again", "correction"), events("note_played").map { it.getString("why") })
        val (first, again) = events("note_played").map { it.getLong("clock_ms") }
        assertTrue("${again - first}", again - first in 1990..2100)
        val a = events("answered").single()
        assertEquals(3, a.getJSONArray("state").length())
        assertFalse(a.getJSONArray("state").toString() == events("session_started").single().getJSONArray("state").toString())
        assertEquals("left the app", events("session_stopped").single().getString("why"))
        assertEquals("one session, joinable with the table", 1, events().mapNotNull { it.optString("session").ifEmpty { null } }.distinct().size)
        assertEquals(rows().single()["round"]!!.take(23), a.getString("session").take(23))
        assertEquals("only the real answer is in the table", 1, rows().size)
    }

    @Test fun losingTheSoundAndMuting() {
        val m = model(Saved(knowing(3)))
        show(m)
        m.play()
        reply(m, choose = truth(m))
        compose.runOnUiThread { player.onLost!!() }
        pass(5000)
        assertNull(m.live)
        assertNotNull(m.notice)
        assertEquals("the answer is kept", 1, rows().size)
        player.silent = true
        m.play()
        assertNull("nothing starts while muted", m.live)
    }

    @Test fun dataFromTheFirstVersionCarriesOver() {
        file.writeText("""{"progress":{"notes":1,"stage":"LEARN","misses":0},"recent":{},"practice":{},"checks":[{"day":20813,"correct":0,"averageMiss":3}],"seenIntro":true}""")
        val old = "time,round,mode,step,notes_learned,hints,question,questions,midi,note,octave,previous_midi,take,expected,answer,right,response_ms,limit_ms,output"
        val line = "2026-12-26T13:36:50.530+03:00,2026-12-26T13:36:41.000+03:00,check,,1,false,2,12,58,A#,3,75,0,A#,D,false,2315,5000,speaker"
        csv.writeText("$old\n$line\n")
        val m = model()
        assertEquals(listOf(Check(20813, 0, 3.0)), m.saved.checks)
        assertEquals(listOf(5), m.saved.learner.notes)
        assertEquals("$line,,,", csv.readLines()[1])
        assertEquals("2315", rows().single()["response_ms"])
        TrialLog(csv)
        assertEquals(2, csv.readLines().size)
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallScreen() {
        val m = model(Saved(knowing(11)))
        show(m)
        shot("14-small-home")
        m.play()
        waitFor(m, Phase.LISTEN)
        shot("15-small-play")
    }
}
