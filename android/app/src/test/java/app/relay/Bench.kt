package app.relay

import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.async
import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings.Global
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleInitializer
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.Room
import androidx.startup.InitializationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.WorkManagerTestInitHelper
import app.relay.ai.Assistant
import app.relay.ai.Brain
import app.relay.ai.Catalogue
import app.relay.ai.FileBrain
import app.relay.calls.Calls
import app.relay.calls.Captions
import app.relay.core.Between
import app.relay.core.Engine
import app.relay.core.FolderShelf
import app.relay.core.Phone
import app.relay.core.Vault
import app.relay.core.VaultDb
import app.relay.record.Listen
import app.relay.record.Tape
import app.relay.ui.FreeSets
import app.relay.work.Attics
import app.relay.work.Blomp
import app.relay.work.Dav
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * A test that stands still says where. Three minutes after its app has started, if no other has started since, the place of every thread is
 * written to build/shots/stuck-*.txt (kept with the pictures), and the test is woken up: where it waits, it fails instead of holding up all others.
 */
object Stuck {
    private const val MINUTES = 3L
    private val round = java.util.concurrent.atomic.AtomicInteger()
    fun watch() {
        val mine = round.incrementAndGet()
        val test = Thread.currentThread()
        kotlin.concurrent.thread(isDaemon = true, name = "stuck?") {
            Thread.sleep(MINUTES * 60_000)
            if (round.get() != mine || !test.isAlive) return@thread
            val all = Thread.getAllStackTraces().entries.sortedByDescending { it.key == test }
            val text = all.joinToString("\n\n") { (t, s) -> "${t.name} (${t.state})\n" + s.joinToString("\n") { "    at $it" } }
            File("build/shots").mkdirs()
            File("build/shots/stuck-${System.currentTimeMillis()}.txt").writeText(text)
            test.interrupt()
        }
    }
}

/** The app with the security chip in software and an unencrypted database: Robolectric has neither chip nor SQLCipher. */
class BenchApp : App() {
    lateinit var phone: Phone
    override fun createGraph(): Graph {
        Stuck.watch()
        Global.putFloat(contentResolver, Global.ANIMATOR_DURATION_SCALE, 0f) // no movement: pictures and clicks are the same every time
        // Robolectric does not run the start-up provider as a phone does. Without it the app never knows that it is on screen.
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        Robolectric.buildContentProvider(InitializationProvider::class.java).create()
        aNewProcess(this)
        wakeTheScreen()
        atHome(this)
        phone = Phone("Local User phone", start = false, context = this)
        return BenchGraph(this, phone)
    }
}

