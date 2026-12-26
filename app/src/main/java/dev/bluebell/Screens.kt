package dev.bluebell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun App(model: Model) {
    val live = model.live
    val result = model.result
    val screen = when {
        live != null -> "play"
        result != null -> "result"
        else -> "home"
    }
    Box(Modifier.fillMaxSize().background(Hud.black).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            key(screen) {
                Spawn {
                    when {
                        live != null -> PlayScreen(live, model)
                        result != null -> ResultScreen(result, model)
                        else -> HomeScreen(model)
                    }
                }
            }
        }
    }
}

@Composable
private fun Page(frame: Color = Hud.cyan, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) { Plate(frame, content = content) }

@Composable
private fun Body(text: String, color: Color = Hud.fg) = Text(text, color = color)

private fun seconds(ms: Long) = "%.1f s".format(ms / 1000.0)

private fun percent(part: Int, whole: Int) = "${(100.0 * part / whole).roundToInt()}%"

@Composable
private fun HomeScreen(model: Model) = Page {
    val saved = model.saved
    val learner = saved.learner
    val today = saved.days[model.day]

    Heading("Bluebell", if (learner.notes.size == 1) "first note F" else "${learner.notes.size} of 12 notes")
    model.notice?.let { Body(it, Hud.yellow) }

    Keyboard(learner.notes, model::listen, height = 192.dp, level = { learner.skill(it, model.day) })

    HudButton("Play", model::play, Modifier.fillMaxWidth(), solid = true)

    Card(Hud.violet) {
        Heading("Today")
        Readout("Answered", "${today?.asked ?: 0}")
        if (today != null) {
            Readout("Right", percent(today.right, today.asked))
            if (today.right > 0) Readout("Average time", seconds(today.rightMs / today.right))
            Readout("Played", "${today.playedMs / 60_000} min")
        }
        Readout("Days in a row", "${saved.streak(model.day)}")
    }

    Card(Hud.yellow) {
        Heading("Check")
        saved.checks.lastOrNull()?.let {
            Readout("Last score", "${it.correct} of 12")
            Readout("Last taken", when (val ago = model.day - it.day) { 0L -> "today"; 1L -> "yesterday"; else -> "$ago days ago" })
        }
        if (saved.checks.size > 1) CheckColumns(saved.checks.takeLast(14))
        HudButton("Run check", model::check, Modifier.fillMaxWidth())
    }
}

/** One column a check, twelve cells tall, the newest at the right. */
@Composable
private fun CheckColumns(checks: List<Check>) = Canvas(
    Modifier.fillMaxWidth().height(94.dp).clearAndSetSemantics {
        contentDescription = "Recent check scores out of 12: " + checks.joinToString { "${it.correct}" }
    },
) {
    val gap = 2.dp.roundToPx()
    val columnGap = 4.dp.roundToPx()
    val h = ((size.height + gap) / 12).toInt() - gap
    val w = ((size.width + columnGap) / 14).toInt() - columnGap
    for (column in 0 until 14) {
        val score = checks.getOrNull(column - (14 - checks.size))?.correct ?: 0
        for (row in 0 until 12) {
            val on = row < score
            val color = if (!on) Hud.gutter else if (column == 13) Hud.violet else Hud.violet.copy(alpha = 0.6f)
            drawRect(color, Offset((column * (w + columnGap)).toFloat(), size.height - (row + 1) * (h + gap) + gap),
                Size(w.toFloat(), h.toFloat()))
        }
    }
}

