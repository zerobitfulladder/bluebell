package dev.bluebell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val WHITE = listOf(0, 2, 4, 5, 7, 9, 11)
/** Each black key and the number of white keys to its left. */
private val BLACK = listOf(1 to 1, 3 to 2, 6 to 4, 8 to 5, 10 to 6)

/**
 * One octave of piano keys. Notes outside [active] are dark and can't be pressed.
 * [lit] gives a key a solid colour; [level], from 0 to 1, stacks cells on it.
 */
@Composable
fun Keyboard(
    active: Collection<Int>,
    onKey: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
    height: Dp = 232.dp,
    lit: (Int) -> Color? = { null },
    level: ((Int) -> Double)? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        val w = maxWidth / 7
        val blackWidth = w * 0.76f
        WHITE.forEachIndexed { i, note ->
            Key(note, note in active, black = false, onKey, lit(note), level?.invoke(note),
                Modifier.offset(x = w * i).size(w, height).padding(horizontal = 2.dp))
        }
        BLACK.forEach { (note, left) ->
            Key(note, note in active, black = true, onKey, lit(note), level?.invoke(note),
                Modifier.offset(x = w * left - blackWidth / 2).size(blackWidth, height * 0.6f))
        }
    }
}

@Composable
private fun Key(note: Int, active: Boolean, black: Boolean, onKey: ((Int) -> Unit)?, lit: Color?, level: Double?, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = lit ?: when {
        pressed -> Hud.cyan.copy(alpha = 0.4f).compositeOver(Hud.black)
        black || !active -> Hud.black
        else -> Hud.cyan.copy(alpha = 0.25f).compositeOver(Hud.black)
    }
    val frame = lit ?: if (active) Hud.cyan else Hud.cyanDim
    Box(
        modifier
            // A black key keeps a dark margin, so it stands clear of the white ones behind it.
            .then(if (black) Modifier.cutBox(12.dp, Hud.black).padding(start = 2.dp, end = 2.dp, bottom = 2.dp) else Modifier)
            .cutBox(8.dp, fill, frame, if (active) 2.dp else 1.dp)
            .then(
                if (onKey != null) Modifier.clickable(source, null, enabled = active, role = Role.Button) { onKey(note) }
                else Modifier
            )
            .semantics {
                contentDescription = NOTE_NAMES[note]
                if (active && level != null) stateDescription = "${(level * 100).roundToInt()}% solid"
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (active) Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        if (level != null) LevelStack(level)
        Text(
            NOTE_NAMES[note],
            color = if (lit != null) Hud.black else Hud.cyan,
            fontSize = Type.name,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        }
    }
}

private const val LEVELS = 6

/** Lit from the bottom up; full once the note is firm. */
@Composable
private fun LevelStack(level: Double) = Canvas(Modifier.size(20.dp, 34.dp)) {
    val gap = 2.dp.roundToPx()
    val h = ((size.height + gap) / LEVELS).toInt() - gap
    val lit = (level / FIRM * LEVELS).toInt()
    repeat(LEVELS) { i ->
        drawRect(if (i < lit) Hud.violet else Hud.violetDim, Offset(0f, size.height - (i + 1) * (h + gap) + gap), Size(size.width, h.toFloat()))
    }
}