/** The stand-in for a phone knows nothing of its networks; the app would take it for a phone abroad, without internet. */
private fun atHome(app: Application) {
    val all = app.getSystemService(ConnectivityManager::class.java)
    for (n in all.allNetworks) shadowOf(all).setNetworkCapabilities(n, ShadowNetworkCapabilities.newInstance().also { c ->
        for (what in listOf(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED, NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) shadowOf(c).addCapability(what)
    })
}

/**
 * Every test is an app started anew. What knows whether the app is on screen lives as long as the process, though, and the start-up
 * provider sets it up only once in it: every test after the first of its class would never hear that the app was left. So it begins afresh.
 */
private var begun = false
private fun aNewProcess(app: Application) {
    if (begun) {
        val owner = ProcessLifecycleOwner.get()
        fun field(name: String) = ProcessLifecycleOwner::class.java.getDeclaredField(name).apply { isAccessible = true }
        for (n in listOf("startedCounter", "resumedCounter")) field(n).setInt(owner, 0)
        for (n in listOf("pauseSent", "stopSent")) field(n).setBoolean(owner, true)
        field("registry").set(owner, LifecycleRegistry(owner)) // the apps of the tests before are gone and hear nothing more
        // Below Android 10 a part of each page tells how it lives. What puts it there is set up once in a process, too, for the first app only.
        if (android.os.Build.VERSION.SDK_INT < 29) (Class.forName("androidx.lifecycle.LifecycleDispatcher").getDeclaredField("initialized").apply { isAccessible = true }.get(null) as java.util.concurrent.atomic.AtomicBoolean).set(false)
        ProcessLifecycleInitializer().create(app)
    }
    begun = true
}

/**
 * Compose hands work for the screen to one dispatcher that lives as long as the process. It remembers that it has asked the main thread
 * for a turn. Robolectric empties the main thread's queue between two tests: if the dispatcher was waiting just then, it waits for ever,
 * and every list of messages in the tests after it stays empty. On a phone nobody empties that queue. So each test starts it afresh.
 */
private fun wakeTheScreen() {
    val d = AndroidUiDispatcher.Main[ContinuationInterceptor]!!
    fun field(name: String) = d.javaClass.getDeclaredField(name).apply { isAccessible = true }
    val waiting = field("scheduledTrampolineDispatch").getBoolean(d); val frame = field("scheduledFrameDispatch").getBoolean(d); val queue = field("toRunTrampolined").get(d) as MutableCollection<*>
    if (waiting || frame || queue.isNotEmpty()) println("SCREEN ASLEEP: waiting $waiting, frame $frame, ${queue.size} left over from the test before")
    queue.clear(); field("scheduledTrampolineDispatch").setBoolean(d, false); field("scheduledFrameDispatch").setBoolean(d, false)
}

/** Stands in for Hugging Face; nothing answers here unless a test says so. */
var modelSite = "http://127.0.0.1:9"
/** Stands in for our website with the moving pack of stickers. */
var packSite = "http://127.0.0.1:9/"

open class BenchGraph(app: Application, val phone: Phone, private val studio: FakeStudio = FakeStudio(), val outside: FakeOutside = FakeOutside()) : Graph(app) {
    override val secrets get() = phone.secrets
    override val deviceName get() = phone.name
    override fun openEngine(): Engine = phone.e
    override fun openVault() = Vault(File(phone.root, "vault"), secrets, { name, _ -> Room.databaseBuilder(app, VaultDb::class.java, File(phone.root, name).path).allowMainThreadQueries().build() }, { File(phone.root, it).delete() })
    override val calls by lazy { Calls(this, { studio }, outside, { e, reserve -> outside.asked += reserve; outside.slowly?.invoke(); outside.relays?.invoke(reserve) ?: e.net().turn(reserve) }) { e, to, x, group, ttl, sync -> outside.post?.invoke(to, x) ?: e.express(to, x, group, ttl, sync) } }
    /** Large files meet the other phones of a test here, without a network in between. */
    val between = Between()
    override val cables get() = between
    val reels = RecordShelf(File(phone.root, "recordings"))
    val films = java.util.concurrent.CopyOnWriteArrayList<FakeFilm>()
    /** Every player a recording was opened with. */
    val players = java.util.concurrent.CopyOnWriteArrayList<ReelPlayback>()
    @Volatile var canFilm = true
    /** Every player of a listening room; [roomBroken]: they can play nothing. */
    val roomVoices = java.util.concurrent.CopyOnWriteArrayList<FakeRoomVoice>()
    @Volatile var roomBroken = false
    override fun roomVoice(c: android.content.Context) = FakeRoomVoice().also { it.broken = roomBroken; roomVoices += it }
    override val tape by lazy { Tape(this, reels, ::PlainCoder, { w, time, rests, failed -> if (canFilm) FakeFilm(w, time, rests, failed).also { films += it } else null }, { g -> Listen(g) { _, open -> ReelPlayback(open).also { players += it } } }) }
    /** Understands what a test tells it to, and never a real voice. */
    val ears = FakeEars()
    /** Writes down what a test tells it to. Off, unless a test switches it on. */
    /** A pretended large model, when a test wants one; its file has to be there too. */
    @Volatile var thinks: Brain? = null
    val writer = FakeScribe()
    override val scribe: app.relay.ai.Scribe get() = writer
    @Volatile var tired: String? = null
    override val captions by lazy { Captions(this, ears) { tired } }
    override val freeSets by lazy { FreeSets(app, packSite) }
    /** Google's wake-up signal, played by a test: off unless a test switches it on (then the app behaves as with Google services). */
    override val pusher = FakePush()
    /** The person's Google Drive is a folder of this computer. A test says whether this phone has Google at all. */
    val google = FakeGrant()
    val cloud = FolderShelf(File(phone.root, "cloud"))
    /** Blomp, where a test plays it. The real one is never asked from here. */
    var swift: PlayedSwift? = null
    override val attics by lazy { Attics(app, google, secrets, { cloud }, { w, seen -> Blomp(seen, w.user, w.word, "Wagtongue", (swift ?: error("this test plays no Blomp")).doors(), nap = 1) }, { w, seen -> Dav(seen, w.address, w.user, w.word, "Wagtongue", w.place, nap = 1, plain = true) }) }
    /** How often the app would have ended itself; here that would end the tests. */
    @Volatile var ended = 0
    override fun end() { ended++ }
    /** Without Google's library and without the internet. */
    override val assistant by lazy { Assistant(this, { emptyList() }, { m, f -> thinks ?: FileBrain(app, m, f) }, catalogue = Catalogue(app, modelSite)) }
}

typealias Rule = AndroidComposeTestRule<*, MainActivity>

/** Other phones work while this one keeps drawing, as in life. A blocked main thread would stop the app's own part of the talk. */
fun <T> Rule.work(block: suspend () -> T): T {
    val d = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { block() }
    while (!d.isCompleted) { waitForIdle(); Thread.sleep(20) }
    return kotlinx.coroutines.runBlocking { d.await() }
}

private val touchable = SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }

