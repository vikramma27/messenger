package app.relay.games

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui

/** What somebody has to know who plays Shades for the first time: three pictures, each with one sentence or two. */
internal val shadesFirst = listOf(
    "Play a card with the same colour, the same number or the same sign.",
    "Nothing fits? A card comes by itself. If it fits, touch it within five seconds, or keep it.",
    "Down to two cards? Touch Last card! before you play. The first with an empty hand wins.",
)

private fun number(colour: String, n: Int) = PlayCard(-1, colour, "num", n)

/**
 * The first game explains itself: a small paper over the piles, never over the hand. Nobody has to read it: a card can be played while it lies
 * there, and that puts it away for good, as "Skip" does.
 */
@Composable
internal fun ShadesFirst(wide: Float, high: Float, done: () -> Unit) {
    val c = Ui.c
    val still = Ui.still
    var at by remember { mutableIntStateOf(0) }
    Box(Modifier.size(wide.dp, high.dp).padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = (high - 16f).dp).clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).testTag("first game").verticalScroll(rememberScrollState()).padding(12.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            AnimatedContent(at, transitionSpec = { fadeIn(tween(if (still) 0 else 180)) togetherWith fadeOut(tween(if (still) 0 else 120)) }, label = "first game") { i ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Picture(i)
                    Say(shadesFirst[i], Type.body, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, c.text)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (at < shadesFirst.lastIndex) {
                    Button("Skip", Modifier.weight(1f), kind = Btn.TEXT, small = true, onClick = done)
                    Button("Next", Modifier.weight(1f), small = true) { at++ }
                } else Button("Play", Modifier.weight(1f), small = true, onClick = done)
            }
        }
    }
}

@Composable
private fun Picture(i: Int) = Box(Modifier.size(104.dp, 84.dp).clip(Shape.m).background(Ui.c.cards.table).clearAndSetSemantics { }) {
    when (i) {
        0 -> { // two that fit by their colour, one by its number
            CardFace(number("kaavi", 7), 46.dp, Modifier.offset(6.dp, 8.dp).rotate(-9f))
            CardFace(number("kaavi", 2), 46.dp, Modifier.offset(29.dp, 6.dp))
            CardFace(number("neelam", 2), 46.dp, Modifier.offset(52.dp, 8.dp).rotate(9f))
        }
        1 -> {
            CardBack(46.dp, Modifier.offset(10.dp, 8.dp))
            CardFace(number("pachai", 5), 46.dp, Modifier.offset(46.dp, 8.dp).rotate(7f))
        }
        else -> {
            CardFace(PlayCard(-1, "", "any", 0), 46.dp, Modifier.offset(14.dp, 8.dp).rotate(-6f))
            CardFace(number("manjal", 1), 46.dp, Modifier.offset(44.dp, 8.dp).rotate(6f))
        }
    }
}
