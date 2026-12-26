package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.work.Drawn
import app.relay.work.Notifier
import app.relay.work.Press
import app.relay.work.Rings
import app.relay.work.Woven
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// ---- what stands in the content that the app draws, as Android's panel shows it

fun View.all(): List<View> = if (visibility != View.VISIBLE) emptyList() else listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

/** As Android's panel does it: the content is made anew from its description, with the app's own resources. */
fun RemoteViews.open(c: Context): View = ContextThemeWrapper(c, android.R.style.Theme_DeviceDefault_DayNight).let { apply(it, FrameLayout(it)) }
fun View.said(): List<String> = all().flatMap { v -> listOfNotNull((v as? TextView)?.text?.toString(), v.contentDescription?.toString()) }.filter { it.isNotBlank() }
fun View.presses(): List<String> = all().filter { it is Button || it is ImageButton }.map { ((it as? Button)?.text ?: it.contentDescription).toString() }
fun View.press(word: String) { all().single { (it is Button && it.text.toString() == word) || (it is ImageButton && it.contentDescription == word) }.performClick() }

/** Every word that can be seen or heard in the small, the large and the coming-down content. */
@Suppress("DEPRECATION")
fun Notification.drawn(c: Context): List<String> = listOfNotNull(contentView, bigContentView, headsUpContentView).flatMap { it.open(c).said() }

/** Every kind in every size on one sheet, in the frame that this Android draws around it. No word of a button may be cut. */
fun sheet(bench: Context, all: List<Pair<String, Notification>>, name: String, night: Boolean, scale: Float = 1f, wide: Int = 380) {
    val c = bench.createConfigurationContext(Configuration(bench.resources.configuration).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
    val d = bench.resources.displayMetrics.density; val w = (wide * d).toInt()
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * d; color = if (night) Color.LTGRAY else Color.DKGRAY }
    fun box(v: RemoteViews?): View? = v?.open(c)?.also { it.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); it.layout(0, 0, w, it.measuredHeight) }
    val rows = all.map { (what, n) -> val b = Notification.Builder.recoverBuilder(c, n); what to listOf(box(b.createContentView()), box(b.createHeadsUpContentView()), box(b.createBigContentView())) }
    val gap = (14 * d).toInt(); val head = (18 * d).toInt()
    val high = rows.sumOf { (_, v) -> head + gap + v.maxOf { it?.height ?: 0 } } + gap
    val out = Bitmap.createBitmap(3 * w + 4 * gap, high, Bitmap.Config.ARGB_8888); val k = Canvas(out)
    k.drawColor(if (night) 0xFF000000.toInt() else 0xFFD5D5DA.toInt()); val card = Paint().apply { color = if (night) 0xFF2A2A2D.toInt() else 0xFFFBFBFD.toInt() }
    var y = gap
    for ((what, v) in rows) {
        k.drawText(what, gap.toFloat(), y + head * 0.7f, p); y += head
        v.forEachIndexed { i, x -> if (x != null) { k.save(); k.translate((gap + i * (w + gap)).toFloat(), y.toFloat()); k.drawRect(0f, 0f, w.toFloat(), x.height.toFloat(), card); x.draw(k); k.restore() } }
        y += v.maxOf { it?.height ?: 0 } + gap
    }
    File("build/shots").mkdirs(); File("build/shots/notes-$name-${Build.VERSION.SDK_INT}-${if (night) "night" else "day"}.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    // no word of a button is cut
    for ((what, v) in rows) for (x in v.filterNotNull()) for (t in x.all().filterIsInstance<Button>()) if (t.id == R.id.woven_press) assertTrue("$what: \"${t.text}\" is cut at $scale", t.layout == null || t.layout.getLineWidth(0) <= t.width - t.paddingLeft - t.paddingRight + 1 && t.layout.lineCount == 1)
}

