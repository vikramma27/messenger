package app.relay

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.MediaDataSource
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Kv
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Repeat
import app.relay.core.Step
import app.relay.core.Unable
import app.relay.core.WakeKind
import app.relay.core.Wakes
import app.relay.core.Woken
import app.relay.core.Yes
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.MorningActivity
import app.relay.ui.Page
import app.relay.ui.WakeLines
import app.relay.ui.explain
import app.relay.ui.listener
import app.relay.work.Bells
import app.relay.work.Loud
import app.relay.work.Morning
import app.relay.work.MorningVoice
import app.relay.work.Mouth
import app.relay.work.PhoneMouth
import app.relay.work.MorningReceiver
import app.relay.work.MorningService
import app.relay.work.Timers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId

/** A wake-up on the phone that rings: asked, agreed to, rung by the phone's alarm clock, answered on the page before the locked screen. */
@RunWith(RobolectricTestRunner::class)
class WakeAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private class Quiet : Loud { override fun start(kind: Int, round: Int, voice: (() -> MediaDataSource)?, quiet: Boolean, alone: Boolean) { played += Triple(kind, round, voice != null); only = alone; on = true }; override fun stop() { on = false } }
    private class Silent(private val there: Boolean = true) : Mouth { override suspend fun say(text: String) { spoken += text }; override suspend fun play(open: () -> MediaDataSource, millis: Long) { spoken += "recording of $millis" }; override fun stop() {}; override suspend fun has(code: String) = there }
    private companion object { val spoken = java.util.concurrent.CopyOnWriteArrayList<String>(); val played = java.util.concurrent.CopyOnWriteArrayList<Triple<Int, Int, Boolean>>(); @Volatile var on = false; @Volatile var only = false }
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    private val notes get() = app.getSystemService(NotificationManager::class.java)
    private val tomorrow = LocalDate.now().plusDays(1)
    private val six = tomorrow.atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private var at = System.currentTimeMillis()

    @Before fun setUp() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true); quietRig(); played.clear(); on = false; at = System.currentTimeMillis(); Morning.clock = { at }; Morning.loud = { Quiet() }; spoken.clear(); MorningVoice.mouth = { Silent() }; Morning.now.value = null
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { app.graph.calls.now.value = null; app.graph.lock.shown.value = false; Morning.clock = System::currentTimeMillis; Morning.loud = ::Bells; MorningVoice.hush(); MorningVoice.mouth = ::PhoneMouth; Morning.now.value = null; Morning.seen = false; runCatching { b.close() }; app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); shadowOf(android.os.Looper.getMainLooper()).idle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. On screen: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    /** The clock of the test stands still, the phone's goes on: between them lies what the test has taken. */
    private fun setFor(t: Long) = alarms.nextAlarmClock?.triggerTime?.let { it - t in 0..60_000 } == true
    private fun mine(id: String) = e.dao.wake(id)!!
    private fun theirs(id: String) = b.e.dao.wake(id)!!
    private fun asked(kind: Int = WakeKind.CALL): String { val id = rule.work { b.e.wakes.ask(app.phone.id, 360, Repeat.ONCE, 0, tomorrow.toEpochDay(), kind, "The train goes at seven") }; waitFor("arrived") { e.dao.wake(id) != null }; return id }
    private fun agreed(): String { val id = asked(); rule.work { e.wakes.agree(id, true); Timers.plan(app, e) }; assertEquals(six, mine(id).next); return id }
    /** The alarm clock strikes. */
    private fun strike(): org.robolectric.android.controller.ServiceController<MorningService> { val s = Robolectric.buildService(MorningService::class.java, Intent(app, MorningService::class.java)).create(); s.startCommand(0, 1); return s }

    @Test fun askedAgreedAndSetOnThePhonesAlarmClock() {
        val id = asked()
        go(Page.Wake(b.id, id)); rule.see("Yes, wake me"); rule.see("The train goes at seven"); rule.shot("wake-1-asked")
        assertNull("nothing is set before the yes", alarms.nextAlarmClock)
        rule.tap("Yes, wake me"); waitFor("agreed") { mine(id).yes == Yes.YES && setFor(six) }
        rule.see("Rings on this phone"); rule.shot("wake-2-agreed"); waitFor("the other one knows") { theirs(id).yes == Yes.YES }
        rule.tap("Do not wake me"); waitFor("taken back") { theirs(id).yes == Yes.NO && alarms.nextAlarmClock == null }
    }

    @Test fun itRingsAndSomebodyIsAwake() {
        val id = agreed(); at = six; val s = strike(); waitFor("rings") { on && mine(id).step == Step.RINGS }
        val x = notes.activeNotifications.first { it.notification.fullScreenIntent != null }; val n = x.notification
        assertTrue("Android opens the page only for a new notification, not for a changed one", x.id != MorningService.PLAIN)
        assertEquals(Notification.CATEGORY_ALARM, n.category); assertEquals("Host wakes you", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("the next round is set at once, should the app be ended", six + Wakes.RING + Wakes.PAUSE, mine(id).next)
        ActivityScenario.launch(MorningActivity::class.java).use {
            rule.see("Host wakes you"); rule.see("The train goes at seven"); rule.shot("wake-3-rings")
            rule.tap("I am coming"); rule.see("Are you awake?"); waitFor("quiet") { !on }; rule.shot("wake-4-awake")
            waitFor("greeted") { spoken.toList() == listOf("Good morning. Host wakes you. The train goes at seven. Are you awake?") }; assertTrue("the answer has its time after the words", mine(id).next > six + Wakes.ANSWER)
            rule.tap("I am awake"); rule.see("Good morning"); rule.see("Are you standing up?"); rule.shot("wake-5-standing"); waitFor("the other one knows") { theirs(id).state == Woken.AWAKE }
            rule.tap("Still lying down"); waitFor("the tune") { on && played.last().first == Bells.UP }; rule.see("One foot on the floor, then the other."); rule.tap("I am up"); waitFor("quiet again") { !on }; rule.shot("wake-5-morning")
            rule.tap("Drink some water"); waitFor("ticked") { mine(id).steps == 1 }; assertEquals("seen by nobody else", 0, theirs(id).steps)
            rule.tap("Start the day"); waitFor("closed") { Morning.now.value == null }
        }
        waitFor("nothing more is set") { alarms.nextAlarmClock == null }; s.destroy()
    }

    private fun titles() = notes.activeNotifications.map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun loud() = notes.activeNotifications.firstOrNull { it.tag == "wc-${b.id}" }?.notification
    /** The app draws its buttons itself; a watch gets the same ones. */
    private fun buttons(n: Notification) = NotificationCompat.WearableExtender(n).actions
    /** I ask Host with "call if nobody answers", and Host agrees. */
    private fun iAsk(): String { val id = rule.work { e.wakes.ask(b.id, 360, Repeat.ONCE, 0, tomorrow.toEpochDay(), text = "The train", call = true) }; waitFor("there") { b.e.dao.wake(id) != null }; rule.work { b.e.wakes.agree(id, true); b.e.wakes.plan(System.currentTimeMillis()) }; waitFor("agreed") { mine(id).yes == Yes.YES && e.dao.wake(id)!!.zone.isNotEmpty() }; return id }

    /** What was recorded goes on after "I am coming", to its end; only then the time for the answer begins. */
    @Test fun theRecordingGoesOnAfterIAmComing() {
        val said = rule.work { b.e.chats.send(app.phone.id, "", listOf(b.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 20_000, wave = "0505") { it.write(ByteArray(3000)) })) }
        waitFor("the voice is here") { e.dao.latest(b.id, 9).flatMap { it.files }.any { it.kind == FileKind.VOICE && it.state == FileState.READY } }
        val id = rule.work { b.e.wakes.ask(app.phone.id, 360, Repeat.ONCE, 0, tomorrow.toEpochDay(), WakeKind.VOICE, "", said, alone = true) }; waitFor("arrived") { e.dao.wake(id) != null }
        rule.work { e.wakes.agree(id, true); Timers.plan(app, e) }; at = six; val s = strike(); waitFor("rings with the voice") { on && played.last().third }; assertTrue("only the voice", only)
        ActivityScenario.launch(MorningActivity::class.java).use { rule.tap("I am coming"); waitFor("the recording goes on") { spoken.toList() == listOf("Good morning. Host wakes you. Are you awake?", "recording of 20000") }; assertTrue("it has its time", mine(id).next >= six + Wakes.ANSWER + 20_000); rule.tap("I am awake"); waitFor("awake") { mine(id).state == Woken.AWAKE } }
        s.destroy()
    }

    /** The same choice while it still rings, with a time of one's own. */
    @Test fun laterCanBeChosenWhileItRings() {
        val id = agreed(); at = six; val s = strike(); waitFor("rings") { on }
        ActivityScenario.launch(MorningActivity::class.java).use { for (t in listOf("5 minutes", "10 minutes", "15 minutes", "Not today")) rule.see(t); rule.shot("wake-10-later"); rule.tap("Other time"); rule.see("20 minutes"); rule.tap("More"); rule.tap("Ring again in 25 minutes"); waitFor("sleeps on") { mine(id).step == Step.NAPS } }
        assertEquals(six + 25 * 60_000, mine(id).next); waitFor("the time is said") { spoken.any { "I ring again at 6:25" in it } }; s.destroy()
    }

    /** Nobody answers: the phone of the one who asked rings for a minute and offers the call. Nothing calls by itself, and it rings once. */
    @Test fun whoWantedToCallIsRung() {
        val id = iAsk(); rule.work { b.e.wakes.ringing(b.e.wakes.due(six).single().id, six); repeat(Wakes.ROUNDS - 1) { b.e.wakes.ringing(id, theirs(id).next) }; at = System.currentTimeMillis(); b.e.tx { put(wake(id)!!.copy(next = at)) }; b.e.wakes.due(at) }
        waitFor("it is told") { titles().contains("Host did not answer the wake-up") }
        // The morning of the test lies in the future: the clock of the word is what counts for "a moment ago".
        val x = mine(id); rule.work { e.tx { put(x.copy(start = LocalDate.now().toEpochDay() - 1, at = 1, stateAt = e.now())); put(Kv("wakeMore/$id", """{"call":true}""".encodeToByteArray())) }; assertTrue(e.wakes.callNow(id, e.now())); assertFalse("once", e.wakes.callNow(id, e.now())); app.graph.notifier.ringFor(e, mine(id), false) }
        val n = loud()!!; assertTrue(n.flags and Notification.FLAG_INSISTENT != 0); assertEquals(60_000L, n.timeoutAfter); assertEquals(listOf("Call now", "Not now"), buttons(n).map { it.title.toString() }); assertNull("no call began", app.graph.calls.now.value)
        app.sendBroadcast(shadowOf(buttons(n)[1].actionIntent).savedIntent); waitFor("quiet") { loud() == null }; assertTrue("the quiet note stays", titles().contains("Host did not answer the wake-up"))
        rule.work { app.graph.notifier.ringFor(e, mine(id), true) }; assertTrue("No word from the phone of Host" in titles()); rule.work { e.chats.change(b.id) { it.copy(locked = true) }; app.graph.notifier.ringFor(e, mine(id), false) }
        assertEquals("a hidden chat: no name and no button that calls", listOf("Not now"), buttons(loud()!!).map { it.title.toString() }); assertTrue("Host" !in loud()!!.extras.toString())
    }

    /** What the one who sleeps reads before saying yes, and the switch of the other one. */
    @Test fun theCallIsNamedBeforeTheYes() {
        val id = rule.work { b.e.wakes.ask(app.phone.id, 360, Repeat.ONCE, 0, tomorrow.toEpochDay(), text = "The train", call = true) }; waitFor("arrived") { e.dao.wake(id) != null }
        go(Page.Wake(b.id, id)); rule.see("Host may call if you do not answer"); rule.shot("wake-11-call-named")
        go(Page.Wake(b.id)); rule.tap("Call if nobody answers"); rule.shot("wake-12-call-switch"); rule.tap("Ask Host"); waitFor("asked") { e.dao.wakesOf(b.id).any { it.maker == app.phone.id } }
        val mine = e.dao.wakesOf(b.id).single { it.maker == app.phone.id }.id; assertTrue(rule.work { e.wakes.more(mine) }.call); waitFor("the other one knows it") { rule.work { b.e.wakes.more(mine) }.call }
    }

    /** Words for the morning without a model: the app's own, about what was typed, and never sent by themselves. */
    @Test fun wordsAreWrittenForMe() {
        go(Page.Wake(b.id)); rule.write("The train goes at seven", "Bus at eight"); rule.tap("Write it for me"); rule.tap("English"); waitFor("written") { "Time to get up. Bus at eight" in rule.words() }; rule.shot("wake-13-written")
        rule.tap("தமிழ்"); waitFor("in Tamil") { rule.words().let { "எழுந்" in it && "Bus at eight" in it && "Time to get up" !in it } }; assertTrue(e.dao.wakesOf(b.id).isEmpty())
        for (l in listOf("en", "ta", "tl")) for (i in 0..9) { assertTrue(WakeLines.of(l, i, "x".repeat(300)).length <= Wakes.TEXT); assertTrue(WakeLines.of(l, i, "").isNotBlank()) }
    }

    @Test fun fiveMinutesMoreByVoice() {
        val was = listener; listener = { _, _, heard -> heard("இன்னும் அஞ்சு நிமிஷம்"); true }
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        try {
            rule.work { e.save { it.copy(wakeBySpeech = true) } }; val id = agreed(); at = six; val s = strike(); waitFor("rings") { on }
            ActivityScenario.launch(MorningActivity::class.java).use { rule.tap("I am coming"); rule.mainClock.advanceTimeBy(1_500); waitFor("sleeps on") { mine(id).step == Step.NAPS } }
            assertEquals(six + 5 * 60_000, mine(id).next); waitFor("set") { alarms.nextAlarmClock?.triggerTime?.let { it - System.currentTimeMillis() in 4 * 60_000..5 * 60_000 } == true }; waitFor("the other one knows") { theirs(id).state == Woken.LATER }; s.destroy()
        } finally { listener = was }
    }

    /** A phone without a voice says so the evening before, and where to get one. */
    @Test fun aMissingVoiceIsNamedTheEveningBefore() {
        MorningVoice.mouth = { Silent(false) }; val id = agreed(); go(Page.Wake(b.id, id)); rule.see("No voice on this phone yet"); rule.shot("wake-9-no-voice"); rule.tap("No voice on this phone yet")
        assertEquals("com.android.settings.TTS_SETTINGS", org.robolectric.Shadows.shadowOf(app).nextStartedActivity?.action)
        rule.tap("It speaks to you"); rule.gone("No voice on this phone yet")
    }

    /** What is read out, and with which voice. Who wants no voice hears none. */
    @Test fun itSpeaksOnlyWhatThePageShows() {
        assertEquals("Good morning. Are you awake?", MorningVoice.greeting(null, "")); assertEquals("Good morning. Host wakes you. Up! Are you awake?", MorningVoice.greeting("Host", "Up! "))
        assertEquals(listOf("Good morning. Host wakes you." to "en", "எழுந்திரு." to "ta", "Are you awake?" to "en"), PhoneMouth.parts("Good morning. Host wakes you. எழுந்திரு. Are you awake?")); assertTrue(PhoneMouth.parts(" ... ").isEmpty())
        rule.work { e.save { it.copy(wakeSpeaks = false) } }; val id = agreed(); at = six; val s = strike(); waitFor("rings") { on }
        ActivityScenario.launch(MorningActivity::class.java).use { rule.tap("I am coming"); rule.tap("5 minutes"); waitFor("sleeps on") { mine(id).step == Step.NAPS } }
        assertTrue(spoken.isEmpty()); s.destroy()
    }

    @Test fun takenBackWhileItRingsItIsQuiet() {
        val id = agreed(); at = six; val s = strike(); waitFor("rings") { on }; rule.work { b.e.wakes.stop(id) }; waitFor("quiet") { !on && Morning.now.value == null }; waitFor("nothing set") { alarms.nextAlarmClock == null }; s.destroy()
    }

    /** The page still stands there from the round before: a banner would only lie over its title. */
    @Test fun noBannerOverThePageThatIsOpen() {
        val id = agreed(); at = six; Morning.seen = true; val s = strike(); waitFor("rings") { on && mine(id).step == Step.RINGS }
        val n = notes.activeNotifications.first { it.id != MorningService.PLAIN && it.notification.category == Notification.CATEGORY_ALARM }.notification
        assertNull(n.fullScreenIntent); assertEquals("Host wakes you", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()); s.destroy()
    }

    /** What the notification may show is what the locked screen shows. */
    @Test fun aHiddenChatGivesNothingAway() {
        val id = asked(); rule.work { e.chats.change(b.id) { it.copy(locked = true) }; e.wakes.agree(id, true); Timers.plan(app, e) }; at = six; val s = strike(); waitFor("rings") { on }
        val n = notes.activeNotifications.map { it.notification }.first { it.fullScreenIntent != null }; assertEquals("Time to wake up", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()); assertTrue("Host" !in n.extras.toString() && "train" !in n.extras.toString()); s.destroy()
    }

    /** Restarted at night and never unlocked: only the time is known. It rings plainly; who says that they are awake is not rung again after unlocking. */
    @Test fun restartedAndStillLockedItRingsAllTheSame() {
        val id = agreed(); val um = shadowOf(app.getSystemService(android.os.UserManager::class.java)); um.setUserUnlocked(false)
        Morning.set(app, null); app.sendBroadcast(Intent(app, MorningReceiver::class.java).setAction(Intent.ACTION_LOCKED_BOOT_COMPLETED)); waitFor("set again") { setFor(six) }
        at = six; val s = strike(); waitFor("rings") { on }; val n = notes.activeNotifications.map { it.notification }.first { it.category == Notification.CATEGORY_ALARM }
        assertEquals("Wake-up", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()); assertTrue("Host" !in n.extras.toString())
        s.withIntent(Intent(app, MorningService::class.java).setAction(Morning.UP)).startCommand(0, 2); waitFor("quiet") { !on }; s.destroy()
        um.setUserUnlocked(true); at = six + 60_000; played.clear(); rule.work { Timers.plan(app, e) }; val t = strike(); waitFor("counts as awake") { mine(id).state == Woken.AWAKE }; assertTrue("and does not ring again", played.isEmpty()); t.destroy()
        waitFor("the other one hears it") { theirs(id).state == Woken.AWAKE }
    }

    @Test fun iAskSomebodyAndHearHowItWent() {
        go(Page.Wake(b.id)); rule.see("Ask Host"); rule.shot("wake-6-ask"); rule.tap("Gentle bells"); rule.tap("Ask Host"); waitFor("asked") { e.dao.wakesOf(b.id).size == 1 }
        val id = e.dao.wakesOf(b.id).single().id; waitFor("there") { b.e.dao.wake(id) != null }; assertEquals(WakeKind.GENTLE, theirs(id).kind)
        rule.work { b.e.wakes.agree(id, true); b.e.wakes.plan(System.currentTimeMillis()) }
        val six = theirs(id).next; assertTrue("the next six o'clock, which before six is today's", six - System.currentTimeMillis() in 1..24 * 3_600_000L + 3_600_000L)
        rule.work { b.e.wakes.ringing(b.e.wakes.due(six).single().id, six); b.e.wakes.awake(id, six) }
        waitFor("the news") { notes.activeNotifications.any { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "Host is awake" } }
        go(Page.Together(b.id)); rule.see("WAKE-UPS"); rule.see("Host was awake at 6:00 AM"); rule.shot("wake-7-list"); go(Page.Talk(b.id)); rule.see("You wake Host"); rule.shot("wake-8-chat")
    }

    /** What keeps the phone from ringing is said to the one who sleeps, and the other one learns that it may not ring. */
    @Test fun whatIsMissingIsNamed() {
        val audio = app.getSystemService(android.media.AudioManager::class.java); audio.setStreamVolume(android.media.AudioManager.STREAM_ALARM, 0, 0)
        assertTrue(Morning.unable(app) and Unable.QUIET != 0); audio.setStreamVolume(android.media.AudioManager.STREAM_ALARM, 3, 0); assertEquals(0, Morning.unable(app) and (Unable.QUIET or Unable.ALARM))
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false); val id = agreed(); assertTrue(Morning.unable(app) and Unable.ALARM != 0)
        waitFor("the other one knows") { theirs(id).flags and Unable.ALARM != 0 }; go(Page.Wake(b.id, id)); rule.see("Allow alarms")
    }

    // ---- the voice, and a phone that is turned

    private fun turn() { rule.activityRule.scenario.recreate(); rule.waitForIdle() }
    private fun recorded() = app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("voice") && it.name.endsWith(".ogg") }
    private fun record() { rule.tap("Your voice"); rule.tap("Record your voice"); rule.see("Recording 0:"); assertTrue("it records", FakeMic.all.last().millis > 0) }
    private fun recording() { shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO); recorded().forEach { it.delete() }; go(Page.Wake(b.id)); record() }
    private fun micIsBack() = waitFor("the microphone is given back") { FakeMic.all.last().millis == 0L }

    /** Turned while it records and after: the recording ends there, waits, and goes with the wake-up. */
    @Test fun aRecordedVoiceStaysWhenThePhoneIsTurned() {
        recording(); turn(); micIsBack(); rule.see("Your voice, 0:02"); turn(); rule.see("Your voice, 0:02"); rule.shot("wake-14-voice-kept"); rule.tap("Ask Host"); waitFor("asked with the voice") { e.dao.wakesOf(b.id).singleOrNull()?.let { it.kind == WakeKind.VOICE && it.voice.isNotEmpty() } == true }
        val said = e.dao.wakesOf(b.id).single().voice; waitFor("it is there") { b.e.dao.latest(app.phone.id, 9).any { x -> x.message.guid == said && x.files.singleOrNull()?.let { it.kind == FileKind.VOICE && it.millis == 2_500L } == true } }; waitFor("nothing readable is left lying") { recorded().isEmpty() }
    }
    /** Time, day, days, kind, words and both switches; also a clock that stands open. */
    @Test fun nothingChosenIsLostWhenThePhoneIsTurned() {
        go(Page.Wake(b.id)); rule.tap("Your voice"); rule.tap("Only your voice"); rule.tap("Your words"); rule.write("Your words", "The bus at"); rule.tap("Call if nobody answers"); rule.tap("Some days"); rule.tap("Sun"); rule.tap("Time"); rule.cord("Hour", 8); turn(); rule.tap("Choose"); rule.see("8:00 AM"); turn()
        rule.see("8:00 AM"); rule.see("The bus at"); rule.tap("Your voice"); assertTrue("the switch stays on", rule.onAllNodes(hasText("Only your voice", substring = true) and isOn()).fetchSemanticsNodes(false).isNotEmpty()); rule.tap("Your words"); rule.tap("Ask Host"); waitFor("asked") { e.dao.wakesOf(b.id).size == 1 }; val x = e.dao.wakesOf(b.id).single()
        assertEquals(480, x.minute); assertEquals(Repeat.WEEKDAYS, x.repeat); assertEquals("Monday to Friday, and Sunday", 0x5f, x.days); assertEquals(WakeKind.WORDS, x.kind); assertEquals("The bus at", x.text); rule.work { e.wakes.more(x.id) }.let { assertTrue(it.call) }
    }
    /** One that was asked for already is changed, and the phone is turned: what was there does not come back over it. */
    @Test fun aChangeStaysWhenThePhoneIsTurned() {
        val id = iAsk(); go(Page.Wake(b.id, id)); rule.see("Save"); rule.write("A few words", "Later today"); rule.tap("Every day"); rule.tap("Call if nobody answers"); rule.tap("Take it back"); rule.see("Take this wake-up back?"); turn(); rule.see("Take this wake-up back?"); rule.tap("Cancel"); rule.see("Later today"); rule.tap("Save")
        waitFor("changed") { mine(id).text == "Later today" }; assertEquals(Repeat.DAILY, mine(id).repeat); assertFalse(rule.work { e.wakes.more(id) }.call)
    }
    /** The page is left, a call comes, the app is left or locked: nobody listens any more. */
    @Test fun theMicrophoneIsGivenBack() {
        recording(); rule.runOnUiThread { app.graph.calls.now.value = Call("c1", b.id, false, false, b.id, "Host", null, e.now(), false) }; micIsBack(); rule.runOnUiThread { app.graph.calls.now.value = null }; rule.see("Your voice, 0:02")
        rule.tap("Your voice, 0:02"); rule.see("Recording 0:"); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); assertEquals("the app is left", 0L, FakeMic.all.last().millis); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.see("Your voice, 0:02")
        rule.tap("Your voice, 0:02"); rule.see("Recording 0:"); app.graph.lock.shown.value = true; rule.gone("Ask Host"); micIsBack(); app.graph.lock.shown.value = false; rule.see("Your voice, 0:02")
        rule.tap("Your voice, 0:02"); rule.see("Recording 0:"); rule.tap("Gentle bells"); micIsBack(); rule.tap("Your voice"); rule.see("Your voice, 0:02"); rule.tap("Your voice, 0:02"); rule.see("Recording 0:")
        rule.tap("Back"); micIsBack(); waitFor("nothing is kept of it") { recorded().isEmpty() }
    }
    /** It cannot be asked for: the recording is still there, and does not go to the chat twice. */
    @Test fun aVoiceThatCouldNotBeAskedWithIsNotLost() {
        val all = (0 until Wakes.MOST).map { i -> rule.work { e.wakes.ask(b.id, 360 + i, Repeat.ONCE, 0, tomorrow.toEpochDay()) } }; recording(); rule.tap("Recording"); rule.see("Your voice, 0:02"); rule.tap("Ask Host"); rule.see("as many wake-ups here"); rule.see("Your voice, 0:02"); turn()
        rule.work { e.wakes.stop(all.first()) }; rule.tap("Ask Host"); waitFor("asked") { e.dao.wakesOf(b.id).any { it.kind == WakeKind.VOICE } }; assertEquals("once in the chat", 1, e.dao.latest(b.id, 50).flatMap { it.files }.count { it.kind == FileKind.VOICE })
    }

    /** What a person reads when it does not go: about wake-ups, not about groups. */
    @Test fun elevenAreTooManyAndItSaysSo() {
        repeat(Wakes.MOST) { i -> rule.work { e.wakes.ask(b.id, 360 + i, Repeat.ONCE, 0, tomorrow.toEpochDay()) } }
        val x = runCatching { rule.work { e.wakes.ask(b.id, 420, Repeat.ONCE, 0, tomorrow.toEpochDay()) } }.exceptionOrNull(); assertTrue(explain(x!!), "wake-ups" in explain(x))
    }

    /** Android refuses a buffer that ends in the middle of a sample: then the page stood there and nothing rang. */
    @Test fun androidTakesTheBells() {
        for (least in listOf(-2, 0, 3_528, 11_025, 40_001)) { val n = Bells.room(least); assertEquals(0, n % 2); assertTrue(n >= maxOf(least, Bells.RATE)) }
        Bells(app).track().release()
    }
    /** The bells begin softly and never break the sound; the last round begins with all. */
    @Test fun theBellsGrow() {
        fun peak(round: Int, second: Int, kind: Int): Int { val x = ShortArray(Bells.RATE); Bells.fill(x, second.toLong() * Bells.RATE, kind, round, 1f); return x.maxOf { kotlin.math.abs(it.toInt()) } }
        for (k in listOf(WakeKind.GENTLE, WakeKind.CALL)) { assertTrue(peak(1, 1, k) < 6_000); assertTrue(peak(1, 45, k) > 9_000); assertTrue(peak(3, 0, k) > 9_000); assertTrue("not cut off", peak(3, 50, k) < 32_767) }
        assertNotNull(Bells(app))
    }
}