@Composable
private fun PlayScreen(live: Live, model: Model) {
    val play = live.mode == Mode.PLAY
    val paused = live.phase == Phase.PAUSED
    BackHandler { model.stop("back") }
    val view = LocalView.current
    DisposableEffect(paused) {
        view.keepScreenOn = !paused
        onDispose { view.keepScreenOn = false }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(if (play) "Play" else "Check", if (play) "note ${live.question}" else "${live.question} of $CHECK_SIZE")
            HudButton("Stop", { model.stop() })
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Status(live) }

        when {
            !play -> TimeLeft(live)
            paused -> HudButton("Go on", model::play, Modifier.fillMaxWidth(), solid = true)
            // Always there, so nothing jumps; quiet while there is nothing to replay.
            else -> HudButton("Again", model::replay, Modifier.fillMaxWidth(), enabled = live.phase == Phase.LISTEN)
        }
        Spacer(Modifier.height(12.dp))

        val shown = live.last?.takeIf { live.phase == Phase.ANSWERED }
        fun lit(choice: Int): Color? = when {
            live.phase == Phase.NEW_NOTE && choice == live.choices.last() -> Hud.yellow
            shown == null -> null
            !play -> if (choice == shown.picked) Hud.magenta else null
            choice == shown.trial.answer -> Hud.lime
            choice == shown.picked -> Hud.red
            else -> null
        }
        if (live.choices.size == 1) {
            val note = live.choices.single()
            Row(Modifier.fillMaxWidth().height(168.dp), Arrangement.spacedBy(8.dp)) {
                Choice(NOTE_NAMES[note], lit(note), Modifier.weight(1f).fillMaxHeight()) { model.answer(note) }
                Choice("Not ${NOTE_NAMES[note]}", lit(OUTSIDE), Modifier.weight(1f).fillMaxHeight()) { model.answer(OUTSIDE) }
            }
        } else {
            if (live.choices.size < 12) {
                Choice("None of these", lit(OUTSIDE), Modifier.fillMaxWidth().height(64.dp)) { model.answer(OUTSIDE) }
                Spacer(Modifier.height(12.dp))
            }
            Keyboard(live.choices, model::answer, lit = ::lit)
        }
    }
}

@Composable
private fun Choice(text: String, lit: Color?, modifier: Modifier, onClick: () -> Unit) =
    HudButton(text, onClick, modifier, solid = lit != null, accent = lit ?: Hud.cyan, size = Type.name)

/** The time left to answer in a check, draining to the left. */
@Composable
private fun TimeLeft(live: Live) {
    val left = remember(live.question) { Animatable(1f) }
    LaunchedEffect(live.question, live.phase) {
        if (live.phase == Phase.LISTEN) left.animateTo(0f, tween(CHECK_WINDOW_MS.toInt(), easing = LinearEasing))
    }
    Cells({ left.value }, Hud.cyan, Hud.gutter, Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {})
}

@Composable
private fun Status(live: Live) {
    val last = live.last
    val (note, words, color) = when (live.phase) {
        Phase.LOADING -> Triple("", "", Hud.cyan)
        Phase.LONG_WASH -> Triple("", "clearing your ear", Hud.cyan)
        Phase.WASH -> Triple("", "", Hud.cyan)
        Phase.LISTEN -> Triple("?", "", Hud.cyan)
        Phase.PAUSED -> Triple("", "paused", Hud.cyan)
        Phase.NEW_NOTE -> NOTE_NAMES[live.choices.last()].let { Triple(it, "new note", Hud.yellow) }
        Phase.ANSWERED -> when {
            last == null -> Triple("", "", Hud.cyan)
            live.mode == Mode.CHECK -> Triple("", if (last.picked == null) "too slow" else "locked in", Hud.cyan)
            last.right -> Triple(NOTE_NAMES[last.trial.note], "right", Hud.lime)
            else -> Triple(NOTE_NAMES[last.trial.note], "wrong", Hud.red)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DotNote(note, color, Modifier.brackets(color.copy(alpha = 0.6f)).padding(24.dp)
            .clearAndSetSemantics { contentDescription = if (note.isNotEmpty() && note != "?") "It was $note" else "" })
        Text(words, color = if (color == Hud.cyan) Hud.fg else color, fontSize = Type.name, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ResultScreen(result: Result, model: Model) {
    BackHandler(onBack = model::closeResult)
    val play = result.mode == Mode.PLAY
    Page(if (result.newNotes.isEmpty()) Hud.cyan else Hud.lime) {
        Heading(if (play) "Session" else "Check done")
        Text("${result.right} of ${result.answers.size} right", color = Hud.yellow, fontSize = Type.clock,
            lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        if (result.newNotes.isNotEmpty()) Body("New: ${result.newNotes.joinToString { NOTE_NAMES[it] }}", Hud.lime)

        val times = result.answers.filter { it.right }.mapNotNull { it.responseMs }
        val mixups = result.answers.filter { !it.right && it.picked != null }
            .groupingBy { it.trial.note to it.picked!! }.eachCount().entries.sortedByDescending { it.value }.take(4)
        if (play && times.isNotEmpty()) Readout("Average time", seconds(times.average().toLong()))
        if (play && mixups.isNotEmpty()) Card(Hud.magenta) {
            Heading("Misses")
            mixups.forEach { (pair, n) ->
                Readout("${NOTE_NAMES[pair.first]} > ${if (pair.second == OUTSIDE) "none of these" else NOTE_NAMES[pair.second]}", "$n")
            }
        }
        HudButton("Home", model::closeResult, Modifier.fillMaxWidth(), solid = true)
    }
}