/** Waits until something with this text or description is on screen. */
fun Rule.see(text: String, seconds: Int = 20): SemanticsNodeInteraction {
    val m = hasText(text, substring = true) or hasContentDescription(text, substring = true)
    try { waitUntil(seconds * 1000L) { onAllNodes(m).fetchSemanticsNodes(false).isNotEmpty() } } catch (x: Throwable) { throw AssertionError("not on screen: \"$text\". There is: ${words()}", x) }
    return onAllNodes(m).onLast()
}

/** Something from outside for the app that is open: a link, or a share. */
fun Rule.arrives(i: Intent) {
    runOnUiThread {
        val began = activity.intent
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(activity, i)
        activity.intent = began // the test knows its activity by the intent it began with, and would wait for ever for this one to close
    }
    waitForIdle()
}

/** Waits until [ok]; says what stood there when it never came. */
fun Rule.holds(what: String, seconds: Int = 20, ok: () -> Boolean) = try { waitUntil(seconds * 1000L) { waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("not so: $what. There is: ${words()}", x) }

fun Rule.gone(text: String, seconds: Int = 20) = waitUntil(seconds * 1000L) { onAllNodes(hasText(text) or hasContentDescription(text)).fetchSemanticsNodes(false).isEmpty() }

/** Taps the last thing that carries exactly this text or description; what lies on top comes last. */
fun Rule.tap(text: String, seconds: Int = 20) {
    val exact = (hasText(text) or hasContentDescription(text)) and touchable
    val loose = (hasText(text, substring = true) or hasContentDescription(text, substring = true)) and touchable
    try { waitUntil(seconds * 1000L) { onAllNodes(loose).fetchSemanticsNodes(false).isNotEmpty() } } catch (x: Throwable) { throw AssertionError("cannot tap \"$text\". There is: ${words()}", x) }
    val n = if (onAllNodes(exact).fetchSemanticsNodes(false).isNotEmpty()) onAllNodes(exact).onLast() else onAllNodes(loose).onLast()
    runCatching { n.performScrollTo() }
    n.performClick()
    waitForIdle()
}

/** Taps, and once more if [then] has not come after five seconds: on a page that still settles a finger can miss. A button that does nothing fails all the same. */
fun Rule.tapFor(text: String, then: String) { tap(text); try { waitUntil(5_000) { then in words() } } catch (_: Throwable) { tap(text); see(then) } }

/** From an open chat to Android's own window for pictures, the way of somebody who does not let the app see the photos. */
fun Rule.toAndroidsPictures() { tap("Attach"); tap("Gallery"); if (!app.relay.ui.Ways.refused(activity, app.relay.ui.Ways.PHOTOS)) tap("Use Android's window") }

fun Rule.write(label: String, text: String) {
    val m = hasSetTextAction() and (hasText(label, substring = true) or hasContentDescription(label, substring = true))
    try { waitUntil(20_000) { onAllNodes(m).fetchSemanticsNodes(false).isNotEmpty() } } catch (x: Throwable) { throw AssertionError("no field \"$label\". There is: ${words()}", x) }
    onAllNodes(m).onLast().performTextReplacement(text)
    waitForIdle()
}

/** Everything readable on screen, for messages and checks. */
fun Rule.words(): String = onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.EditableText)?.text?.let { listOf("[$it]") }.orEmpty() + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().map { "($it)" } }.distinct().joinToString(" | ")