/** The notifications in the app's own look: what they say, that their buttons work, that Android's own abilities stay, and how they look. */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class WovenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val shade get() = bench.getSystemService(NotificationManager::class.java)
    private val notes get() = bench.graph.notifier
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, preview = Preview.ALL) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { b.close(); bench.phone.close(); relay.close() }

    private fun shown(tag: String): Notification? = shade.activeNotifications.firstOrNull { it.tag == tag && it.id == Notifier.MESSAGE }?.notification

    @Test fun messagesHangOnAThreadAndStayAConversation() {
        rule.work { b.e.chats.send(bench.phone.id, "Lunch at one?"); b.e.chats.send(bench.phone.id, "By the lake"); until("both") { e.dao.latest(b.id, 9).count { !it.message.mine } >= 2 } }
        rule.holds("both are shown") { shown(b.id)?.let { "By the lake" in it.drawn(bench) && "Lunch at one?" in it.drawn(bench) } == true }
        val n = shown(b.id)!!
        val small = n.contentView.open(bench).said()
        assertEquals("who, the last words, how many", listOf("Host", "By the lake", "2"), small)
        assertEquals(listOf("Host", "2 new messages", "Lunch at one?", "By the lake"), n.bigContentView.open(bench).said())
        assertEquals("while it comes down over another app", small, n.headsUpContentView.open(bench).said())
        // what Android, a car and a watch need of it
        assertEquals(2, NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.size)
        assertEquals(b.id, n.shortcutId)
        assertEquals("only Android's own button can open the field for an answer", listOf("Reply", "Mark as read"), n.actions.map { it.title.toString() })
        assertEquals("the locked screen", listOf("New message"), n.publicVersion.contentView.open(bench).said())
    }

    /** What Android itself makes of the note, not only what the app gave it: from Android 12 on its frame around an own content leaves out the row of buttons. */
    private fun answered() {
        rule.work { b.e.chats.send(bench.phone.id, "Lunch at one?"); until("it came") { e.dao.latest(b.id, 9).any { !it.message.mine } } }
        rule.holds("it is shown") { shown(b.id) != null }
        val n = shown(b.id)!!; val m = Notification.Builder.recoverBuilder(bench, n)
        for ((where, v) in listOf("large" to m.createBigContentView(), "coming down" to m.createHeadsUpContentView())) {
            val said = v?.open(bench)?.said().orEmpty()
            for (word in listOf("Reply", "Mark as read")) assertTrue("$where, $word: $said", said.any { it.equals(word, true) })
        }
        assertEquals("a conversation", 1, NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.size)
    }
    @Test fun aMessageIsAnsweredFromItsNote() = answered()
    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun aMessageIsAnsweredFromItsNoteOnAndroid11() = answered()

    /** The title is drawn beforehand: letters that are made larger, or a night that begins up to Android 11, reach a message that stands only because it is drawn anew. */
    private fun follows(change: android.content.res.Configuration.() -> Unit, look: (Notification) -> Any) {
        rule.work { b.e.chats.send(bench.phone.id, "Lunch at one?"); until("it came") { e.dao.latest(b.id, 9).any { !it.message.mine } } }
        rule.holds("it is shown") { shown(b.id)?.let { "Lunch at one?" in it.drawn(bench) } == true }
        val was = look(shown(b.id)!!)
        rule.runOnUiThread { val c = Configuration(bench.resources.configuration).apply(change); bench.resources.updateConfiguration(c, bench.resources.displayMetrics); bench.onConfigurationChanged(c) }
        rule.holds("drawn anew") { look(shown(b.id)!!) != was }
        assertTrue("without a sound", shown(b.id)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }
    @Test fun largerLettersReachAMessageThatStands() = follows({ fontScale = 1.3f }) { it.contentView.open(bench).findViewById<android.widget.ImageView>(R.id.woven_name).drawable.intrinsicHeight }
    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theNightReachesAMessageThatStands() = follows({ uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES }) { n -> n.bigContentView.open(bench).all().filterIsInstance<TextView>().first { it.text.toString().equals("Reply", true) }.currentTextColor } // the frame is Android's, made beforehand in the colours of that moment

    @Test fun aPhotoIsInTheLargeContent() {
        val b0 = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val p = Drawn.photo(bench, b0)
        val d = bench.resources.displayMetrics.density
        assertTrue("${p.width} x ${p.height}", p.width <= 180 * d + 1 && p.height <= 112 * d + 1)
        val tall = Drawn.photo(bench, Bitmap.createBitmap(300, 3000, Bitmap.Config.ARGB_8888)); assertTrue("a strip is not a thread", tall.width >= tall.height / 2)
        val n = notes.base(Notifier.MESSAGES, "Host", "").talk(1).line(null, "Photo", 2).picture(p).build()
        assertTrue(n.bigContentView.open(bench).findViewById<View>(R.id.woven_picture).visibility == View.VISIBLE)
        assertTrue(n.contentView.open(bench).findViewById<View>(R.id.woven_picture).visibility == View.GONE)
    }

    @Test fun titlesAreInTheAppsLettersUnlessTheyHoldAPicture() {
        assertNotNull(Drawn.name(bench, "Host", 200)); assertNotNull("Tamil", Drawn.name(bench, "வணக்கம்", 200)); assertNotNull("from the right", Drawn.name(bench, "שלום", 200))
        assertNull("a picture keeps its colours", Drawn.name(bench, "Host reacted 👍", 200)); assertNull(Drawn.name(bench, "  ", 200))
        val long = Drawn.name(bench, "Everybody who wants to walk around the lake on Sunday", 150)!!
        assertTrue("${long.picture.width}", long.picture.width <= 150 * bench.resources.displayMetrics.density + 3); assertTrue("a name ends in dots", !long.whole && long.lines == 1)
        // What the app itself says is never cut, also on a narrow phone: "A scheduled message was ..." would say the opposite.
        for (t in SAID) Drawn.name(bench, t, 128, 2)!!.let { assertTrue("$t: ${it.lines} lines, whole ${it.whole}", it.whole) }
        val n = notes.base(Notifier.QUIET, "Host reacted 👍", "Dinner at eight").build()
        assertEquals(listOf("Host reacted 👍", "Dinner at eight"), n.contentView.open(bench).said())
    }

    @Test fun theOwnButtonsDoWhatTheySay() {
        var pressed = ""
        val hear = object : android.content.BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { pressed = i.action!! } }
        bench.registerReceiver(hear, android.content.IntentFilter().apply { addAction("one"); addAction("two") }, Context.RECEIVER_NOT_EXPORTED)
        fun go(what: String) = android.app.PendingIntent.getBroadcast(bench, what.hashCode(), Intent(what).setPackage(bench.packageName), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = notes.base(Notifier.REMIND, "Reminder", "Take the tablets").addAction(0, "First", go("one")).addAction(0, "Second", go("two")).build()
        assertNull("Android draws no second row of buttons", n.actions)
        for (v in listOf(n.bigContentView, n.headsUpContentView)) for ((word, what) in listOf("First" to "one", "Second" to "two")) {
            pressed = ""; v.open(bench).press(word); rule.holds("$word was heard") { pressed == what }
        }
        assertTrue("the small one has no room for them", n.contentView.open(bench).presses().isEmpty())
        bench.unregisterReceiver(hear)
    }

    /** A picture that fails, a phone without memory: the message still comes, in Android's own look and with its buttons. */
    @Test fun theLookNeverCostsTheMessage() {
        val n = Woven(object : android.content.ContextWrapper(bench) { override fun getPackageName(): String = if (Thread.currentThread().stackTrace.any { it.methodName == "views" }) error("no memory") else super.getPackageName() }, Notifier.REMIND)
            .setContentTitle("Reminder").setContentText("Take the tablets").addAction(0, "Done", null).setSmallIcon(R.drawable.mark).build()
        assertNull(n.contentView); assertEquals("Take the tablets", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()); assertEquals("Done", n.actions.single().title.toString())
    }

    private val SAID = listOf("A scheduled message was not sent", "Downloading the assistant's model", "This phone was signed out", "Your answer was not sent", "Location sharing has stopped")

    // ---- pictures

    private fun every(): List<Pair<String, Notification>> = rule.work { Show.every(bench.graph, b.id) }

    private fun sheet(name: String, night: Boolean, scale: Float = 1f, wide: Int = 380) = sheet(bench, every(), name, night, scale, wide)

    @Test fun picturesByDayAndNight() { sheet("all", false); sheet("all", true) }

    /** What Android leaves: 48 dp for a small content and 88 dp for one that comes down; below Android 12 the content is the whole notification, 92 dp on the oldest. */
    private fun fits(wide: Int) {
        val d = bench.resources.displayMetrics.density
        fun high(v: RemoteViews) = v.open(bench).let { it.measure(View.MeasureSpec.makeMeasureSpec((wide * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); it.measuredHeight / d }
        val (small, down) = if (Build.VERSION.SDK_INT >= 31) 48f to 88f else 92f to 148f
        for ((what, n) in every()) { assertTrue("$what, small: ${high(n.contentView)} dp", high(n.contentView) <= small + 0.5f); assertTrue("$what, coming down: ${high(n.headsUpContentView)} dp", high(n.headsUpContentView) <= down + 0.5f); if (Build.VERSION.SDK_INT >= 31) assertTrue("$what, large: ${high(n.bigContentView)} dp", high(n.bigContentView) <= 252.5f) }
    }
    @Test fun theyFitInTheRoomThatAndroidLeaves() = fits(250)

    /** Large letters take nothing away of what matters: what a reminder reminds of, how far a download is, that something was not sent. */
    private fun saysAll() {
        val all = every().toMap()
        assertEquals(listOf("Host reminds you", "Take the tablets", "Done", "In 10 minutes"), all["reminder"]!!.headsUpContentView.open(bench).said())
        assertEquals(listOf("Host", "Lunch at one?"), all["one message"]!!.contentView.open(bench).said())
        assertEquals(listOf("Sharing your location", "Only with the chat you chose", "Stop"), all["location"]!!.headsUpContentView.open(bench).said())
        assertTrue(Drawn.name(bench, "Sharing your location", 128, 1, 1.3f)!!.whole)
        for (t in SAID) for (grow in listOf(1.1f, 1.3f)) Drawn.name(bench, t, 128, 2, grow)!!.let { assertTrue("$t: ${it.lines} lines, whole ${it.whole}", it.whole) }
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhoneWithLargeLetters() {
        val r = bench.resources; r.configuration.fontScale = 1.3f; @Suppress("DEPRECATION") r.updateConfiguration(r.configuration, r.displayMetrics)
        saysAll(); fits(200); sheet("small-large-letters", false, 1.3f, 290)
        r.configuration.fontScale = 2f; r.updateConfiguration(r.configuration, r.displayMetrics)
        saysAll(); fits(200); sheet("small-largest-letters", true, 2f, 290)
    }
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATablet() = sheet("tablet", false, 1f, 480)

    /** Up to Android 11 Android draws nothing around an own content: the paper is the app's, and messages keep Android's frame for the answer. */
    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun onAndroid11() {
        sheet("all", false); sheet("all", true)
        val n = notes.base(Notifier.MESSAGES, "Host", "").talk(1).line(null, "Lunch at one?", 4)
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_reply, "Reply", notes.open("home")).addRemoteInput(androidx.core.app.RemoteInput.Builder("reply").build()).build()).build()
        val large = n.bigContentView.open(bench)
        assertTrue("${large.said()}", large.said().containsAll(listOf("Host", "Lunch at one?")) && large.said().any { it.equals("Reply", true) })
        assertEquals(listOf("Reply"), n.actions.map { it.title.toString() })
        val p = Press("Pause", null, icon = R.drawable.ic_pause)
        assertEquals(listOf("Host", "Voice message", "Pause"), Woven(bench, Notifier.ONGOING).setContentTitle("Host").setContentText("Voice message").player(listOf(p)).open(bench).said())
    }
}
