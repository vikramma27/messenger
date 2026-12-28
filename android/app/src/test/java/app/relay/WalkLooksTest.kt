package app.relay

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.relay.core.Body
import app.relay.core.DayPart
import app.relay.core.Quarters
import app.relay.core.Span
import app.relay.core.Stroll
import app.relay.core.Theme
import app.relay.core.Walk
import app.relay.core.WalkCard
import app.relay.ui.AppTheme
import app.relay.ui.CARD_HIGH
import app.relay.ui.CARD_WIDE
import app.relay.ui.CardArt
import app.relay.ui.Day
import app.relay.ui.Dyed
import app.relay.ui.LocalHaptics
import app.relay.ui.Placed
import app.relay.ui.Put
import app.relay.ui.StrollView
import app.relay.ui.Ui
import app.relay.ui.WALK_DYE
import app.relay.ui.WALK_LOOKS
import app.relay.ui.awards
import app.relay.ui.cardOf
import app.relay.ui.heardOf
import app.relay.ui.jokes
import app.relay.ui.numbersOf
import app.relay.ui.picture
import app.relay.ui.wayWords
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** The cards and the views on fixed days: every look with much and with little on it, with and without a photo. Pictures in build/shots/walk. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-xhdpi")
class WalkLooksTest {
    @get:Rule val rule = createComposeRule()
    private val now = LocalDate.of(2026, 12, 20) // a Sunday
    private val days = (0..800L).associate { i -> now.minusDays(i).let { d -> d.toEpochDay() to Invented.day(d, if (i == 0L) 58 else 96) } }
    private fun stroll(s: Span, p: DayPart = DayPart.WHOLE, back: Long = 0) = Walk.stroll(s, p, s.next(s.begin(now, java.time.DayOfWeek.MONDAY), -back), now.toEpochDay() * 96 + 57, days, Body(), 6_000)
    private val all = Put.entries.toSet()