/**
 * What somebody stumbles over who does not see the screen, or whose finger is not exact: something to touch, or to write in, that has no
 * name to be read out, or that is smaller than 24 dp to either side (Compose widens the place that takes the finger to 48 dp by itself).
 */
fun Rule.stumbles(): List<String> = stumblesIn(onAllNodes(touchable or hasSetTextAction()).fetchSemanticsNodes(false))
fun stumblesIn(nodes: List<androidx.compose.ui.semantics.SemanticsNode>): List<String> = nodes.filter { it.size.width > 0 && it.size.height > 0 }.mapNotNull { n ->
    val c = n.config; val dp = n.layoutInfo.density.density
    val name = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ") + c.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } +
        c.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty() + c.getOrNull(SemanticsActions.OnClick)?.label.orEmpty()
    val w = (n.size.width / dp).toInt(); val h = (n.size.height / dp).toInt()
    val at = n.boundsInRoot.let { "at ${(it.left / dp).toInt()},${(it.top / dp).toInt()} dp" }
    val link = c.any { it.key.name == "LinkTestMarker" } // an address inside a text: it is read out with the words around it, and is as high as they are
    if (link) null else if (name.isBlank()) "no name: $w x $h dp $at" else if (w < 24 || h < 24) "small: \"${name.take(40)}\" $w x $h dp $at" else null
}

/** The phone's own bar with the clock, [high] dp high. */
fun Rule.clock(high: Int) {
    runOnUiThread {
        val room = androidx.core.graphics.Insets.of(0, (high * activity.resources.displayMetrics.density).toInt(), 0, 0)
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), androidx.core.view.WindowInsetsCompat.Builder().setInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars(), room).build())
    }
    waitForIdle()
}

/** Android's own three buttons below, [high] dp high; [bare]: only the line for the finger, which nobody has to read or hit. */
fun Rule.buttons(high: Int, bare: Boolean = false) {
    runOnUiThread {
        val room = androidx.core.graphics.Insets.of(0, 0, 0, (high * activity.resources.displayMetrics.density).toInt()); val all = androidx.core.view.WindowInsetsCompat.Type.navigationBars()
        val b = androidx.core.view.WindowInsetsCompat.Builder().setInsets(all, room).setInsets(androidx.core.view.WindowInsetsCompat.Type.tappableElement(), if (bare) androidx.core.graphics.Insets.NONE else room)
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), b.build())
    }
    waitForIdle()
}

