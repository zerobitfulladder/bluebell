package dev.bluebell

import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.random.Random

/** Plain play goes on until it is stopped. The check asks all twelve notes once and keeps the answers to itself. */
enum class Mode { PLAY, CHECK }

enum class Phase { LOADING, LONG_WASH, WASH, LISTEN, ANSWERED, NEW_NOTE, PAUSED }

/** [picked] is null when time ran out. */
data class Answer(val trial: Trial, val picked: Int?, val responseMs: Long?) {
    val right get() = picked == trial.answer
}

data class Live(
    val mode: Mode,
    /** Counts from 1. */
    val question: Int,
    /** Notes that can be picked as an answer. */
    val choices: List<Int>,
    val phase: Phase,
    val last: Answer? = null,
)

data class Result(val mode: Mode, val answers: List<Answer>, val newNotes: List<Int>) {
    val right = answers.count { it.right }
}

const val CHECK_WINDOW_MS = 5000L
const val CHECK_SIZE = 12
/** After this long with no answer, playing pauses. */
const val IDLE_MS = 15_000L
/** What a random guess misses by on average, used when there was no answer at all. */
const val GUESS_MISS = 3

private sealed interface Press {
    data class Pick(val choice: Int, val at: Long) : Press
    data object Replay : Press
}

class Model(
    private val store: Store,
    private val player: Player,
    private val log: TrialLog,
    private val events: EventLog,
    private val random: Random = Random.Default,
    private val today: () -> Long = { LocalDate.now().toEpochDay() },
) : ViewModel() {
    var saved by mutableStateOf(store.load())
        private set
    var live by mutableStateOf<Live?>(null)
        private set
    var result by mutableStateOf<Result?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var day by mutableStateOf(today())
        private set

    private var job: Job? = null
    private var presses = Channel<Press>(Channel.UNLIMITED)
    private val answers = mutableListOf<Answer>()
    private val newNotes = mutableListOf<Int>()

    /** Called when the app comes to the front: the date may have changed. */
    fun refresh() {
        day = today()
        events.add("app_opened", "state" to saved.learner.toJson(day), "since_new" to saved.learner.sinceNew, "volume" to player.volume(),
            "output" to player.output(), "devices" to player.devices(), "phone" to "${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
    }

    /** Called when the app goes out of sight. */
    fun leave() {
        stop("left the app")
        events.add("app_left")
    }

    fun play() = start(Mode.PLAY) { session ->
        var question = 1
        var previous: Int? = null
        while (true) {
            val trial = saved.learner.ask(previous, day, random)
            if (!askInPlay(session, question, trial, previous)) {
                live = live?.copy(phase = Phase.PAUSED)
                events.add("paused")
                player.dropFocus()
                return@start
            }
            previous = trial.midi
            question++
            if (saved.learner.roomForNew(day)) introduceNew()
        }
    }

    fun check() = start(Mode.CHECK) { session ->
        // Wipe out whatever was heard while playing.
        if (day in saved.days) {
            live = live?.copy(phase = Phase.LONG_WASH)
            player.longWash()
            events.add("long_wash")
            delay(LONG_WASH_MS)
        }
        val trials = checkTrials(random)
        trials.forEachIndexed { i, trial -> askInCheck(session, i, trial, trials.getOrNull(i - 1)?.midi) }
        val miss = answers.map { a -> a.picked?.let { semitonesApart(it, a.trial.note) } ?: GUESS_MISS }.average()
        update(saved.copy(checks = saved.checks + Check(day, answers.count { it.right }, miss)))
        player.dropFocus()
        events.add("check_finished", "right" to answers.count { it.right }, "average_miss" to miss)
        events.session = null
        live = null
        result = Result(Mode.CHECK, answers.toList(), emptyList())
    }

    private fun start(mode: Mode, run: suspend (OffsetDateTime) -> Unit) {
        if (silent()) return
        result = null
        job?.cancel()
        player.stop()
        // Going on after a pause belongs to the same sitting, so the summary covers all of it.
        if (live?.phase != Phase.PAUSED) {
            answers.clear()
            newNotes.clear()
        }
        val choices = if (mode == Mode.CHECK) NOTE_NAMES.indices.toList() else saved.learner.notes
        live = Live(mode, answers.size + 1, choices, Phase.LOADING)
        player.takeFocus {
            stop("another app took the sound")
            notice = "Stopped: another app took the sound"
        }
        job = viewModelScope.launch {
            player.ready()
            val session = OffsetDateTime.now()
            events.session = session
            events.add("session_started", "mode" to mode.name.lowercase(), "after_pause" to answers.isNotEmpty(),
                "state" to saved.learner.toJson(day), "since_new" to saved.learner.sinceNew, "volume" to player.volume(),
                "output" to player.output(), "devices" to player.devices())
            run(session)
        }
    }

    private suspend fun washed(question: Int) {
        live = live?.copy(question = question, choices = if (live?.mode == Mode.PLAY) saved.learner.notes else live!!.choices,
            phase = Phase.WASH, last = null)
        events.add("wash", "sound" to player.wash(), "question" to question)
        delay(WASH_MS + 300)
        presses = Channel(Channel.UNLIMITED)
        live = live?.copy(phase = Phase.LISTEN)
    }

    /** Returns false if nobody answered. */
    private suspend fun askInPlay(session: OffsetDateTime, question: Int, trial: Trial, previous: Int?): Boolean {
        val startedAt = SystemClock.elapsedRealtime()
        washed(answers.size + 1)
        val playedAt = SystemClock.elapsedRealtime()
        val take = sound(trial.midi, "question")
        var replays = 0
        var pick: Press.Pick? = null
        while (pick == null) {
            when (val press = withTimeoutOrNull(IDLE_MS) { presses.receive() }) {
                null -> break
                is Press.Pick -> pick = press
                Press.Replay -> {
                    replays++
                    sound(trial.midi, "again", take)
                }
            }
        }
        val answer = pick?.let { Answer(trial, it.choice, it.at - playedAt) }
        val notes = saved.learner.notes
        if (answer != null) {
            answers += answer
            val ms = answer.responseMs!!
            val d = saved.days[day] ?: Day()
            update(saved.copy(
                learner = saved.learner.answered(trial, pick.choice, ms, replays, day),
                days = saved.days + (day to Day(d.asked + 1, d.right + if (answer.right) 1 else 0,
                    d.rightMs + if (answer.right) ms else 0, d.playedMs + SystemClock.elapsedRealtime() - startedAt)),
            ))
        }
        log.add(TrialLog.Row(OffsetDateTime.now(), session, "play", notes, true, question, null, trial.midi, previous, take,
            logName(trial.answer), answer?.let { logName(it.picked!!) } ?: "", answer?.right, answer?.responseMs, null,
            player.output(), replays, saved.learner.skills[trial.note]?.on(day)))
        events.add("answered", "expected" to logName(trial.answer), "note" to NOTE_NAMES[trial.note],
            "answer" to answer?.let { logName(it.picked!!) }, "right" to answer?.right, "response_ms" to answer?.responseMs,
            "replays" to replays, "state" to saved.learner.toJson(day), "since_new" to saved.learner.sinceNew)
        if (answer == null) return false

        live = live?.copy(phase = Phase.ANSWERED, last = answer)
        if (answer.right) delay(800) else {
            delay(300)
            sound(trial.midi, "correction", take)
            delay(1500)
        }
        return true
    }

    private suspend fun introduceNew() {
        val note = saved.learner.nextNote ?: return
        update(saved.copy(learner = saved.learner.withNew(day)))
        newNotes += note
        events.add("note_joined", "note" to NOTE_NAMES[note], "state" to saved.learner.toJson(day))
        live = live?.copy(phase = Phase.NEW_NOTE, choices = saved.learner.notes, last = null)
        delay(600)
        playOctaves(note)
    }

    private suspend fun askInCheck(session: OffsetDateTime, index: Int, trial: Trial, previous: Int?) {
        washed(index + 1)
        val playedAt = SystemClock.elapsedRealtime()
        val take = sound(trial.midi, "check")
        val pick = withTimeoutOrNull(CHECK_WINDOW_MS) {
            var p = presses.receive()
            while (p !is Press.Pick) p = presses.receive()
            p
        }
        val answer = Answer(trial, pick?.choice, pick?.let { it.at - playedAt })
        answers += answer
        log.add(TrialLog.Row(OffsetDateTime.now(), session, "check", saved.learner.notes, false, index + 1, CHECK_SIZE,
            trial.midi, previous, take, logName(trial.answer), answer.picked?.let { logName(it) } ?: "", answer.right,
            answer.responseMs, CHECK_WINDOW_MS, player.output(), 0))
        events.add("check_answered", "expected" to logName(trial.answer), "answer" to answer.picked?.let { logName(it) },
            "right" to answer.right, "response_ms" to answer.responseMs)
        live = live?.copy(phase = Phase.ANSWERED, last = answer)
        delay(250)
    }

    fun answer(choice: Int) {
        // Taps that come too early or too late don't count, but they are kept.
        events.add("tapped", "choice" to logName(choice), "phase" to live?.phase?.name?.lowercase())
        if (live?.phase == Phase.LISTEN) presses.trySend(Press.Pick(choice, SystemClock.elapsedRealtime()))
    }

    fun replay() {
        events.add("tapped", "choice" to "again", "phase" to live?.phase?.name?.lowercase())
        if (live?.phase == Phase.LISTEN && live?.mode == Mode.PLAY) presses.trySend(Press.Replay)
    }

    /** Ends playing and shows how it went. A check that is stopped doesn't count. */
    fun stop(why: String = "stop button") {
        val was = live
        if (was != null) events.add("session_stopped", "why" to why, "phase" to was.phase.name.lowercase(), "answered" to answers.size)
        events.session = null
        job?.cancel()
        player.stop()
        player.dropFocus()
        live = null
        if (was?.mode == Mode.PLAY && answers.isNotEmpty()) result = Result(Mode.PLAY, answers.toList(), newNotes.toList())
        else if (was?.mode == Mode.CHECK) notice = "Check stopped, no score"
    }

    fun closeResult() {
        result = null
    }

    /** Plays a learned note in all three octaves. */
    fun listen(note: Int) {
        if (silent()) return
        job?.cancel()
        job = viewModelScope.launch {
            player.ready()
            playOctaves(note)
        }
    }

    private suspend fun playOctaves(note: Int) {
        val session = OffsetDateTime.now()
        val octaves = (LOWEST..HIGHEST).filter { it % 12 == note }.shuffled(random)
        octaves.forEachIndexed { i, midi ->
            val take = sound(midi, "listen")
            log.add(TrialLog.Row(OffsetDateTime.now(), session, "listen", saved.learner.notes, null, i + 1, octaves.size,
                midi, octaves.getOrNull(i - 1), take, "", "", null, null, null, player.output()))
            delay(TONE_MS + 150)
        }
    }

    private fun sound(midi: Int, why: String, take: Int? = null): Int {
        val used = if (take == null) player.note(midi) else player.note(midi, take)
        events.add("note_played", "why" to why, "midi" to midi, "note" to NOTE_NAMES[midi % 12], "take" to used,
            "volume" to player.volume(), "output" to player.output())
        return used
    }

    private fun silent(): Boolean {
        notice = if (player.muted()) "Media volume is off" else null
        return notice != null
    }

    private fun logName(choice: Int) = if (choice == OUTSIDE) "none" else NOTE_NAMES[choice]

    private fun update(s: Saved) {
        store.save(s)
        saved = s
    }

    override fun onCleared() = player.release()
}
