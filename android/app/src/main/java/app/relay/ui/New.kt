package app.relay.ui

import app.relay.core.showsAny
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** What an update brought. It shows itself once to whoever had the app before, and stays in the settings under "About". */
internal object News {
    /** The version these things came with. A later small version without news of its own leaves it as it is. */
    const val NOW = "2.1.0"
    /** What stands below these came with the version before, for whoever left that one out. */
    const val BEFORE = "2.0.0"

    /** Not for somebody who has just installed the app: to them everything is new. */
    fun due(c: Context, s: Settings) = s.newsSeen != NOW && c.packageManager.getPackageInfo(c.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }

    enum class Scene { WALK, CLOUD, WORDS, LOUD, LOCK, NEEDLE, START, SLIDE, SPARK, FACES, LETTERS, BOOK, WEB, CALL, DAWN }

    /** [use]: what one gets from it, not how it is made. [go]: where it is; without it there is nothing to open. */
    class Thing(val title: String, val use: String, val scene: Scene, val button: String = "", val go: ((Nav) -> Unit)? = null)

    /** How many of [things] are of [NOW]. */
    const val FRESH = 3

    val things = listOf(
        Thing("The atlas of history, much larger", "An earth that turns in the night, with more than fifteen thousand places to touch. Let time run, follow one of fourteen journeys from halt to halt, see what happened near your town, and play five questions. What you have not read yet comes first.", Scene.WEB, "Open the atlas") { it.go(Page.Atlas()) },
        Thing("Reminders that report back", "When you remind or wake somebody, you hear whether they opened it, wiped it away, answered or left it lying. One touch lets it ring once more.", Scene.CALL, "Open your chats") { it.home() },
        Thing("Search in the settings", "Write what you are looking for in your own words, such as blue ticks, fingerprint or ringtone. The search above your chats finds these too, and the games and worlds.", Scene.LETTERS, "Open the settings") { it.go(Page.Settings("")) },
        Thing("Shapes of sound", "Hold a voice message or a song and see it as rings, hills, sparks, cloth, bells or a knot. The microphone can show the room as well. A finger stirs the picture, and up to thirty seconds become a video.", Scene.LOUD, "Look at it") { it.go(Page.Shapes()) },
        Thing("Countdowns", "A cord with a knot for each day until a birthday, a trip or an exam. Tie in words, a picture, your voice or a question. On its day a knot is drawn open. In a chat: Attach, then Countdown.", Scene.SPARK, "Open your chats") { it.home() },
        Thing("A small garden under glass", "Plants, grazers and hunters that live by themselves, have young and change over generations. Let it rain, bring warmth or wind, follow one animal through its life, and send the garden to somebody who then grows the same.", Scene.DAWN, "Open the garden") { it.go(Page.Garden()) },
        Thing("People, doodles and moving emoji", "More than two hundred new stickers: people who say what you say every day in Tamil, Tanglish, Hindi and English, doodles, and emoji that move. In the shelf, More packs brings hundreds more from our website. Search in any of these languages.", Scene.FACES, "Open your chats") { it.home() },
        Thing("Gravity", "Pull back as with a bow and let a planet go: dots show its way before you throw. Skies to begin with, fourteen tasks, and a sky can be sent into a chat, where the other one plays on.", Scene.DAWN, "Open it") { it.go(Page.Gravity()) },
        Thing("Room beyond Blomp", "When Blomp is full, new photos and files go on in your Google Drive, encrypted, if you keep the chats there too. The page says how much lies where. The last gigabyte stays free for your mail.", Scene.CLOUD, "Open the backup") { it.go(Page.Backup) },
        Thing("Who sees that you are online", "Your contacts or nobody, and for single people always or never. Also on the page of a person. From whom you hide it, you do not see theirs.", Scene.LOCK, "Choose") { it.go(Page.Settings("privacy")) },
        Thing("Messages in time", "Some phones stop apps by rules of their own. The app says which switches to set on yours, and opens their pages.", Scene.LOUD, "Look at it") { it.go(Page.Settings("delivery")) },
        Thing("Greetings with the sun", "Good morning at sunrise and good night at sunset, for a city you choose or for where you are. Worked out on your phone.", Scene.DAWN, "Open your chats") { it.home() },
        Thing("Thank-yous that add up", "Each patch the two of you sew on lets one cloth grow, from a ribbon to a sail. One number for both, and nobody is ahead.", Scene.NEEDLE, "Open your chats") { it.home() },
        Thing("Speak, and one queue for two", "Speak to the assistant in English, Tamil or Tanglish, and read voice messages, on this phone alone. Mistakes happen, many more in Tamil. The listening room now has a queue that both of you change, and signs that fly over the song.", Scene.LOUD, "Open your chats") { it.home() },
        Thing("Between you two", "In a chat of two: good morning and good night by themselves, “I could use some support” without a word, a thank-you sewn on as a patch, and a good time to call. Hold a message to say that you answer later.", Scene.NEEDLE, "Open your chats") { it.home() },
        Thing("Hear the same music together", "A listening room for two: one chooses a sound file, the other comes in, and both hear the same moment. Either of you can stop it or go on. It also plays beside your call.", Scene.LOUD, "Open your chats") { it.home() },
        Thing("Captions in calls", "In a call between two, read what the other person says, in Tamil or English, understood on your phone alone. They see that captions are on. Expect mistakes, more of them in Tamil.", Scene.CALL),
        Thing("A silent SOS", "Choose up to five people. A tile, a widget, or the volume key held for three seconds sends them your words and your place without a sound. It does not replace 112, and it needs a network.", Scene.LOCK, "Set it up") { it.go(Page.Sos()) },
        Thing("A status for one person", "Choose “One person” when you post. Only they get it, and they see that it is only for them. Nobody else learns of it.", Scene.FACES),
        Thing("Then and now", "Your old profile pictures stay on your phone from now on. Pull the bead, and the new one is woven into the old one, thread by thread. You decide who may keep yours.", Scene.BOOK, "Look at yours") { it.go(Page.Then()) },
        Thing("Word chain", "One word each, whenever there is time. Every word begins with the last letter of the one before, in English or in any language, also Tamil.", Scene.LETTERS, "Open your chats") { it.home() },
        Thing("Less noise in voice messages", "A switch beside the recording. This phone filters the noise before the message is written down. Not every phone has such a filter.", Scene.SLIDE, "See the setting") { it.go(Page.Settings("look")) },
        Thing("The app renews itself", "It looks for a new version, fetches it over Wi-Fi and installs it while you do not use it. Each of these can be switched off. Your chats stay.", Scene.START, "See the setting") { it.go(Page.Settings("update")) },
        Thing("Wake somebody up", "Ask in a chat whether you may wake the other person: with bells, your words or your voice. After their yes it rings on their phone by itself, and you see when they are awake. In Note to self it wakes you.", Scene.DAWN, "Open your chats") { it.home() },
        Thing("On another call", "While you speak on the phone or in another app, your contacts can see it, and know why you do not answer. Never with whom, and never in which app.", Scene.CALL, "See the setting") { it.go(Page.Settings("privacy")) },
        Thing("Your lists become a journal", "Add photos, videos and words to a thing of a list, for the day it happened. Everybody in the chat has them, by day, and they stay.", Scene.BOOK, "Open your lists") { it.go(Page.Lists) },
        Thing("Links in lists open", "The address of a video, a picture or a page in a list, a note or a reminder opens with a touch. The rest of the row still ticks it off.", Scene.WEB, "Open your lists") { it.go(Page.Lists) },
        Thing("Your walk", "Steps, distance, calories and time on foot, by day, week, month and year, and cards of it to share. Nobody but you sees them.", Scene.WALK, "Look at it") { it.go(Page.Walk) },
        Thing("Words that are yours", "Up to three answers stand above the text field, the way you write, for this person and this time of day. Learned only on your phone.", Scene.WORDS, "See what is learned") { it.go(Page.Learned) },
        Thing("Each loudness by itself", "Messages quiet, calls loud, games without a sound: set each one as you like it.", Scene.LOUD, "Set the volume") { it.go(Page.Settings("volume")) },
        Thing("40 GB free for your copy", "Your chats, photos and files can lie at Blomp, encrypted, in a free account of your own. The app makes the password and goes on by itself.", Scene.CLOUD, "Open the backup") { it.go(Page.Backup) },
        Thing("A lock for the assistant", "What you talk about with it opens only with your finger, your face or your code.", Scene.LOCK, "Turn it on") { it.go(Page.Settings("assistant")) },
        Thing("Games begin together", "In a call the game waits until both of you are at the table. Then it counts down, 3, 2, 1, on both phones.", Scene.START, "See the games") { it.home(); it.tab = Spot.PLAY },
        Thing("Stickers, ready to send", "Two hundred of our own that move, with words in Tamil, Hindi and English. Open the smiley beside the text field, then the stickers.", Scene.FACES),
        Thing("Hushword: one after the other", "You see the other one's letters while they are typed, and every game mixes words of four, five and six letters.", Scene.LETTERS, "Play a round") { it.home(); it.tab = Spot.PLAY },
        Thing("Needle and thread", "The new key that sends. Each word you write lights a stitch; hold it to send later.", Scene.NEEDLE),
        Thing("Voice messages: slide to cancel", "Keep your finger on the microphone and slide left. When it says “Let go to cancel”, nothing is sent.", Scene.SLIDE),
        Thing("No reaction is missed", "Somebody reacted while your phone was locked? You see it move when you open the chat.", Scene.SPARK),
    )
}

