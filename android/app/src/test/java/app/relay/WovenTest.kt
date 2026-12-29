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
import app.relay.ui.clock
import app.relay.work.Drawn
import app.relay.work.Notifier
import app.relay.work.Press
import app.relay.work.Rings
import app.relay.work.Woven
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
/** When it came, where the content of the app says it. */
fun View.time(): TextView? = all().firstOrNull { it.id == R.id.woven_at } as? TextView
fun View.presses(): List<String> = all().filter { it is Button || it is ImageButton }.map { ((it as? Button)?.text ?: it.contentDescription).toString() }
fun View.press(word: String) { all().single { (it is Button && it.text.toString() == word) || (it is ImageButton && it.contentDescription == word) }.performClick() }

/** Every word that can be seen or heard in the small, the large and the coming-down content. */
@Suppress("DEPRECATION")
fun Notification.drawn(c: Context): List<String> = listOfNotNull(contentView, bigContentView, headsUpContentView).flatMap { it.open(c).said() }

/**
 * The buttons that can be seen and touched in what Android itself builds from a note: large, and while it comes down. Looking only at what the app hands
 * over is not enough: around an own content Android leaves out the buttons it was given.
 */
fun Notification.offers(c: Context): Map<String, List<String>> {
    fun RemoteViews?.words(): List<String> = this?.open(c)?.let { top ->
        // since Android 15 a button of a call writes its word only when it is laid out
        top.measure(View.MeasureSpec.makeMeasureSpec((380 * c.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); top.layout(0, 0, top.measuredWidth, top.measuredHeight)
        top.all().filter { v -> v.hasOnClickListeners() && (v is Button || v is ImageButton) && generateSequence(v) { p -> p.parent as? View }.all { it.visibility == View.VISIBLE } }
            .map { ((it as? Button)?.text ?: it.contentDescription ?: "").toString().filter { x -> x.isLetterOrDigit() || x == ' ' }.trim().lowercase() }
    }.orEmpty()
    val b = Notification.Builder.recoverBuilder(c, this)
    return mapOf("large" to b.createBigContentView().words(), "coming down" to b.createHeadsUpContentView().words())
}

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
        rule.holds("both are shown") { shown(b.id)?.let { "By the lake" in it.drawn(bench) && NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it)!!.messages.size == 2 } == true }
        val n = shown(b.id)!!; val made = Notification.Builder.recoverBuilder(bench, n)
        val small = n.contentView.open(bench).said()
        val time = clock(bench, rule.work { e.dao.latest(b.id, 9).filter { !it.message.mine }.maxOf { it.message.at } })
        assertEquals("who, when, the last words, how many", listOf("Host", time, "By the lake", "2"), small)
        val large = made.createBigContentView().open(bench).said(); assertTrue("Android draws the large one: $large", large.containsAll(listOf("Lunch at one?", "By the lake")))
        val down = made.createHeadsUpContentView().open(bench).said(); assertTrue("and the one that comes down: $down", "By the lake" in down)
        // what Android, a car and a watch need of it
        assertEquals(2, NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.size)
        assertEquals(b.id, n.shortcutId)
        assertEquals("only Android's own button can open the field for an answer", listOf("Reply", "Mark as read"), n.actions.map { it.title.toString() })
        assertEquals("the locked screen", listOf("New message", time), n.publicVersion.contentView.open(bench).said())
    }

    /** The owner's phone: its maker writes the name of the app over an opened message, and Android then left out the name of the person because "it stands there already". */
    @Config(sdk = [31, 34, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theNameStaysWhereTheMakerHasALineOfItsOwn() {
        fun titled(text: String): Pair<String?, String> {
            rule.work { b.e.chats.send(bench.phone.id, text) }; rule.holds("$text is shown") { shown(b.id)?.let { text in it.drawn(bench) } == true }
            val s = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(shown(b.id)!!)!!; assertFalse("still a talk between two", s.isGroupConversation)
            return s.conversationTitle?.toString() to s.messages.last().person!!.name.toString()
        }
        assertEquals("Android's own has it in its first line", null, titled("One").first)
        val was = Build.MANUFACTURER
        try {
            org.robolectric.shadows.ShadowBuild.setManufacturer("OnePlus"); val (title, name) = titled("Two")
            assertEquals("Host", name); assertFalse("the two are unlike, so none is left out", title == name); assertEquals("and look the same", name, title!!.filter { it != '\u200B' })
            val said = Notification.Builder.recoverBuilder(bench, shown(b.id)!!).createBigContentView().open(bench).said(); assertTrue("the name stands over the words: $said", "Host" in said && "Two" in said)
        } finally { org.robolectric.shadows.ShadowBuild.setManufacturer(was) }
    }

    /** Every kind of note that has buttons, on every Android from 11 to 16 but 12L: they are there and can be touched, large and while it comes down. A new kind with buttons has to be named here. */
    @Config(sdk = [30, 31, 33, 34, 35, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun noNoteLosesItsButtons() {
        val all = every(); assertEquals("every kind that is named is there", emptySet<String>(), BUTTONS.keys - all.map { it.first }.toSet())
        val bad = all.flatMap { (what, n) ->
            val want = BUTTONS[what].orEmpty()
            if (want.isEmpty() && (n.actions != null || NotificationCompat.WearableExtender(n).actions.isNotEmpty())) listOf("$what has buttons and is not named")
            else n.offers(bench).mapNotNull { (size, got) -> if (got.filter { it in want } == want) null else "$what, $size: $got, not $want" }
        }
        assertEquals("Android ${Build.VERSION.SDK_INT}", emptyList<String>(), bad)
    }

    /** Android 15 folds notes that name no group, and two are enough: beside "Ready to receive" a missed call, a shared location and a download were one grey line of Android's, their buttons inside. */
    @Test fun noNoteIsFoldedAway() {
        for ((what, n) in every()) { assertNotNull("$what names no group", n.group); assertEquals(what, 0, n.flags and Notification.FLAG_GROUP_SUMMARY); assertNotEquals("$what goes with the messages", Notifier.GROUP, n.group) }
        assertNotNull("what plays names no group", Woven(bench, Notifier.ONGOING).setContentTitle("Voice message").plays(emptyList()).build().group)
    }

    /** The same for a message that really came, with the field for an answer. */
    @Config(sdk = [30, 31, 33, 34, 35, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun aMessageIsAnsweredFromItsNote() {
        rule.work { b.e.chats.send(bench.phone.id, "Lunch at one?"); until("it came") { e.dao.latest(b.id, 9).any { !it.message.mine } } }
        rule.holds("it is shown") { shown(b.id) != null }
        val n = shown(b.id)!!
        for ((size, got) in n.offers(bench)) assertEquals("Android ${Build.VERSION.SDK_INT}, $size", listOf("reply", "mark as read"), got.filter { it in listOf("reply", "mark as read") })
        assertEquals("the field opens in the note", 1, n.actions.first { it.title.toString() == "Reply" }.remoteInputs?.size)
        assertEquals("a conversation", 1, NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.size)
    }

    /** Two chats stand there when the night begins: both get its colours. */
    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theNightReachesEveryMessageThatStands() {
        val g = rule.work { relay.join("Guest", "guest_one") }
        try {
            rule.work { befriend(bench.phone, g); b.e.chats.send(bench.phone.id, "Lunch at one?"); g.e.chats.send(bench.phone.id, "Who brings the map?") }
            rule.holds("both are shown") { shown(b.id) != null && shown(g.id) != null }
            fun ink(id: String) = shown(id)!!.bigContentView.open(bench).all().filterIsInstance<TextView>().first { it.text.toString().equals("Reply", true) }.currentTextColor
            val was = listOf(b.id, g.id).associateWith(::ink)
            rule.runOnUiThread { val c = Configuration(bench.resources.configuration).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES }; bench.resources.updateConfiguration(c, bench.resources.displayMetrics); bench.onConfigurationChanged(c) }
            for ((id, old) in was) rule.holds("drawn anew") { ink(id) != old }
        } finally { g.close() }
    }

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

    @Config(sdk = [30], qualifiers = "w412dp-h892dp-xhdpi") @Test fun aPhotoIsInTheLargeContent() {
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
        assertEquals(listOf("Host reacted 👍", "Dinner at eight"), n.contentView.open(bench).let { v -> v.said() - v.time()!!.text.toString() })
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

    private val SAID = listOf("A scheduled message was not sent", "Downloading the assistant's model", "This phone was signed out", "Your answer was not sent", "Location sharing has stopped",
        "The others are waiting for you at the table", "The others are waiting for your move", "The others are waiting for your word", "The other one has stopped", "Your location is switched off",
        "Google Drive has to be allowed again", "Your Nextcloud needs its password again", "Your Google Drive is nearly full", "Your backup needs a new code", "Backups are not running", "New contact request")

    // ---- pictures

    private fun every(): List<Pair<String, Notification>> = rule.work { Show.every(bench.graph, b.id) }

    private fun sheet(name: String, night: Boolean, scale: Float = 1f, wide: Int = 380) = sheet(bench, every(), name, night, scale, wide)

    @Test fun picturesByDayAndNight() { sheet("all", false); sheet("all", true) }

    /** What Android leaves: 48 dp for a small content and 88 dp for one that comes down; below Android 12 the content is the whole notification, 92 dp on the oldest. */
    private fun fits(wide: Int) {
        val d = bench.resources.displayMetrics.density
        fun high(v: RemoteViews) = v.open(bench).let { it.measure(View.MeasureSpec.makeMeasureSpec((wide * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); it.measuredHeight / d }
        val (small, down) = if (Build.VERSION.SDK_INT >= 31) 48f to 88f else 92f to 148f
        for ((what, n) in every()) for ((size, v, most) in listOf(Triple("small", n.contentView, small), Triple("coming down", n.headsUpContentView, down), Triple("large", n.bigContentView.takeIf { Build.VERSION.SDK_INT >= 31 }, 252f)))
            if (v != null) assertTrue("$what, $size: ${high(v)} dp", high(v) <= most + 0.5f) else assertTrue("$what, $size: nothing given", size == "large" || Build.VERSION.SDK_INT >= 31 && what in TALKS)
    }
    @Test fun theyFitInTheRoomThatAndroidLeaves() = fits(250)

    /** Large letters take nothing away of what matters: what a reminder reminds of, how far a download is, that something was not sent. */
    private fun saysAll() {
        val all = every().toMap()
        assertEquals(listOf("Host reminds you", "Take the tablets", "Done", "In 10 minutes"), all["reminder"]!!.headsUpContentView.open(bench).said())
        assertEquals(listOf("Host", "Lunch at one?"), all["one message"]!!.contentView.open(bench).let { v -> v.said() - v.time()!!.text.toString() })
        assertEquals(listOf("Sharing your location", "In the chat you chose", "Stop"), all["location"]!!.headsUpContentView.open(bench).said())
        assertTrue(Drawn.name(bench, "Sharing your location", 128, 1, 1.3f)!!.whole)
        for (t in SAID) for (grow in listOf(1.1f, 1.3f)) Drawn.name(bench, t, 128, 2, grow)!!.let { assertTrue("$t: ${it.lines} lines, whole ${it.whole}", it.whole) }
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhoneWithLargeLetters() {
        val r = bench.resources; r.configuration.fontScale = 1.3f; @Suppress("DEPRECATION") r.updateConfiguration(r.configuration, r.displayMetrics)
        saysAll(); fits(200); sheet("small-large-letters", false, 1.3f, 290)
        r.configuration.fontScale = 2f; r.updateConfiguration(r.configuration, r.displayMetrics)
        saysAll(); fits(200); sheet("small-largest-letters", true, 2f, 290)
    }
    /** What the app itself says stands whole where a note is folded or comes down, in what Android builds from it, also with large letters. Names and what people wrote may end in dots. */
    private fun whole(wide: Int) {
        val r = bench.resources; val density = r.displayMetrics.density
        fun cut(v: RemoteViews): List<String> = v.open(bench).let { top ->
            top.measure(View.MeasureSpec.makeMeasureSpec((wide * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); top.layout(0, 0, top.measuredWidth, top.measuredHeight)
            top.all().filterIsInstance<TextView>().filter { t -> t.layout?.let { l -> (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } } == true }.map { it.text.toString() }
        }
        val bad = listOf(1f, 1.3f, 2f).flatMap { scale ->
            r.configuration.fontScale = scale; r.updateConfiguration(r.configuration, r.displayMetrics)
            every().filter { it.first !in TALKS && it.first != "not sent" }.flatMap { (what, n) -> // that one tells what the person had written
                val b = Notification.Builder.recoverBuilder(bench, n)
                listOf("small" to b.createContentView(), "coming down" to b.createHeadsUpContentView()).flatMap { (size, v) -> cut(v).map { "$what, $size, letters x $scale: $it" } }
            }
        }
        assertEquals("Android ${Build.VERSION.SDK_INT}", emptyList<String>(), bad)
    }
    @Config(sdk = [30, 31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun whatTheAppSaysIsNeverCut() = whole(380)
    @Config(sdk = [30, 31, 36], qualifiers = "w320dp-h568dp-xhdpi") @Test fun whatTheAppSaysIsNeverCutOnASmallPhone() = whole(288)

    /** A reaction is said in full wherever that fits, and never cut in the middle; a long name takes no second line in its place. */
    private fun felt(width: Int) {
        for (name in listOf("Host", "Everybody who wants to walk around the lake on Sunday")) {
            val n = notes.base(Notifier.QUIET, name, Notifier.reacted("👍")).brief(Notifier.reacted("👍", whole = false)).build()
            assertTrue("$name: ${n.contentView.open(bench).said()}", (if (width > 340) "Reacted 👍 to your message" else "Reacted 👍") in n.contentView.open(bench).said())
            assertTrue("the large one says it in full", "Reacted 👍 to your message" in n.bigContentView.open(bench).said())
        }
        // Among messages the last line is the reaction.
        val n = notes.base(Notifier.channel(Notifier.MESSAGES, e.settings.value), "Host", "").talk(2).line(null, "Lunch at one?", 4).line(null, Notifier.reacted("👍"), 4, Notifier.reacted("👍", whole = false)).build()
        assertTrue("${n.contentView.open(bench).said()}", n.contentView.open(bench).said().any { it == "Reacted 👍" || width > 340 && it == "Reacted 👍 to your message" })
    }
    @Config(sdk = [31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun aReactionIsSaidInFull() = felt(412)
    @Config(sdk = [31, 36], qualifiers = "w360dp-h740dp-xhdpi") @Test fun aReactionIsSaidInFullOnAUsualPhone() = felt(360)
    @Config(sdk = [31, 36], qualifiers = "w320dp-h568dp-xhdpi") @Test fun aReactionIsShortOnASmallPhone() = felt(320)

    /** The small note says when it came, behind the name: the name ends in dots, the time never, and neither lies over the other, the number or the edge. */
    private fun timed(wide: Int) {
        val r = bench.resources; val density = r.displayMetrics.density; val bad = mutableListOf<String>()
        for (hours in listOf("12", "24")) for (scale in listOf(1f, 1.3f, 2f)) {
            android.provider.Settings.System.putString(bench.contentResolver, android.provider.Settings.System.TIME_12_24, hours)
            r.configuration.fontScale = scale; r.updateConfiguration(r.configuration, r.displayMetrics)
            for ((what, n) in every().filter { it.first in TALKS || it.first == "missed" || it.first == "reaction" }) {
                val top = Notification.Builder.recoverBuilder(bench, n).createContentView().open(bench); val w = (wide * density).toInt()
                top.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); top.layout(0, 0, w, top.measuredHeight)
                fun View.box() = android.graphics.Rect().also { getDrawingRect(it); (top as ViewGroup).offsetDescendantRectToMyCoords(this, it) }
                val here = "$what, $wide dp, letters x $scale, $hours hours"; val time = top.time()
                if (time == null) { if (what in TALKS) bad += "$here: no time"; continue }
                val name = top.all().first { it.id == R.id.woven_name || it.id == R.id.woven_title }.box(); val at = time.box()
                if (!Regex("\\d{1,2}:\\d\\d(\\W?[AP]M)?").matches(time.text)) bad += "$here: \"${time.text}\""
                if (time.layout.getEllipsisCount(0) > 0 || time.layout.getLineWidth(0) > time.width + 1) bad += "$here: the time is cut"
                val line = time.top + time.baseline; val row = (time.parent as View)
                Drawn.name(bench, n.extras.getCharSequence(Notification.EXTRA_TITLE)!!, 300, 1, 1.3f)?.takeIf { it.picture.height == name.height() }?.let { if (kotlin.math.abs(row.height - it.low - line) > 1.5f * density) bad += "$here: name and time stand on two lines" }
                if (name.width() < 30 * density) bad += "$here: ${name.width() / density} dp are left of the name"
                if (name.right > at.left || at.right > w || at.top < name.top - 2 * density || at.bottom > name.bottom + 2 * density) bad += "$here: name $name, time $at"
                top.all().firstOrNull { it.id == R.id.woven_count }?.let { if (it.box().left < at.right) bad += "$here: the number lies over the time" }
            }
        }
        assertEquals("Android ${Build.VERSION.SDK_INT}", emptyList<String>(), bad)
    }
    @Config(sdk = [31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theTimeIsNeverCut() = timed(380)
    @Config(sdk = [31, 36], qualifiers = "w320dp-h568dp-xhdpi") @Test fun theTimeIsNeverCutOnASmallPhone() = timed(288)

    /** Who says the time: ours in the small one only, and nothing where something lasts; up to Android 11 the paper or Android's own line. */
    @Config(sdk = [30, 31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theTimeStandsThereOnce() {
        val all = every().toMap(); val ours = Build.VERSION.SDK_INT >= 31
        for ((what, n) in all) for (v in listOfNotNull(n.bigContentView, n.headsUpContentView)) assertNull(what, v.open(bench).time())
        for (what in listOf("one message", "missed", "reaction", "nothing said")) assertEquals(what, ours, all[what]!!.contentView.open(bench).time() != null)
        for (what in listOf("location", "connection", "download", "sending")) assertNull(what, all[what]!!.contentView.open(bench).time())
        val old = System.currentTimeMillis() - 3 * 86_400_000L
        if (ours) assertTrue("a date after a day", notes.base(Notifier.MISSED, "Missed call", "Host", at = old).build().contentView.open(bench).time()!!.text.none { it == ':' })
    }

    /** Two hours later the night begins or an answer is written, and the note is made anew: it still says when the message came, also the hidden one on a locked screen. */
    @Config(sdk = [31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun aNoteMadeAnewSaysNothingNewer() {
        val at = System.currentTimeMillis() - 2 * 3_600_000L; val n = notes.base(Notifier.MESSAGES, "Host", "Lunch at one?", at = at).build()
        for (v in listOf(n.contentView, n.publicVersion.contentView)) assertEquals(clock(bench, at), v.open(bench).time()!!.text.toString())
    }

    /** A small message opens into the large one that Android draws, with one picture of the face for day and night: ours is the same, so nothing turns from dark to light. */
    @Config(sdk = [31, 36], qualifiers = "w412dp-h892dp-xhdpi") @Test fun theFaceStaysTheSameWhenItOpens() {
        fun face(n: Notification, night: Boolean): Bitmap {
            val c = bench.createConfigurationContext(Configuration(bench.resources.configuration).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
            val v = n.contentView.open(c).all().first { it.id == R.id.woven_face } as android.widget.ImageView
            return (v.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        }
        val all = every().toMap()
        for (what in TALKS) assertTrue(what, face(all[what]!!, false).sameAs(face(all[what]!!, true)))
        assertTrue("a note that is ours in every size keeps its colours of the night", !face(all["missed"]!!, false).sameAs(face(all["missed"]!!, true)))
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

    private companion object {
        val TALKS = setOf("one message", "a long one", "a photo", "a group")
        val BUTTONS = TALKS.associateWith { listOf("reply", "mark as read") } + mapOf("missed" to listOf("call back"), "missed, with a picture" to listOf("call back"), "reminder" to listOf("done", "in 10 minutes"), "location" to listOf("stop"), "download" to listOf("stop"))
    }
}
