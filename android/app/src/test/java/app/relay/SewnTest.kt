package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings.Global
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Day
import app.relay.ui.Daylight
import app.relay.ui.FaceThread
import app.relay.ui.Figure
import app.relay.ui.GLOW
import app.relay.ui.HEM_ROOM
import app.relay.ui.Measured
import app.relay.ui.Night
import app.relay.ui.OnThread
import app.relay.ui.Parting
import app.relay.ui.PlaceStage
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.castBelow
import app.relay.ui.laced
import app.relay.ui.plain
import app.relay.ui.SHADE
import app.relay.ui.lightOf
import app.relay.ui.thrownBy
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is sewn on many pages: the light below a cloth at night, faces on one thread, a thread as long as its share. Pictures: build/shots/nine-shared-*. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class SewnTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var theme by mutableStateOf(Theme.LIGHT)

    @Before fun setUp() { moves(false); Daylight.held = 10f }
    @After fun tearDown() { Daylight.held = null; plain = false }

    private fun moves(on: Boolean) = Global.putFloat(rule.activity.contentResolver, Global.ANIMATOR_DURATION_SCALE, if (on) 1f else 0f)
    private fun look(night: Boolean) { theme = if (night) Theme.DARK else Theme.LIGHT; Daylight.held = if (night) 22.5f else 10f; rule.waitForIdle() }
    private fun page(letters: Float = 1f, still: Boolean = false, content: @Composable () -> Unit) = rule.setContent { AppTheme(theme, letters, still) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { content() } } }
    private fun shot(name: String): Bitmap { rule.waitForIdle(); captureScreenRoboImage("build/shots/nine-shared-$name.png"); return BitmapFactory.decodeFile("build/shots/nine-shared-$name.png") }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun bothWays(block: (String) -> Unit) { for (n in listOf(false, true)) { look(n); block(if (n) "dark" else "light") } }
    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return maxOf(x, y) / minOf(x, y) }
    private fun bright(dot: Int) = android.graphics.Color.red(dot) + android.graphics.Color.green(dot) + android.graphics.Color.blue(dot)
    /** How bright each point of the line [y] dp from the top is, against the page. */
    private fun Bitmap.line(y: Int): List<Int> { val ground = bright(getPixel(2, height - 3)); return (0 until width).map { bright(getPixel(it, y * 2)) - ground } }

    // ---- the light below a cloth

    @Composable private fun Place(dye: Int, tight: Boolean = false, words: Boolean = true) = PlaceStage("Chats", Ui.c.dyes[dye], Figure.Icon(R.drawable.ic_chat_bubble), tight = tight) {
        if (words) Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = HEM_ROOM), Arrangement.spacedBy(10.dp)) { Say("Bring both books", Type.titleSmall, color = Ui.c.text); Say("The boat leaves at six", Type.bodySmall, color = Ui.c.text2); Say("Yesterday", Type.caption, color = Ui.c.text3) }
    }

    @Test fun theClothGivesLightAtNight() {
        var dye by mutableIntStateOf(0)
        page { Place(dye) }
        bothWays { t -> for (i in 0..7) { dye = i; val name = Day.dyes[i].name.lowercase(); val b = shot("cloth-$name-$t"); assertTrue("$name $t", b.width == 824) } }
    }

    /** By day darker than the page below the hem, at night lighter, more under a crest than under a valley, and nothing of it further down. */
    private fun fallsBelow(name: String) {
        var dye by mutableIntStateOf(0)
        page { Place(dye, tight = true, words = false) }
        bothWays { t ->
            for (i in listOf(0, 3, 5)) {
                dye = i; val b = shot("$name-slim-$i-$t"); val near = b.line(71); val far = b.line(64 + 40)
                assertTrue("$name $t $i: below the hem ${near.min()} to ${near.max()}", if (t == "dark") near.min() > 0 else near.max() < 0)
                if (t == "dark") assertTrue("$name $i: the folds are seen in the light: ${near.min()} to ${near.max()}", near.max() - near.min() >= 6)
                assertEquals("$name $t $i: nothing further down", listOf(0), far.distinct())
            }
        }
    }
    @Test fun theLightFollowsTheFolds() = fallsBelow("cloth")
    @Test fun theLightOnAnOlderPhone() { plain = true; fallsBelow("old") }
    @Test fun theClothOfAnOlderPhone() { plain = true; page { Place(0) }; bothWays { t -> shot("old-cloth-$t") } }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theClothOnASmallPhoneWithLargeLetters() { page(2f) { Place(5) }; bothWays { t -> shot("cloth-small-$t"); assertEquals(emptyList<String>(), crookedIn(rule.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false))) } }

    @Test fun theClothRestsAndLessMovementIsTheSame() {
        moves(true); theme = Theme.DARK; Daylight.held = 22.5f; rule.mainClock.autoAdvance = false
        page { Place(1) }; pass(1_000); val a = shot("cloth-rest"); pass(4_000); assertTrue("nobody touches it: nothing moves", a.sameAs(shot("cloth-rest")))
    }

    /** The curtain before what is locked: closed, and while its two cloths fall. Beside their open edges it is darker by day and lighter at night, as below a hem. */
    private fun parts(name: String, dye: Int) {
        moves(true); var falls by mutableStateOf(false); var round by mutableIntStateOf(0); rule.mainClock.autoAdvance = false
        page { key(round) { if (falls) Parting(Ui.c.dyes[dye]) { } else Box(Modifier.fillMaxSize().laced(Ui.c.dyes[dye]) { 0f }) } }
        bothWays { t ->
            falls = false; round++; pass(100); shot("$name-closed-$t")
            falls = true; round++; pass(400); val b = shot("$name-parts-$t")
            for (y in listOf(b.height / 3, b.height / 2, b.height * 2 / 3)) {
                val row = (0 until b.width).map { bright(b.getPixel(it, y)) }; val ground = row[b.width / 2]
                for (way in listOf(1, -1)) {
                    val edge = generateSequence(b.width / 2) { it + way }.take(b.width / 2 - 1).first { kotlin.math.abs(row[it] - ground) > 2 }
                    val side = (0 until 20).map { row[(edge + way * it).coerceIn(0, b.width - 1)] - ground }
                    assertTrue("$name $t at $y, way $way: $side", if (t == "dark") side.none { it < 0 } && side.takeLast(5).min() >= 8 else side.none { it > 0 } && side.takeLast(5).max() <= -8) // at its far end it goes over into the page dot by dot
                    if (t == "light") assertTrue("$name at $y, way $way: one shadow that begins softly and grows towards the cloth, no strips: $side", side.first() > -12 && side.zipWithNext().all { (a, b) -> b <= a + 4 })
                }
            }
        }
    }
    @Test fun theCurtainGivesLightAtNight() = parts("curtain", 0)
    @Test fun theCurtainOfAnOlderPhone() { plain = true; parts("old-curtain", 0) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theCurtainOnASmallPhone() = parts("curtain-small", 5)

    /** The open edges of the falling curtain are drawn with a small picture in place of a gradient: at every place it is as strong as that. */
    @Test fun aSmallPictureStandsForAGradient() {
        for ((name, cast) in listOf("shade" to SHADE) + Night.dyes.map { it.name to lightOf(it) }) {
            val b = thrownBy(cast).asAndroidBitmap(); val all = (0 until b.width).map { android.graphics.Color.alpha(b.getPixel(it, 0)) / 255f }; val each = (cast.size - 1).toFloat() / all.size
            for (k in all.indices) {
                val at = (k + 0.5f) * each; val i = at.toInt(); val a = cast[i].second.alpha
                assertEquals("$name at $k of ${all.size}", a + (cast[i + 1].second.alpha - a) * (at - i), all[k], 0.004f)
            }
            assertTrue("$name: it only grows weaker: $all", all.zipWithNext().all { (a, b) -> b <= a }); assertTrue("$name: it ends in nothing: $all", all.last() < 0.01f)
        }
    }

    /** What stands in the light can be read: every ink of the page, and the colour of the chat itself, on every dye. */
    @Test fun wordsInTheLightKeepTheirContrast() {
        val p = Night
        for (d in p.dyes) for (bg in listOf(p.bg, Color.Black)) {
            val light = d.solid.copy(alpha = GLOW); val ground = light.compositeOver(bg)
            for ((n, ink) in listOf("text" to p.text, "text2" to p.text2, "text3" to p.text3, "dye" to d.solid)) contrast(light.compositeOver(ink), ground).let { assertTrue("${d.name} $n: $it", it >= 4.5f) }
        }
    }

    @Test fun smallerClothsCastTheSame() {
        page { Column(Modifier.fillMaxSize().padding(top = 40.dp), Arrangement.spacedBy(60.dp)) {
            Box(Modifier.fillMaxWidth().height(60.dp).castBelow(Ui.c.dyes[0]).background(Ui.c.dyes[0].cloth))
            Box(Modifier.padding(start = 80.dp).size(200.dp, 60.dp).castBelow(Ui.c.dyes[3]).clip(Shape.s).background(Ui.c.dyes[3].cloth))
            Row(Modifier.padding(start = 80.dp), Arrangement.spacedBy(60.dp)) { for (i in listOf(4, 5, 6)) Box(Modifier.size(12.dp * (i - 3), 40.dp).castBelow(Ui.c.dyes[i], 16.dp).background(Ui.c.dyes[i].cloth)) }
        } }
        bothWays { t ->
            val b = shot("below-$t"); val s = if (t == "dark") 1 else -1
            assertTrue("$t: below the broad one", b.line(103).all { it * s > 0 }); assertEquals("$t: and no further", listOf(0), b.line(130).distinct())
            val narrow = b.line(224) // the second cloth ends at 220 dp
            assertTrue("$t: below the narrow one ${narrow[360]}", narrow[360] * s > 0)
            assertEquals("$t: nothing beside it", 0, narrow[150]); assertTrue("$t: it ends softly: ${narrow[164]}, ${narrow[176]}, ${narrow[200]}", narrow[164] * s in 0..narrow[176] * s && narrow[176] * s <= narrow[200] * s)
        }
    }

    // ---- the figure and the letters

    /** Where a long title lies on the embroidered figure, the figure is paler; everywhere else it is as it was. */
    private fun titled(name: String) {
        var title by mutableStateOf("Storage"); page { PlaceStage(title, Ui.c.dyes[4], Figure.Icon(R.drawable.ic_storage), onBack = { }) { } }
        bothWays { t ->
            title = "Storage"; val short = shot("$name-short-$t"); title = "Storage and data"; val long = shot("$name-$t")
            val at = rule.onAllNodes(hasText("Storage and data")).onLast().fetchSemanticsNode().boundsInRoot; assertTrue("$name $t: it reaches the figure: $at", at.right > 824 - 300)
            fun paler(rows: IntRange) = rows.sumOf { y -> (824 - 320 until 824 - 30).count { x -> bright(long.getPixel(x, y)) < bright(short.getPixel(x, y)) - 24 } }
            val inside = paler(at.top.toInt()..at.bottom.toInt()); assertTrue("$name $t: paler below the letters: $inside", inside > 1_500)
            assertEquals("$name $t: and as before above them", 0, paler(at.top.toInt() - 160..at.top.toInt() - 30))
        }
    }
    @Test fun aLongTitleIsNotCrossedByTheFigure() = titled("title")
    @Test fun aLongTitleOnAnOlderPhone() { plain = true; titled("old-title") }

    // ---- the sun and what is touched at the top

    /** In the evening the sun stood behind the first of three keys: a white sign on white rays. In the morning it stood behind the arrow. */
    private fun besideTheKeys(name: String) {
        page { PlaceStage("Calls", Ui.c.dyes[3], Figure.Icon(R.drawable.ic_call), onBack = { }, actions = { repeat(3) { i -> Box(Modifier.size(48.dp).testTag("key$i")) } }) { } }
        for (hour in listOf(6f, 7.5f, 9f, 12f, 16f, 18f, 19.4f)) {
            Daylight.held = hour; val b = shot("$name-${hour.toInt()}")
            val arrow = rule.onNode(hasContentDescription("Back")).fetchSemanticsNode().boundsInRoot; val key = rule.onNode(hasTestTag("key0")).fetchSemanticsNode().boundsInRoot; val title = rule.onAllNodes(hasText("Calls")).onLast().fetchSemanticsNode().boundsInRoot
            // Between the row of the arrow and the title nothing is as light as the sun and its rays. Where the title is so high that it stands in that row, it is looked for from the arrow on. A phone less than 750 dp high has no sun: its cloth is a bar.
            val low = title.top > 200; val sun = ((if (low) 0 else arrow.right.toInt() - 22) until b.width).filter { x -> ((if (low) 100 else 0) until title.top.toInt()).count { y -> bright(b.getPixel(x, y)) > 430 } >= 3 }
            assertTrue("$name at $hour: there is a sun", sun.size > 60)
            // 8 dp at the edge of a key are empty, and the sun is made of whole stitches of 3 dp: the last one may stand across the line.
            assertTrue("$name at $hour: from ${sun.first()} to ${sun.last()}, the arrow ends at ${arrow.right}, the keys begin at ${key.left}", sun.first() >= arrow.right - 22 && sun.last() <= key.left + 22)
            // At noon it rose out of a phone that is not very high, and only its lower half was left. With its rays it is 84 dp high.
            val rows = (0 until title.top.toInt()).filter { y -> (arrow.right.toInt() - 22 until key.left.toInt() + 22).count { x -> bright(b.getPixel(x, y)) > 430 } >= 3 }
            assertTrue("$name at $hour: whole from top to bottom, not from ${rows.first()} to ${rows.last()}", rows.last() - rows.first() >= 150)
        }
    }
    @Test fun theSunStandsBesideTheKeys() = besideTheKeys("sun")
    @Test fun theSunStandsBesideTheKeysOnAnOlderPhone() { plain = true; besideTheKeys("old-sun") }
    @Config(qualifiers = "w320dp-h800dp-xhdpi") @Test fun theSunStandsBesideTheKeysOnANarrowPhone() = besideTheKeys("narrow-sun")

    @Test fun theSunHasRoomAtEveryHour() {
        for (wide in listOf(320f, 360f, 412f, 600f, 1_280f)) for (keys in 0..4) for (arrow in listOf(0f, 44f)) for (i in 0..95) {
            val sky = androidx.compose.ui.geometry.Offset(arrow, wide - if (keys == 0) 0f else 48f * keys - 4f); val r = app.relay.ui.sunSize(21f, minOf(97f, sky.y - sky.x)); if (r == 0f) continue
            val x = app.relay.ui.sunAt(Daylight(i / 4f).along, wide, r, sky); assertTrue("$wide dp, $keys keys, quarter $i: $x", x - 2 * r >= sky.x - 0.01f && x + 2 * r <= sky.y + 0.01f)
        }
        // From the lowest cloth that has a sun to the highest, with a title of one line and of two: whole between the edge of the screen and the title, and no ray touches the edge.
        for (high in 150..320 step 2) for (title in listOf(36f, 72f)) for (i in 0..95) {
            val roof = high - 28f - title; val r = app.relay.ui.sunSize(21f, roof); if (r == 0f) continue
            val y = app.relay.ui.sunLow(high.toFloat(), Daylight(i / 4f).high, roof, r, 1f); assertTrue("cloth of $high dp, title from $roof on, quarter $i: $y", y - 2 * r >= 0.39f * r && y + 2 * r <= roof)
        }
    }

    // ---- faces on one thread

    private fun people(n: Int, tied: (Int) -> Boolean = { true }) = (0 until n).map { OnThread("person_$it", "Contact", null, tied(it)) }
    private fun line(said: String) = rule.onAllNodes(hasContentDescription(said)).onLast()

    @Composable private fun Threads(touched: () -> Unit = {}) = Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
        val d = Ui.c.dyes
        FaceThread(people(1), d[0].solid, said = "Contact comes")
        FaceThread(people(3) { it != 1 }, d[3].solid, said = "Two of three come")
        FaceThread(people(6) { it < 4 }, d[4].solid, said = "Four of six have read it")
        FaceThread(people(5) { false }, d[5].solid, said = "Nobody has answered yet")
        FaceThread(people(30), d[7].solid, said = "Goes to 30 people", onAll = touched)
        FaceThread(people(1300) { it % 2 == 0 }, d[2].solid, said = "Goes to 1300 people")
        FaceThread(emptyList(), d[6].solid, said = "Nobody yet")
        Box(Modifier.clip(Shape.m).background(d[1].tint).padding(12.dp)) { Row(Modifier.width(IntrinsicSize.Max).height(IntrinsicSize.Min)) { FaceThread(people(3) { it == 0 }, d[1].solid, said = "On a patch") } }
    }
    private val sentences = listOf("Contact comes", "Two of three come", "Four of six have read it", "Nobody has answered yet", "Goes to 30 people", "Goes to 1300 people", "Nobody yet")

    private fun faces(name: String, letters: Float) {
        var touches = 0
        page(letters) { Threads { touches++ } }
        bothWays { t ->
            shot("$name-$t")
            for (x in sentences) line(x).fetchSemanticsNode().let { n -> assertEquals("$x: 52 dp high", 104, n.size.height); assertEquals("$x: from edge to edge", rule.activity.resources.displayMetrics.widthPixels - 64, n.size.width) }
        }
        assertTrue("one sentence, and nothing of the parts", rule.onAllNodes(hasText("+", substring = true)).fetchSemanticsNodes(false).isEmpty())
        val more = rule.onAllNodes(hasText("+", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n -> ArrayList<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) } }
        assertEquals("how many more, and none of it cut off", 2, more.count { l -> !l.hasVisualOverflow && !l.isLineEllipsized(0) })
        assertEquals(null, line("Contact comes").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        line("Goes to 30 people").performClick(); rule.waitForIdle(); assertEquals("the whole line is one touch", 1, touches)
        assertEquals(emptyList<String>(), stumblesIn(rule.onAllNodes(hasContentDescription("Goes to 30 people")).fetchSemanticsNodes(false)))
    }
    @Test fun facesHangFromOneThread() = faces("faces", 1f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun facesOnASmallPhoneWithLargeLetters() = faces("faces-small", 2f)

    /** Somebody comes, somebody is tied, somebody goes: seen within 300 ms, and at rest after it. */
    @Test fun whoComesIsTiedAndWhoGoesSlipsOff() {
        moves(true); var who by mutableStateOf(people(3) { it != 2 }); rule.mainClock.autoAdvance = false
        var round by mutableIntStateOf(0)
        page { Box(Modifier.padding(16.dp)) { key(round) { FaceThread(who, Ui.dye.solid, said = "Who comes") } } }
        pass(32); val first = shot("faces-moves-0"); pass(1_000); assertTrue("nothing moves when it first appears", first.sameAs(shot("faces-moves-0")))
        who = people(5) { true }.filter { it.id != "person_0" }
        pass(64); assertFalse("it answers at once", first.sameAs(shot("faces-moves-1")))
        pass(100); shot("faces-moves-2"); pass(100); shot("faces-moves-3"); pass(136); val end = shot("faces-moves-4"); pass(4_000); assertTrue("it rests after 400 ms", end.sameAs(shot("faces-moves-4")))
        round++; pass(100); assertTrue("and stands as if it had begun so", end.sameAs(shot("faces-moves-5")))
    }

    /** Those who are only counted: their piece says the same as the pieces of the faces beside it, and becomes whole together with them. */
    @Test fun whoIsOnlyCountedIsTiedWithTheOthers() {
        moves(true); var tied by mutableStateOf(false); rule.mainClock.autoAdvance = false; val asked = people(25) { false }; val inside = people(25)
        page { Box(Modifier.padding(16.dp)) { FaceThread(if (tied) inside else asked, Ui.c.dyes[0].solid, said = "25 ask") } }
        bothWays { t ->
            tied = false; pass(1_000)
            fun dyed(b: Bitmap): Int = (712 until 788).count { x -> val p = b.getPixel(x, 44); android.graphics.Color.red(p) - android.graphics.Color.blue(p) > 70 } // red wool, and not the grey of what is open
            val open = shot("faces-asked-$t"); assertEquals("$t: nothing of their piece is in yet", 0, dyed(open))
            tied = true; pass(130); val half = dyed(shot("faces-asked-grows-$t")); pass(400); val whole = dyed(shot("faces-asked-in-$t"))
            assertTrue("$t: it grows, $half, and is whole, $whole", half in 1 until whole && whole > 60)
        }
    }

    @Test fun withLessMovementAllIsThereAtOnce() {
        moves(true); var who by mutableStateOf(people(3) { it != 2 }); var share by mutableFloatStateOf(0.2f); var round by mutableIntStateOf(0); rule.mainClock.autoAdvance = false
        page(still = true) { Column(Modifier.padding(16.dp)) { key(round) { FaceThread(who, Ui.dye.solid, said = "Who comes"); Measured(share) } } }
        pass(100); who = people(5).drop(1); share = 0.9f
        pass(64); val a = shot("still"); pass(4_000); assertTrue("the end state stands there at once", a.sameAs(shot("still")))
        round++; pass(100); assertTrue("everybody in their own place", a.sameAs(shot("still-anew")))
    }

    // ---- a thread as long as its share

    private val shares = listOf(0f, 0.01f, 0.3f, 0.5f, 0.97f, 1f)
    @Test fun aThreadIsAsLongAsItsShare() {
        page { Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(18.dp), Alignment.Start) {
            for (x in shares) { Say("${Math.round(x * 100)} %", Type.bodySmall); Measured(x, Modifier.testTag("share $x")) }
            for (x in listOf(0f, 0.3f, 1f)) { Say("${Math.round(x * 100)} %, not tied", Type.bodySmall); Measured(x, Modifier.testTag("loose $x"), Ui.c.dyes[4].solid, tied = false) }
        } }
        bothWays { t ->
            val b = shot("measured-$t"); val ink = (if (t == "dark") Night else Day).dyes[0].solid.toArgb()
            for (x in shares) {
                val n = rule.onAllNodes(hasTestTag("share $x")).onLast().fetchSemanticsNode(); assertEquals("14 dp high", 28, n.size.height)
                assertTrue("the words beside it say the number", n.config.getOrNull(SemanticsProperties.ContentDescription) == null && n.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) == null)
                val at = n.boundsInRoot; val last = (at.left.toInt() until at.right.toInt()).lastOrNull { b.getPixel(it, at.center.y.toInt()) == ink }
                if (x == 0f) assertEquals("$t: nothing of it yet", null, last)
                else assertEquals("$t: the knot at $x", at.left + 20f + (at.width - 20f) * x, last!! + 1f, 2f) // the knot is 10 dp broad and never leaves the thread
            }
        }
        for (p in listOf(Day, Night)) { assertTrue("the dashed thread is seen", contrast(p.lineStrong, p.bg) >= 3f); for (d in p.dyes) assertTrue("${d.name} is seen", contrast(d.solid, p.bg) >= 3f) }
    }

    @Test fun itGrowsOnlyWhenTheNumberChanges() {
        moves(true); var share by mutableFloatStateOf(0.2f); rule.mainClock.autoAdvance = false
        page { Box(Modifier.padding(16.dp)) { Measured(share) } }
        pass(32); val a = shot("grows-0"); pass(1_000); assertTrue("not when it first appears", a.sameAs(shot("grows-0")))
        share = 0.8f; pass(130); val b = shot("grows-1"); assertFalse(a.sameAs(b)); pass(270); val c = shot("grows-2"); assertFalse(b.sameAs(c)); pass(4_000); assertTrue("it rests", c.sameAs(shot("grows-2")))
    }
}
