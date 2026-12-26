package dev.bluebell

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * The look, from indigokit's design guide (docs/design): neon on
 * near-black, one monospace family, corners cut at the top right and bottom
 * left, square cells, flat tints. A resting screen is still.
 */

object Hud {
    val black = Color(0xFF050310)
    val gutter = Color(0xFF15102A)    // unlit cells
    val quiet = Color(0xFF5A4A78)     // structure, never text to read
    val muted = Color(0xFF80799F)     // secondary text
    val fg = Color(0xFFA0A8C8)
    val fgBright = Color(0xFFC8D0E8)
    val magenta = Color(0xFFFF2A6D)   // you: what you picked
    val cyan = Color(0xFF05D9E8)      // what you act on
    val cyanMid = Color(0xFF05A9C4)
    val cyanDim = Color(0xFF0D4A5E)
    val yellow = Color(0xFFFCEE0C)    // titles, values, attention
    val lime = Color(0xFFCCFF00)      // right
    val violet = Color(0xFFB967FF)    // progress
    val violetDim = Color(0xFF2A0A3A)
    val red = Color(0xFFFF003C)       // wrong
    val panel = Color(0xF2170620).compositeOver(black)
}

/** The type scale; nothing between. */
object Type {
    val small = 12.sp
    val body = 14.sp
    val name = 16.sp
    val clock = 24.sp
}

val Fira = FontFamily(
    Font(R.font.fira_code_regular, FontWeight.Normal),
    Font(R.font.fira_code_bold, FontWeight.Bold),
)

@Composable
fun HudTheme(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalTextStyle provides TextStyle(fontFamily = Fira, fontSize = Type.body, lineHeight = 20.sp, color = Hud.fg),
    content = content,
)

private val CUT_INSET = 2f - sqrt(2f)

/** A box with its top-right and bottom-left corners cut, [inset] px inside its bounds. */
private fun cutOutline(size: Size, cut: Float, inset: Float = 0f): Path {
    val c = (cut - inset * CUT_INSET).coerceAtLeast(0f)
    val r = size.width - inset
    val b = size.height - inset
    return Path().apply {
        moveTo(inset, inset); lineTo(r - c, inset); lineTo(r, inset + c)
        lineTo(r, b); lineTo(inset + c, b); lineTo(inset, b - c); close()
    }
}

fun Modifier.cutBox(cut: Dp, fill: Color, frame: Color? = null, stroke: Dp = 1.dp): Modifier = drawWithCache {
    val s = stroke.toPx()
    val shape = cutOutline(size, cut.toPx())
    val edge = cutOutline(size, cut.toPx(), s / 2)
    onDrawBehind {
        if (fill.alpha > 0f) drawPath(shape, fill)
        if (frame != null) drawPath(edge, frame, style = Stroke(s, join = StrokeJoin.Miter))
    }
}