    private fun views(name: String, theme: Theme, scale: Float = 1f) {
        var x by mutableStateOf<Stroll>(stroll(Span.DAY))
        rule.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalHaptics provides false) { Dyed(Ui.c.dyes[WALK_DYE]) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { key(x) { Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) { StrollView(x, 6_000, now) { } } } } } } } }
        for ((n, s) in listOf("today" to stroll(Span.DAY), "evening" to stroll(Span.DAY, DayPart.EVENING, 1), "week" to stroll(Span.WEEK, back = 1), "month" to stroll(Span.MONTH), "year" to stroll(Span.YEAR), "nothing" to stroll(Span.DAY, back = 799 + 5))) {
            x = s; rule.waitForIdle(); rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle(); captureScreenRoboImage("build/shots/walk/view-$name-$n.png")
        }
    }
    @Test fun viewsByDay() = views("light", Theme.LIGHT)
    @Test fun viewsAtNight() = views("dark", Theme.DARK)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun viewsOnASmallPhone() = views("small", Theme.LIGHT)
    @Test fun viewsInLargeText() = views("large", Theme.LIGHT, 1.6f)

    // ---- cards

    /** Nobody's photo: a sky, a hill and a path. */
    private val photo = ImageBitmap(900, 1200).also { b -> CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(900f, 1200f)) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFBFE0F5), Color(0xFFF7E9C8)))); drawCircle(Color(0xFFFFF3B8), 90f, Offset(700f, 230f)); drawCircle(Color(0xFF7BA05B), 900f, Offset(250f, 1650f)); drawCircle(Color(0xFF557A3D), 800f, Offset(900f, 1700f))
    } }
    private val sticker = ImageBitmap(200, 200).also { b -> CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(200f, 200f)) { drawCircle(Color(0xFFF2B33D), 95f); drawCircle(Color(0xFF17150F), 12f, Offset(70f, 80f)); drawCircle(Color(0xFF17150F), 12f, Offset(130f, 80f)) } }
    private fun save(name: String, b: ImageBitmap) { val f = File("build/shots/walk/$name.png"); f.parentFile!!.mkdirs(); f.outputStream().use { b.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun measurer(): TextMeasurer { lateinit var m: TextMeasurer; rule.setContent { m = rememberTextMeasurer(32) }; rule.waitForIdle(); return m }

    @Test fun everyLookWithMuchWithLittleAndOnAPhoto() {
        val m = measurer()
        WALK_LOOKS.forEachIndexed { i, name ->
            val much = CardArt(cardOf(i, stroll(Span.DAY, back = 1), all), Day.dyes[WALK_DYE])
            val little = CardArt(cardOf(i, stroll(Span.DAY, DayPart.EVENING, 1), setOf(Put.STEPS)), Day.dyes[(i * 2) % Day.dyes.size], words = "Along the canal and back again", joke = 1)
            val onPhoto = CardArt(cardOf(i, stroll(Span.WEEK, back = 1), setOf(Put.STEPS, Put.WAY, Put.HOURS)), Day.dyes[WALK_DYE], photo, "With the neighbour's dog", listOf(Placed(1, sticker, 0.82f, 0.4f, 0.22f)), 2)
            val wide = CardArt(cardOf(i, stroll(Span.YEAR, back = 1), all), Day.dyes[5 % Day.dyes.size], joke = 3); val bare = CardArt(cardOf(i, stroll(Span.MONTH, DayPart.MORNING), setOf(Put.HOURS)), Day.dyes[1])
            for ((k, a) in listOf("much" to much, "little" to little, "photo" to onPhoto, "year" to wide, "bars" to bare)) { val b = a.picture(m); assertEquals(CARD_WIDE to CARD_HIGH, b.width to b.height); save("card-${name.lowercase()}-$k", b) }
        }
    }

    /** The preview is the picture: the same code draws both, so a small one and the file show the same. */
    @Test fun aCardLooksTheSameEveryTime() {
        val m = measurer(); val a = CardArt(cardOf(0, stroll(Span.DAY, back = 1), all), Day.dyes[WALK_DYE]); assertTrue(a.picture(m).asAndroidBitmap().sameAs(a.picture(m).asAndroidBitmap()))
    }

    // ---- what is said

    @Test fun nothingThatWasNotChosenIsBetrayedByAWord() {
        val x = stroll(Span.DAY, back = 1); val hidden = listOf(app.relay.ui.many(x.sum.steps), wayWords(x.sum.meters.toLong()), app.relay.ui.many(x.sum.kcal.toLong()), app.relay.ui.timeWords(x.sum.minutes)); assertTrue(x.sum.steps > 1_000)
        for (only in Put.entries) {
            val w = cardOf(0, x, setOf(only)); val said = (jokes(w) + awards(w).flatMap { it.toList() } + heardOf(w) + numbersOf(w).flatMap { it.toList() }).joinToString("\n")
            hidden.forEachIndexed { i, n -> if (i != only.ordinal) assertFalse("$only alone, but there is $n in: $said", n in said) }
            if (only != Put.WAY) for (t in listOf("football", "whale", "snail", "moon", "giraffe", "spool")) assertFalse("$t tells the distance with $only alone", t in said)
        }
    }
    @Test fun everyWalkHasALineAndAnHonour() {
        for (steps in listOf(null, 0L, 1L, 49L, 900L, 12_000L, 4_000_000L)) for (part in DayPart.entries) {
            val w = WalkCard(steps = steps, meters = steps?.let { it * 7 / 10 }, part = part.ordinal, day = now.toEpochDay(), bars = if (steps == null) listOf(1) else emptyList())
            assertTrue(jokes(w).isNotEmpty() && awards(w).isNotEmpty()); for (t in jokes(w)) assertFalse(t, "null" in t || "NaN" in t || t.isBlank())
        }
        assertTrue(jokes(WalkCard(meters = 4_200, day = 1)).any { it == "That is 40 football pitches in a row" })
    }
}