/** Goes to the news once, when the list of chats is in front and nothing else wants the person. */
@Composable
internal fun NewsOnce(nav: Nav, quiet: Boolean) {
    val a = LocalActs.current
    val c = LocalContext.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val busy by a.graph.calls.busy.collectAsStateWithLifecycle()
    val due = remember(s.newsSeen) { News.due(c, s) }
    OffersCalls(nav, quiet && !due)
    val front = nav.stack.size == 1
    LaunchedEffect(due, front, quiet, busy) { if (due && front && quiet && !busy) { delay(1_200); if (!a.graph.mayInvite()) nav.go(Page.New) } } // the question about the walk comes first; on the way back from it this looks again
}

@Composable
internal fun NewPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { a.engine.save { it.copy(newsSeen = News.NOW) } }
    Hall("What is new", R.drawable.ic_auto_stories, Ui.dye, { nav.back() }, note = "Version ${News.NOW}") {
        val dyes = Ui.c.dyes; val ink = Ui.dye.solid; val ground = Ui.c.bg
        val things = remember { News.things.filter { it.scene != News.Scene.WALK || a.graph.strides.there } } // a phone that cannot count says nothing of it
        LazyColumn(Modifier.weight(1f).drawBehind { val x = 22.dp.toPx(); thread(Offset(x, 0f), Offset(x, size.height), ink, 3.dp.toPx()) }, contentPadding = PaddingValues(top = HEM_ROOM, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(things, { _, x -> x.title }) { i, x ->
                val dye = dyes[i % dyes.size]
                if (i == News.FRESH) Say("From version ${News.BEFORE}", Type.title, Modifier.oneColumn().padding(start = 44.dp, end = 16.dp, top = 12.dp, bottom = 16.dp).semantics { heading() })
                Column(Modifier.oneColumn().drawBehind { knot(Offset(22.dp.toPx(), 28.dp.toPx()), dye.solid, ground) }.padding(start = 44.dp, end = 16.dp).clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l)) {
                    Moving(x.scene, dye)
                    Say(x.title, Type.titleSmall, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).semantics { heading() })
                    Say(x.use, Type.bodySmall, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (x.go == null) 16.dp else 8.dp), Ui.c.text2)
                    if (x.scene == News.Scene.CALL && s.showsAny && !s.inCall) Button("Turn it on", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Btn.TONAL, small = true) { a.run { graph.showCalls(); say(CALLS_ON) } }
                    else x.go?.let { go -> Button(x.button, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Btn.TONAL, small = true) { go(nav) } }
                }
            }
            item("end") { Button("Start", Modifier.oneColumn().padding(start = 44.dp, end = 16.dp)) { nav.back() } }
        }
    }
}