/** The keyboard comes up, [high] dp high, or goes with 0. There is none here, so its room is told to the page as Android does it. */
fun Rule.keyboard(high: Int) {
    runOnUiThread {
        val kind = androidx.core.view.WindowInsetsCompat.Type.ime()
        val room = androidx.core.graphics.Insets.of(0, 0, 0, (high * activity.resources.displayMetrics.density).toInt())
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), androidx.core.view.WindowInsetsCompat.Builder().setInsets(kind, room).setVisible(kind, high > 0).build())
    }
    waitForIdle()
}

/** All of what carries [text] is in sight: no edge, no field and no keyboard cuts any of it off. */
fun Rule.whole(text: String): Boolean = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes(false).any { it.size.height > 0 && it.boundsInRoot.height >= it.size.height - 1 }

/** Whether [text] can be read to its end: it is on the page, and no line of it ends in dots. */
fun Rule.uncut(text: String): Boolean {
    val all = onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n -> ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) } }
    return all.isNotEmpty() && all.all { l -> (0 until l.lineCount).none { l.isLineEllipsized(it) } }
}

/**
 * Words that stand crooked: a word or a number broken in two in the middle, or a name on a button that is cut off. A word that is wider than a whole
 * line of its own (a key, an address) may be broken.
 */
fun Rule.crooked(): List<String> = crookedIn(onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false))
fun crookedIn(nodes: List<androidx.compose.ui.semantics.SemanticsNode>): List<String> {
    val seen = LinkedHashSet<String>()
    nodes.forEach { n ->
        if (n.config.getOrNull(SemanticsProperties.EditableText) != null || n.size.width == 0 || n.size.height == 0) return@forEach
        val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laid)
        val l = laid.firstOrNull() ?: return@forEach
        val t = l.layoutInput.text.text
        for (i in 0 until l.lineCount - 1) {
            val at = l.getLineEnd(i)
            if (at <= 0 || at >= t.length || !t[at - 1].isLetterOrDigit() || !t[at].isLetterOrDigit()) continue
            val word = t.substring(0, at).takeLastWhile { it.isLetterOrDigit() } + t.substring(at).takeWhile { it.isLetterOrDigit() }
            if (word.length <= 16) seen += "broken: \"$word\" in \"${t.take(60)}\""
        }
        // A name on a button stands there alone; where more words stand in one key, it is a row with a person's name or a message, and those may be long.
        val key = generateSequence(n) { it.parent }.take(4).firstOrNull { it.config.getOrNull(SemanticsProperties.Role) in listOf(androidx.compose.ui.semantics.Role.Button, androidx.compose.ui.semantics.Role.Tab) }
        fun texts(x: androidx.compose.ui.semantics.SemanticsNode): Int = (if (x.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null) 1 else 0) + x.children.sumOf(::texts)
        if (key != null && texts(key) == 1 && t.length <= 24 && l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1)) seen += "cut off: \"$t\""
    }
    return seen.toList()
}

fun Rule.shot(name: String) { waitForIdle(); captureScreenRoboImage("build/shots/$name.png") }

/** Stands in for Google: whether Play services and the project are there, and this phone's address. */
class FakePush : app.relay.work.Pusher {
    @Volatile override var ready = false
    @Volatile var address: String? = null
    @Volatile var renewed = 0
    override suspend fun address(): String? = address.takeIf { ready }
    /** What Google gives when it is asked for a new one. */
    @Volatile var next: String? = null
    override suspend fun renew() { renewed++; address = next }
}

/** Stands in for Google's page about the person's Drive. */
class FakeGrant : app.relay.work.Grant {
    @Volatile override var possible = false
    /** What Google says next: yes, no, or nobody is reached. */
    @Volatile var says: app.relay.work.Grant.Answer? = app.relay.work.Grant.Answer.Pass("pass")
    /** How often the person chose an account; whose permission was given back. */
    @Volatile var chosen = 0
    @Volatile var back: String? = null
    override suspend fun ask(choose: Boolean): app.relay.work.Grant.Answer { if (choose) chosen++; return says ?: throw java.io.IOException("google") }
    override fun read(said: Intent?) = says!!
    override suspend fun forget(pass: String) = Unit
    override suspend fun giveBack(mail: String) { back = mail }
}