/** A panel's plate: a 2 dp frame, cut 24, with the hologram's raster of lines. */
@Composable
fun Plate(frame: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().drawWithCache {
        val s = 2.dp.toPx()
        val shape = cutOutline(size, 24.dp.toPx())
        val edge = cutOutline(size, 24.dp.toPx(), s / 2)
        val raster = lerp(frame, Hud.fgBright, 0.35f).copy(alpha = 0.07f)
        val pitch = 3.dp.roundToPx()
        val line = 1.dp.roundToPx().toFloat()
        onDrawBehind {
            drawPath(shape, Hud.panel)
            clipPath(shape) {
                for (y in 0 until size.height.toInt() step pitch) drawRect(raster, Offset(0f, y.toFloat()), Size(size.width, line))
            }
            drawPath(edge, frame, style = Stroke(s, join = StrokeJoin.Miter))
        }
    }.padding(horizontal = 16.dp, vertical = 20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content,
)

/** A card in a panel: its stripe runs down the left and along the bottom cut. */
@Composable
fun Card(stripe: Color, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().drawWithCache {
        val c = 12.dp.toPx()
        val h = 1.dp.toPx()
        val inner = c - h * CUT_INSET
        val shape = cutOutline(size, c)
        val edge = Path().apply {
            moveTo(h, 0f); lineTo(h, size.height - h - inner); lineTo(h + inner, size.height - h)
        }
        onDrawBehind {
            drawPath(shape, Hud.black.copy(alpha = 0.6f))
            drawPath(edge, stripe, style = Stroke(2 * h, join = StrokeJoin.Miter))
        }
    }.padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)

/** `// NAME words` */
@Composable
fun Heading(name: String, words: String = "", color: Color = Hud.yellow) = Text(
    buildAnnotatedString {
        withStyle(SpanStyle(Hud.cyan, fontWeight = FontWeight.Bold)) { append("// ") }
        withStyle(SpanStyle(color, fontWeight = FontWeight.Bold)) { append(name.uppercase()) }
        if (words.isNotEmpty()) withStyle(SpanStyle(Hud.muted)) { append(" $words") }
    },
    fontSize = Type.name, lineHeight = 24.sp,
)

@Composable
fun Readout(key: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    Text(key.uppercase(), Modifier.weight(1f), color = Hud.cyanMid, letterSpacing = 1.sp)
    Text(value, color = Hud.yellow, fontWeight = FontWeight.Bold)
}

/** Solid for a screen's main action, an outline for the others. 48 dp, for touch. */
@Composable
fun HudButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
    accent: Color = Hud.cyan,
    size: TextUnit = Type.body,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = when {
        solid -> if (pressed) lerp(accent, Hud.black, 0.25f) else accent
        else -> accent.copy(alpha = if (pressed) 0.25f else 0f)
    }
    Box(
        modifier.heightIn(min = 48.dp).cutBox(8.dp, fill, if (solid) null else if (enabled) accent.copy(alpha = 0.8f) else Hud.cyanDim)
            .clickable(source, null, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label.uppercase(), color = if (solid) Hud.black else if (enabled) accent else Hud.quiet, fontSize = size,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    }
}

/** A row of square cells on whole pixels, lit from the left. With [count], that many cells fill the width. */
@Composable
fun Cells(fraction: () -> Float, on: Color, off: Color, modifier: Modifier, count: Int? = null) = Canvas(modifier) {
    val gap = 2.dp.roundToPx()
    val width = if (count == null) 4.dp.roundToPx() else ((size.width + gap) / count).toInt() - gap
    val n = count ?: ((size.width + gap) / (width + gap)).toInt()
    val lit = (fraction() * n).roundToInt()
    repeat(n) { i ->
        drawRect(if (i < lit) on else off, Offset((i * (width + gap)).toFloat(), 0f), Size(width.toFloat(), size.height))
    }
}

/** 5 x 7 dot letters. */
private val DOTS = mapOf(
    'A' to "01110 10001 10001 11111 10001 10001 10001",
    'B' to "11110 10001 10001 11110 10001 10001 11110",
    'C' to "01111 10000 10000 10000 10000 10000 01111",
    'D' to "11110 10001 10001 10001 10001 10001 11110",
    'E' to "11111 10000 10000 11110 10000 10000 11111",
    'F' to "11111 10000 10000 11110 10000 10000 10000",
    'G' to "01111 10000 10000 10011 10001 10001 01111",
    '#' to "01010 01010 11111 01010 11111 01010 01010",
    '?' to "01110 10001 00001 00110 00100 00000 00100",
)

/** A note's name in square lights: 8 dp squares, 10 apart. Always two letters wide, so nothing jumps. */
@Composable
fun DotNote(text: String, color: Color, modifier: Modifier = Modifier) = Canvas(modifier.size(108.dp, 68.dp)) {
    val dot = 8.dp.roundToPx().toFloat()
    val pitch = 10.dp.roundToPx()
    for (letter in 0..1) {
        val rows = text.getOrNull(letter)?.let { DOTS.getValue(it) }?.split(' ')
        for (y in 0..6) for (x in 0..4) {
            val lit = rows != null && rows[y][x] == '1'
            drawRect(if (lit) color else color.copy(alpha = 0.1f),
                Offset(((letter * 6 + x) * pitch).toFloat(), (y * pitch).toFloat()), Size(dot, dot))
        }
    }
}

/** Four corners round a group. */
fun Modifier.brackets(color: Color): Modifier = drawWithCache {
    val a = 12.dp.toPx()
    val s = 2.dp.toPx()
    val h = s / 2
    val r = size.width - h
    val b = size.height - h
    val path = Path().apply {
        moveTo(h, a); lineTo(h, h); lineTo(a, h)
        moveTo(r - a, h); lineTo(r, h); lineTo(r, a)
        moveTo(r, b - a); lineTo(r, b); lineTo(r - a, b)
        moveTo(a, b); lineTo(h, b); lineTo(h, b - a)
    }
    onDrawBehind { drawPath(path, color, style = Stroke(s, join = StrokeJoin.Miter)) }
}

/** A screen opening with the panel spawn (220 ms); a plain fade before Android 13. */
@Composable
fun Spawn(content: @Composable () -> Unit) {
    val appear = remember { Animatable(0f) }
    val lock = remember { if (Build.VERSION.SDK_INT >= 33) ScanLock.create() else null }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(SPAWN_MS, easing = LinearEasing)) }
    Box(Modifier.graphicsLayer {
        val a = appear.value
        val effect = if (Build.VERSION.SDK_INT >= 33 && a < 0.999f && size.width > 0f) lock?.effect(size, density, a) else null
        renderEffect = effect
        alpha = if (effect != null || a >= 0.999f) 1f else a
    }) { content() }
}