/** A small scene that plays once, when it comes into sight; for whoever wants no movement it stands there finished. */
@Composable
private fun Moving(what: News.Scene, dye: Dye) {
    val still = Ui.still
    var played by rememberSaveable { mutableStateOf(false) }
    val t = remember { Animatable(if (still || played) 1f else 0f) }
    LaunchedEffect(Unit) { if (t.value < 1f) { delay(180); t.animateTo(1f, tween(1_700, easing = LinearEasing)) }; played = true }
    Canvas(Modifier.fillMaxWidth().height(104.dp).background(dye.cloth).clearAndSetSemantics { }) { scene(what, t.value, dye.onCloth, dye.cloth) }
}

private fun part(t: Float, from: Float, to: Float): Float { val x = ((t - from) / (to - from)).coerceIn(0f, 1f); return 1f - (1f - x) * (1f - x) * (1f - x) }

internal fun DrawScope.scene(what: News.Scene, t: Float, ink: Color, ground: Color) {
    val w = size.width; val h = size.height; val thin = 2.4.dp.toPx(); val pale = ink.copy(alpha = 0.35f)
    when (what) {
        // Steps along a thread, and behind them the day stands up, hour by hour.
        News.Scene.WALK -> {
            val foot = h * 0.86f; val a = w * 0.12f; val b = w * 0.88f; val k = part(t, 0f, 0.95f); val day = floatArrayOf(0.12f, 0.3f, 0.5f, 0.24f, 0.18f, 0.4f, 0.3f, 0.66f, 0.95f, 0.5f, 0.2f)
            drawLine(pale, Offset(a, foot), Offset(b, foot), thin, StrokeCap.Round); drawLine(ink, Offset(a, foot), Offset(a + (b - a) * k, foot), thin, StrokeCap.Round)
            day.forEachIndexed { i, high -> val at = (i + 0.5f) / day.size; val up = part(k, at, at + 0.22f); if (up > 0f) drawLine(ink, Offset(a + (b - a) * at, foot - 7.dp.toPx()), Offset(a + (b - a) * at, foot - 7.dp.toPx() - h * 0.62f * high * up), 9.dp.toPx(), StrokeCap.Round) }
            knot(Offset(a + (b - a) * k, foot), ink, ground, 6.dp.toPx())
        }
        // Three pictures hang themselves on the thread, one day after the other; the last one gets its knot.
        News.Scene.BOOK -> {
            val y = h * 0.22f; val k = part(t, 0f, 0.5f); drawLine(ink, Offset(w * 0.1f, y), Offset(w * (0.1f + 0.8f * k), y), thin, StrokeCap.Round)
            for (i in 0..2) {
                val on = part(t, 0.2f + i * 0.2f, 0.55f + i * 0.2f); if (on <= 0f) continue
                val x = w * (0.26f + 0.24f * i); val s = 25.dp.toPx(); val top = y + 9.dp.toPx() - (1f - on) * 12.dp.toPx()
                drawRoundRect(ink.copy(alpha = on), Offset(x - s, top), Size(2 * s, 1.7f * s), CornerRadius(5.dp.toPx()), style = Stroke(thin))
                drawPath(Path().apply { moveTo(x - s * 0.7f, top + s * 1.4f); lineTo(x - s * 0.15f, top + s * 0.7f); lineTo(x + s * 0.2f, top + s * 1.1f); lineTo(x + s * 0.4f, top + s * 0.9f); lineTo(x + s * 0.72f, top + s * 1.4f) }, ink.copy(alpha = on), style = Stroke(thin))
                knot(Offset(x, y), ink, ground, 5.dp.toPx())
            }
        }
        // Two cords wind round each other, and what is said runs along them.
        // The sun comes up behind the hem of the land, its rays stitch by stitch.
        News.Scene.DAWN -> {
            val up = part(t, 0f, 0.7f); val edge = h * 0.74f; val r = h * 0.2f; val sun = Offset(w / 2, edge + r * 1.3f - (h * 0.52f) * up)
            for (i in 0 until 14) { val a = (Math.PI * 2 * i / 14).toFloat(); val k = part(t, 0.45f + i * 0.02f, 0.75f + i * 0.02f); val d = Offset(kotlin.math.cos(a), kotlin.math.sin(a)); if (k > 0f) drawLine(ink, sun + d * (r * 1.3f), sun + d * (r * (1.3f + 0.5f * k)), thin, StrokeCap.Round) }
            drawCircle(ink, r, sun); drawCircle(ground, r * 0.62f, sun, style = Stroke(thin * 0.6f))
            drawRect(ground, Offset(0f, edge), Size(w, h - edge)); drawLine(pale, Offset(w * 0.12f, edge), Offset(w * 0.88f, edge), thin, StrokeCap.Round)
        }
        News.Scene.CALL -> cords(w * 0.1f, w * 0.9f, h * 0.5f, 13.dp.toPx(), 4f, 5.dp.toPx(), ink, ink.copy(alpha = 0.5f).compositeOver(ground), ground, if (t >= 1f) -1f else t * 1_700f, t * 1.8f)
        // An address is underlined as if by hand, and goes out to where it leads.
        News.Scene.WEB -> {
            val y = h * 0.5f; val a = w * 0.2f; val b = w * 0.62f; val k = part(t, 0f, 0.5f); val out = part(t, 0.45f, 0.95f)
            for (i in 0..5) drawLine(pale, Offset(a + (b - a) * (i + 0.1f) / 6, y - 9.dp.toPx()), Offset(a + (b - a) * (i + 0.72f) / 6, y - 9.dp.toPx()), 5.dp.toPx(), StrokeCap.Round)
            drawLine(ink, Offset(a, y + 5.dp.toPx()), Offset(a + (b - a) * k, y + 5.dp.toPx()), thin, StrokeCap.Round)
            if (out > 0f) { val m = Offset(w * 0.66f, y + 6.dp.toPx()); val e = m + Offset(26.dp.toPx() * out, -26.dp.toPx() * out); val p = 11.dp.toPx() * out; drawLine(ink, m, e, thin, StrokeCap.Round); drawLine(ink, e, e - Offset(p, 0f), thin, StrokeCap.Round); drawLine(ink, e, e + Offset(0f, p), thin, StrokeCap.Round) }
        }
        // The thread runs up to the cloud, and what hangs on it is drawn in.
        News.Scene.CLOUD -> {
            val m = Offset(w * 0.68f, h * 0.44f); val r = 17.dp.toPx(); val a = Offset(w * 0.16f, h * 0.78f); val b = Offset(m.x - r * 1.9f, m.y + r * 0.6f); val k = part(t, 0f, 0.4f)
            drawPath(Path().apply { moveTo(m.x - r * 1.5f, m.y + r); lineTo(m.x + r * 1.5f, m.y + r); cubicTo(m.x + r * 2.7f, m.y + r, m.x + r * 2.6f, m.y - r * 0.6f, m.x + r * 1.45f, m.y - r * 0.5f); cubicTo(m.x + r * 1.1f, m.y - r * 1.9f, m.x - r * 0.9f, m.y - r * 1.8f, m.x - r, m.y - r * 0.45f); cubicTo(m.x - r * 2.5f, m.y - r * 0.6f, m.x - r * 2.6f, m.y + r, m.x - r * 1.5f, m.y + r); close() }, ink, style = Stroke(thin, cap = StrokeCap.Round))
            drawLine(pale, a, a + (b - a) * k, thin, StrokeCap.Round); knot(a, ink, ground, 7.dp.toPx())
            for (i in 0..2) { val on = part(t, 0.34f + i * 0.16f, 0.66f + i * 0.16f); if (on > 0f && on < 1f) knot(a + (b - a) * on, ink, ground, 5.dp.toPx()); if (on >= 1f) knot(Offset(m.x + (i - 1) * r, m.y + r * 0.2f), ink, ground, 4.dp.toPx()) }
        }
        // Three answers come up, one after the other; the middle one is taken.
        News.Scene.WORDS -> for (i in 0..2) {
            val k = part(t, i * 0.16f, i * 0.16f + 0.4f); val wide = w * 0.24f; val high = 30.dp.toPx()
            val at = Offset(w * (0.09f + i * 0.29f), h / 2 - high / 2 + (1f - k) * h * 0.7f)
            val taken = if (i == 1) part(t, 0.72f, 0.95f) else 0f
            if (taken > 0f) drawRoundRect(ink.copy(alpha = taken), at, Size(wide, high), CornerRadius(high / 2))
            drawRoundRect(ink.copy(alpha = k), at, Size(wide, high), CornerRadius(high / 2), Stroke(thin))
            drawLine(if (taken > 0.5f) ground else ink.copy(alpha = k), Offset(at.x + wide * 0.26f, h / 2 + at.y - (h - high) / 2), Offset(at.x + wide * 0.74f, h / 2 + at.y - (h - high) / 2), thin, StrokeCap.Round)
        }
        // Three threads, and on each the knot finds its own place.
        News.Scene.LOUD -> listOf(0.82f, 0.38f, 0.6f).forEachIndexed { i, to ->
            val y = h * (0.26f + i * 0.24f); val a = w * 0.14f; val b = w * 0.86f; val x = a + (b - a) * to * part(t, i * 0.14f, i * 0.14f + 0.6f)
            drawLine(pale, Offset(a, y), Offset(b, y), thin, StrokeCap.Round); drawLine(ink, Offset(a, y), Offset(x, y), thin * 1.5f, StrokeCap.Round)
            knot(Offset(x, y), ink, ground, 6.dp.toPx())
        }
        // The lines of a finger draw themselves, and the ring around them closes.
        News.Scene.LOCK -> {
            val m = Offset(w / 2, h / 2 + 4.dp.toPx())
            for (i in 0..3) { val r = (6 + i * 7).dp.toPx(); val k = part(t, i * 0.1f, 0.4f + i * 0.1f); drawArc(ink, 180f - i * 12f, (180f + i * 24f) * k, false, Offset(m.x - r, m.y - r), Size(2 * r, 2 * r), style = Stroke(thin, cap = StrokeCap.Round)) }
            val r = 42.dp.toPx(); drawArc(ink, -90f, 360f * part(t, 0.55f, 1f), false, Offset(w / 2 - r, h / 2 - r), Size(2 * r, 2 * r), style = Stroke(thin, cap = StrokeCap.Round))
        }
        // The needle goes through, and its thread is pulled straight.
        News.Scene.NEEDLE -> {
            val k = part(t, 0f, 0.9f); val tip = w * (0.1f + 0.76f * k); val long = 44.dp.toPx(); val eye = tip - long * 0.86f; val y = h / 2; val slack = h * 0.22f * (1f - k) + 2.dp.toPx()
            drawPath(Path().apply { moveTo(0f, y); cubicTo(eye * 0.3f, y - slack * 1.6f, eye * 0.65f, y + slack * 1.6f, eye, y) }, ink.copy(alpha = 0.7f), style = Stroke(thin, cap = StrokeCap.Round))
            drawPath(Path().apply { moveTo(tip, y); quadraticTo(tip - long * 0.45f, y - 4.dp.toPx(), tip - long * 0.9f, y - 4.dp.toPx()); quadraticTo(tip - long, y, tip - long * 0.9f, y + 4.dp.toPx()); quadraticTo(tip - long * 0.45f, y + 4.dp.toPx(), tip, y); close() }, ink)
            drawLine(ground, Offset(eye - 3.dp.toPx(), y), Offset(eye + 3.dp.toPx(), y), 2.dp.toPx(), StrokeCap.Round)
        }
        // Two come to the table; three knots light up, and the ring opens.
        News.Scene.START -> {
            val near = part(t, 0f, 0.35f); val r = 13.dp.toPx(); val go = part(t, 0.8f, 1f)
            for (s in listOf(-1f, 1f)) drawCircle(ink, r, Offset(w / 2 + s * (w * 0.5f - (w * 0.18f) * near), h / 2), style = Stroke(thin * 1.4f))
            for (i in 0..2) knot(Offset(w / 2 + (i - 1) * 22.dp.toPx(), h / 2), if (t > 0.38f + i * 0.14f) ink else pale, ground, 6.dp.toPx(), open = t <= 0.38f + i * 0.14f)
            if (go > 0f) drawCircle(ink.copy(alpha = 1f - 0.6f * go), 40.dp.toPx() * (0.8f + 0.2f * go), Offset(w / 2, h / 2), style = Stroke(thin))
        }
        // A voice is taken back, from the right to the left.
        News.Scene.SLIDE -> {
            val cut = 0.9f - 0.62f * part(t, 0.3f, 0.9f); val n = 26
            for (i in 0 until n) { val x = w * (0.1f + 0.8f * i / (n - 1)); val high = h * (0.08f + 0.2f * kotlin.math.abs(sin(i * 1.7f) * cos(i * 0.6f))); val on = x < w * cut; drawLine(if (on) ink else pale.copy(alpha = 0.22f), Offset(x, h / 2 - high), Offset(x, h / 2 + high), thin, StrokeCap.Round) }
            knot(Offset(w * cut, h / 2), ink, ground, 8.dp.toPx(), open = true)
        }
        // Three faces come up, one after the other, and the middle one laughs.
        News.Scene.FACES -> for (i in 0..2) {
            val k = part(t, i * 0.18f, i * 0.18f + 0.4f); val r = (if (i == 1) 27 else 21).dp.toPx() * k; val m = Offset(w * (0.24f + i * 0.26f), h / 2 + (1f - k) * h * 0.4f); val glad = if (i == 1) part(t, 0.7f, 1f) else 0f
            if (r <= 0f) continue
            drawCircle(ink, r, m, style = Stroke(thin * 1.3f))
            for (s in listOf(-1f, 1f)) drawCircle(ink, r * 0.1f, m + Offset(s * r * 0.36f, -r * 0.2f))
            val mouth = Offset(m.x - r * 0.48f, m.y - r * 0.32f); val wide = Size(r * 0.96f, r * 0.96f)
            drawArc(ink, 20f, 140f, false, mouth, wide, style = Stroke(thin, cap = StrokeCap.Round))
            if (glad > 0f) drawArc(ink.copy(alpha = glad), 20f, 140f, true, mouth, wide)
        }
        // Letters fall into their squares, and the word is found.
        News.Scene.LETTERS -> {
            val side = 34.dp.toPx(); val gap = 7.dp.toPx(); val x0 = w / 2 - 2.5f * side - 2 * gap
            for (i in 0..4) {
                val k = part(t, i * 0.1f, i * 0.1f + 0.3f); val won = part(t, 0.62f + i * 0.06f, 0.76f + i * 0.06f); val at = Offset(x0 + i * (side + gap), h / 2 - side / 2); val round = CornerRadius(7.dp.toPx())
                drawRoundRect(pale, at, Size(side, side), round, Stroke(thin))
                if (won > 0f) drawRoundRect(ink.copy(alpha = won), at, Size(side, side), round)
                if (k > 0f) knot(Offset(at.x + side / 2, h / 2 - (1f - k) * h * 0.4f), if (won > 0.5f) ground else ink, if (won > 0.5f) ink else ground, 6.dp.toPx())
            }
        }
        // It waited as a knot, and now it opens.
        News.Scene.SPARK -> {
            val k = part(t, 0.35f, 0.9f); val m = Offset(w / 2, h / 2)
            for (i in 0 until 10) { val a = (i * 36f - 90f) * PI.toFloat() / 180f; val d = Offset(cos(a), sin(a)); if (k > 0f) drawLine(ink, m + d * (14.dp.toPx() + 8.dp.toPx() * k), m + d * (14.dp.toPx() + 26.dp.toPx() * k), thin, StrokeCap.Round) }
            knot(m, ink, ground, (7f + 4f * part(t, 0f, 0.4f)).dp.toPx())
        }
    }
}