/** The keys of Hushword that are not whole on the glass, or lower than [least] dp; or a word about it when some of the 28 are missing. */
fun halfKeys(keys: List<androidx.compose.ui.semantics.SemanticsNode>, density: Float, least: Float): List<String> {
    fun name(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull().orEmpty()
    val k = keys.filter { name(it).length == 1 && name(it)[0] in 'A'..'Z' || name(it) == "Send the guess" || name(it) == "Delete the last letter" }
    val bad = k.filter { it.boundsInRoot.height < it.size.height - 1 || it.boundsInRoot.width < it.size.width - 1 || it.size.height < least * density - 1 }
        .map { "${name(it)}: ${it.boundsInRoot.height / density} of ${it.size.height / density} dp" }
    return if (k.size == 28) bad else bad + "${k.size} keys of 28"
}

/** One of the two cords of the clock, pulled to a value. The hour counts from 0 to 23, whatever the phone shows. */
fun Rule.cord(name: String, value: Int) {
    val m = hasContentDescription(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
    try { waitUntil(20_000) { onAllNodes(m).fetchSemanticsNodes(false).isNotEmpty() } } catch (x: Throwable) { throw AssertionError("no cord \"$name\". There is: ${words()}", x) }
    runOnUiThread { onAllNodes(m).fetchSemanticsNodes(false).last().config[SemanticsActions.SetProgress].action!!.invoke(value.toFloat()) }
    waitForIdle()
}

/** How a day is called in the calendar. */
fun Rule.dayName(d: java.time.LocalDate): String = app.relay.ui.named("EEEEdMMMMyyyy", d)

/** A day in the open calendar, some months on if need be. Where there is no room for both, the day and the time have a tag each. */
fun Rule.pick(d: java.time.LocalDate) {
    see("Close")
    if (onAllNodes(hasContentDescription("Later month")).fetchSemanticsNodes(false).isEmpty()) tap("Day")
    see("Later month")
    for (i in 0..24) { if (onAllNodes(hasContentDescription(dayName(d), substring = true)).fetchSemanticsNodes(false).isNotEmpty()) break; tap("Later month") }
    tap(dayName(d))
}

fun Rule.pick(d: java.time.LocalDate, hour: Int, minute: Int) {
    pick(d)
    if (onAllNodes(hasContentDescription("Hour")).fetchSemanticsNodes(false).isEmpty()) tap("Time")
    cord("Hour", hour); cord("Minute", minute)
}

/** Another app on the phone whose door [name] takes what comes with [action]. */
fun neighbour(c: android.content.Context, id: String, name: String, action: String, app: String = name, type: String = "*/*", exported: Boolean = true) {
    val pm = org.robolectric.Shadows.shadowOf(c.packageManager); val door = android.content.ComponentName(id, "$id.${name.filter(Char::isLetter)}")
    val home = android.content.pm.ApplicationInfo().apply { packageName = id; nonLocalizedLabel = app; flags = android.content.pm.ApplicationInfo.FLAG_INSTALLED }
    if (runCatching { c.packageManager.getPackageInfo(id, 0) }.isFailure) pm.installPackage(android.content.pm.PackageInfo().apply { packageName = id; applicationInfo = home })
    pm.addOrUpdateActivity(android.content.pm.ActivityInfo().apply { packageName = id; this.name = door.className; nonLocalizedLabel = name; applicationInfo = home; this.exported = exported })
    pm.addIntentFilterForActivity(door, android.content.IntentFilter(action).apply { addCategory(android.content.Intent.CATEGORY_DEFAULT); addDataType(type); if (action == android.content.Intent.ACTION_VIEW) addDataScheme("content") })
}
