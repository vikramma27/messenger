package app.relay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings.System
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.PhoneOutside
import app.relay.core.Bond
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Relay
import app.relay.core.Settings
import app.relay.core.Theme
import app.relay.ui.Page
import app.relay.work.Heard
import app.relay.work.Notifier
import app.relay.work.Rings
import app.relay.work.ShareProvider
import app.relay.work.Softer
import app.relay.work.Tone
import app.relay.work.Volume
import app.relay.work.withTone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList

/** How loud the app is: our own controls, and what Android is really given to play. What a phone does with it is read back in scripts/device/volume.py. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class VolumeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val android get() = app.getSystemService(NotificationManager::class.java)
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private lateinit var relay: Relay
    private val made = CopyOnWriteArrayList<ShadowMediaPlayer>()
    /** What the decoder of the bench was asked for, and what it cannot read. */
    private val read = CopyOnWriteArrayList<Uri>()
    @Volatile private var closed = emptySet<Uri>()

    @Before fun setUp() {
        relay = Relay()
        Softer.decode = { _, u -> read += u; if (u in closed) null else tone(8_000, 4_000) }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(900, 0) }; ShadowMediaPlayer.setCreateListener { _, s -> made += s }
        RingtoneManager.setActualDefaultRingtoneUri(app, RingtoneManager.TYPE_NOTIFICATION, phone(1))
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("No threads yet"); rule.holds("the channels are there") { channels(Notifier.MESSAGES).size == 1 && channels(Notifier.GROUPS).size == 1 }
    }
    @After fun tearDown() { Softer.decode = Softer.usual; ShadowMediaPlayer.resetStaticState(); app.phone.close(); relay.close() }

    private fun tone(rate: Int, frames: Int, channels: Int = 1, level: Short = 10_000) =
        Softer.Pcm(ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.nativeOrder()).also { b -> repeat(frames * channels) { b.putShort(level) } }.array(), rate, channels)
    private fun phone(n: Int) = Uri.parse("content://media/internal/audio/media/$n")
    private fun voice(name: String) = Uri.parse("android.resource://${app.packageName}/raw/$name")
    private fun channels(kind: String) = android.notificationChannels.filter { it.id == kind || it.id.startsWith("$kind.") }
    private fun one(kind: String): NotificationChannel = channels(kind).single()
    private fun loud(percent: Int): String? = rule.work { app.graph.notifier.loud(e, percent) }
    private fun samples(f: ByteArray): List<Int> = ByteBuffer.wrap(f, 44, f.size - 44).slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { s -> List(s.remaining()) { s.get(it).toInt() } }
    /** What Android gets when it opens the address of a channel's sound. */
    private fun played(u: Uri): ByteArray = Robolectric.buildContentProvider(ShareProvider::class.java).create("${app.packageName}.share").get().openFile(u, "r")!!.use { java.io.FileInputStream(it.fileDescriptor).readBytes() }

    // ---- the rule

    @Test fun thePartOfAnEar() {
        assertEquals(listOf(0f, 0.25f, 1f), listOf(0, 50, 100).map(Volume::part)); assertEquals("no way beyond the ends", listOf(0f, 1f), listOf(-5, 180).map(Volume::part))
        assertTrue("every step is louder", (0..99).all { Volume.part(it) < Volume.part(it + 1) })
    }

    @Test fun aQuieterCopyOfASound() {
        val f = Softer.wav(tone(8_000, 400, 2), 0.25f); val b = ByteBuffer.wrap(f).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(f, 0, 4)); assertEquals("WAVEfmt ", String(f, 8, 8)); assertEquals("data", String(f, 36, 4))
        assertEquals("two channels, 8000 a second, 16 bits", listOf(2, 8_000, 16), listOf(b.getShort(22).toInt(), b.getInt(24), b.getShort(34).toInt()))
        assertEquals("the lengths are true", listOf(f.size - 8, f.size - 44), listOf(b.getInt(4), b.getInt(40))); assertEquals(1_600, f.size - 44)
        assertEquals("a quarter of the strength, all along", setOf(2_500), samples(f).toSet())
        assertEquals("0 is silence", setOf(0), samples(Softer.wav(tone(8_000, 400), 0f)).toSet())
        assertEquals("nothing turns over", setOf(-32_768), samples(Softer.wav(tone(8_000, 10, 1, -32_768), 1f)).toSet())
        val long = samples(Softer.wav(tone(1_000, 30_000), 1f)); assertEquals("a whole song is cut after twenty seconds", 20_000, long.size)
        assertEquals("and it fades out there instead of breaking off", listOf(10_000, true), listOf(long[19_000], long.last() < 100))
        assertEquals("a short sound does not fade", 10_000, samples(Softer.wav(tone(8_000, 400), 1f)).last())
        assertEquals("an empty one is a file all the same", 44, Softer.wav(Softer.Pcm(ByteArray(0), 8_000, 1), 1f).size)
    }

    @Test fun theAddressSaysWhatItIs() {
        val odd = Uri.parse("content://media/external/audio/media/77?title=Bell%20%C3%A9%2F%2B&canonical=1")
        for (u in listOf(voice("v_loom"), phone(3), odd)) {
            val soft = Softer.at(app, u, 40)!!
            assertTrue(Softer.isCopy(soft)); assertEquals("it leads back to the sound", u, Softer.source(soft)); assertEquals("also as words", u, Softer.source(Uri.parse(soft.toString())))
            assertNotEquals("another loudness, another address", soft, Softer.at(app, u, 45)); assertEquals(soft, Softer.at(app, u, 40))
            assertEquals("at 100 it is the sound itself", u, Softer.at(app, u, 100)); assertEquals("a copy of a copy never comes", u, Softer.source(u))
        }
        assertNull("what is silent stays silent", Softer.at(app, null, 40))
        val a = Softer.at(app, System.DEFAULT_NOTIFICATION_URI, 40); RingtoneManager.setActualDefaultRingtoneUri(app, RingtoneManager.TYPE_NOTIFICATION, phone(2))
        assertNotEquals("the phone has another sound now", a, Softer.at(app, System.DEFAULT_NOTIFICATION_URI, 40))
        for (bad in listOf("content://${app.packageName}.share/quiet/40", "content://${app.packageName}.share/quiet/140/0/YQ", "content://${app.packageName}.share/camera/a.jpg", "file:///quiet/40/0/YQ")) assertFalse(bad, Softer.isCopy(Uri.parse(bad)))
    }

    // ---- what Android gets

    /** Nobody who never touches the control gets anything new: the same channels, the same sounds. */
    @Test fun nothingChangesBeforeSomethingIsMoved() {
        assertEquals(listOf("messages.0", "groups.0", "games", "missed", "remind"), listOf(Notifier.MESSAGES, Notifier.GROUPS, Notifier.GAMES, Notifier.MISSED, Notifier.REMIND).map { one(it).id })
        assertEquals(voice("v_loom"), one(Notifier.MESSAGES).sound); assertEquals(voice("turn"), one(Notifier.GAMES).sound)
        assertTrue(android.notificationChannels.none { Softer.isCopy(it.sound) }); assertEquals("nothing was decoded", 0, read.size)
        assertNull(loud(100)); assertEquals("the same loudness again is no change", 0, e.settings.value.loudRound)
    }

    @Test fun everyNotificationGetsAQuieterSound() {
        one(Notifier.MESSAGES).apply { importance = NotificationManager.IMPORTANCE_LOW; vibrationPattern = longArrayOf(0, 90, 60, 90); setShowBadge(false) }
        app.graph.notifier.reminds()
        assertNull(loud(50))
        for (k in listOf(Notifier.MESSAGES, Notifier.GROUPS, Notifier.GAMES, Notifier.MISSED, Notifier.REMIND, Rings.CHANNEL)) {
            val n = one(k); assertEquals("$k: where the app shows it", Notifier.channel(k, e.settings.value), n.id); assertTrue("$k: a copy", Softer.isCopy(n.sound))
            assertEquals("$k: a quarter of the strength", setOf(2_500), samples(played(n.sound)).toSet())
            assertEquals("$k: at the volume of notifications", AudioAttributes.USAGE_NOTIFICATION, n.audioAttributes.usage)
        }
        assertEquals(voice("v_loom"), Softer.source(one(Notifier.MESSAGES).sound)); assertEquals(voice("turn"), Softer.source(one(Notifier.GAMES).sound)); assertEquals(System.DEFAULT_NOTIFICATION_URI, Softer.source(one(Notifier.MISSED).sound))
        one(Notifier.MESSAGES).let { assertEquals("what was set in Android stays", listOf(NotificationManager.IMPORTANCE_LOW, listOf(0L, 90L, 60L, 90L), false), listOf(it.importance, it.vibrationPattern.toList(), it.canShowBadge())) }
        assertTrue("silent ones stay as they are", listOf("quiet", "ongoing", "connection", "calls").all { android.getNotificationChannel(it) != null })
        assertNull(loud(0)); assertEquals("0 is a sound without a sound: a phone that only vibrates still does", setOf(0), samples(played(one(Notifier.MESSAGES).sound)).toSet())
        assertNull(loud(100)); assertEquals("and back to the sound itself", voice("v_loom"), one(Notifier.MESSAGES).sound); assertEquals(voice("turn"), one(Notifier.GAMES).sound)
        assertEquals("a phone full of old copies helps nobody", 0, java.io.File(app.noBackupFilesDir, "quiet").list().orEmpty().size)
    }

    /** Whoever picked another sound on Android's own page keeps it, quieter; the app's page goes on saying so. */
    @Test fun aSoundChosenInAndroidStaysChosen() {
        android.getNotificationChannel("messages.0").setSound(phone(5), null)
        assertTrue(app.graph.notifier.changed(Notifier.MESSAGES, e.settings.value))
        assertNull(loud(50)); assertEquals(phone(5), Softer.source(one(Notifier.MESSAGES).sound)); assertTrue(app.graph.notifier.changed(Notifier.MESSAGES, e.settings.value))
        rule.work { e.save { it.withTone(Notifier.MESSAGES, "rain") } }
        rule.holds("until one is chosen in the app") { channels(Notifier.MESSAGES).singleOrNull()?.sound?.let { Softer.isCopy(it) && Softer.source(it) == voice("v_rain") } == true }
        assertFalse(app.graph.notifier.changed(Notifier.MESSAGES, e.settings.value))
    }

    @Test fun silentStaysSilent() {
        rule.work { e.save { it.withTone(Notifier.MESSAGES, Tone.SILENT) } }; rule.holds("silent") { channels(Notifier.MESSAGES).singleOrNull()?.let { it.sound == null } == true }
        assertNull(loud(50)); assertNull(one(Notifier.MESSAGES).sound); assertTrue(Softer.isCopy(one(Notifier.GROUPS).sound))
    }

    /** Nothing half: a sound that cannot be made quieter leaves everything as it was, and the person hears why. */
    @Test fun whatCannotBeMadeQuieterIsSaid() {
        rule.work { e.save { it.withTone(Notifier.GROUPS, "glass") } }; rule.holds("glass") { channels(Notifier.GROUPS).singleOrNull()?.sound == voice("v_glass") }
        closed = setOf(voice("v_glass"))
        assertEquals("The sound for groups cannot be made quieter. Choose another one under Sounds.", loud(50))
        assertEquals(100 to 0, e.settings.value.run { messageLoud to loudRound }); assertEquals(voice("v_loom"), one(Notifier.MESSAGES).sound)
        closed = setOf(voice("v_glass"), voice("v_loom")); assertEquals("There is no room on this phone for a quieter sound.", loud(45))
        closed = emptySet(); assertNull(loud(50)); assertEquals(50, e.settings.value.messageLoud)
        // Later, a sound of a game that cannot be read: the voice of the app stands in, as quiet as it should be.
        closed = setOf(voice("turn")); assertNull(loud(40)); assertEquals(voice("v_loom"), Softer.source(one(Notifier.GAMES).sound))
    }

    @Test fun anotherSoundOfThePhoneIsHeard() {
        assertNull(loud(50)); val was = one(Notifier.MISSED); val round = e.settings.value.loudRound
        rule.work { app.graph.notifier.lost(e) }; assertEquals("nothing changed, nothing new", round, e.settings.value.loudRound)
        RingtoneManager.setActualDefaultRingtoneUri(app, RingtoneManager.TYPE_NOTIFICATION, phone(9))
        rule.work { app.graph.notifier.lost(e) }
        assertNotEquals("a new copy of the new sound", was.sound, one(Notifier.MISSED).sound); assertEquals(System.DEFAULT_NOTIFICATION_URI, Softer.source(one(Notifier.MISSED).sound)); assertEquals(round + 1, e.settings.value.loudRound)
    }

    @Test fun aChatWithItsOwnSoundToo() {
        val chat = Chat("c1", ChatKind.DIRECT, tone = "pot", toneRound = 1); rule.work { e.tx { put(Contact("c1", "Contact", bond = Bond.FRIEND)); put(chat) } }
        val n = app.graph.notifier
        assertEquals("chat.c1.1", n.channelOf(chat, e.settings.value)); android.getNotificationChannel("chat.c1.1").importance = NotificationManager.IMPORTANCE_DEFAULT
        assertNull(loud(50)); val id = n.channelOf(chat, e.settings.value); val c = android.getNotificationChannel(id)
        assertEquals("one channel, not two", listOf(id), android.notificationChannels.map { it.id }.filter { it.startsWith("chat.c1.") })
        assertEquals(voice("v_pot"), Softer.source(c.sound)); assertTrue(Softer.isCopy(c.sound)); assertEquals(NotificationManager.IMPORTANCE_DEFAULT, c.importance)
        c.setSound(phone(6), null); assertNull(loud(30)); assertEquals("its sound of Android's page stays", phone(6), Softer.source(android.getNotificationChannel(n.channelOf(chat, e.settings.value)).sound))
        assertEquals("another one in the app counts again", voice("v_rain"), Softer.source(android.getNotificationChannel(n.channelOf(chat.copy(tone = "rain", toneRound = 2), e.settings.value)).sound))
        n.dropOwn("c1"); assertTrue(android.notificationChannels.none { it.id.startsWith("chat.c1.") })
    }

    /** The first channel of the reminders from chats rang as an alarm: at the volume of the alarm clock, and also while the phone was on silent. */
    @Test fun remindersAreNoAlarmClock() {
        channels(Rings.CHANNEL).forEach { android.deleteNotificationChannel(it.id) } // the app is new here and already has the right one
        android.createNotificationChannel(NotificationChannel(Rings.CHANNEL, "Reminders from chats", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()); enableVibration(true) })
        app.graph.notifier.reminds(); val n = one(Rings.CHANNEL)
        assertEquals("nudges.n", n.id); assertEquals(AudioAttributes.USAGE_NOTIFICATION, n.audioAttributes.usage); assertEquals("what the person set stays", NotificationManager.IMPORTANCE_DEFAULT, n.importance)
        assertEquals(System.DEFAULT_NOTIFICATION_URI, n.sound); assertTrue(n.shouldVibrate()); assertTrue(app.graph.notifier.allowed(Rings.CHANNEL))
        n.importance = NotificationManager.IMPORTANCE_NONE; assertFalse("switched off is switched off", app.graph.notifier.allowed(Rings.CHANNEL))
    }

    /** Android opens the copy by its address alone, also when the file is gone; nothing else is lent there, and nobody writes. */
    @Test fun theCopyIsThereWhenAndroidAsks() {
        val u = Softer.at(app, voice("v_rain"), 50)!!; assertEquals(setOf(2_500), samples(played(u)).toSet())
        java.io.File(app.noBackupFilesDir, "quiet").deleteRecursively(); assertEquals("made again", setOf(2_500), samples(played(u)).toSet())
        val p = Robolectric.buildContentProvider(ShareProvider::class.java).create("${app.packageName}.share").get()
        assertTrue(runCatching { p.openFile(u, "rw") }.exceptionOrNull() is SecurityException)
        closed = setOf(voice("v_pot")); assertTrue(runCatching { p.openFile(Softer.at(app, voice("v_pot"), 50)!!, "r") }.exceptionOrNull() is FileNotFoundException)
        p.query(u, arrayOf("_id", "title"), null, null, null)!!.use { assertTrue(it.moveToFirst()); assertEquals("Rain", it.getString(1)) }
        assertEquals("audio/x-wav", p.getType(u))
    }

    // ---- ringing and effects

    @Test fun ringingFollowsItsControl() {
        fun rings(percent: Int): ShadowMediaPlayer? { rule.work { e.save { it.copy(ringLoud = percent) } }; made.clear(); rule.runOnUiThread { PhoneOutside(app.graph).sing() }; return made.lastOrNull()?.takeIf { it.isReallyPlaying } }
        assertEquals(1f, rings(100)!!.leftVolume, 0f); assertEquals(0.25f, rings(50)!!.leftVolume, 0f); assertNull("silent; it still shakes", rings(0))
    }

    @Test fun effectsAreSilentWithThePhone() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; assertEquals(1f, Volume.effects(app)); rule.work { e.save { it.copy(effectLoud = 50) } }; assertEquals(0.25f, Volume.effects(app))
        for (m in listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE)) { audio.ringerMode = m; assertEquals(0f, Volume.effects(app)) }
    }

    @Test fun thePhoneSaysWhyNothingIsHeard() {
        for (m in listOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_RING, AudioManager.STREAM_MUSIC, AudioManager.STREAM_VOICE_CALL)) audio.setStreamVolume(m, 3, 0)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; android.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        assertEquals(listOf(null, null, null, null), Heard.entries.map { it.hushed(app) })
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT; val silent = "Your phone is on silent."; assertEquals("a call is still heard", listOf(silent, silent, null, silent), Heard.entries.map { it.hushed(app) })
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE; assertEquals("Your phone is on silent and only vibrates.", Heard.RING.hushed(app))
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0); assertEquals("The notification volume of your phone is at zero.", Heard.MESSAGES.hushed(app)); assertNull(Heard.RING.hushed(app))
        android.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); assertTrue("Do not disturb" in Heard.MESSAGES.hushed(app)!! && "Do not disturb" in Heard.RING.hushed(app)!!); assertNull("a game is no notification", Heard.EFFECTS.hushed(app))
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT; assertTrue("Android calls itself silent then, too: the switch that did it is named", "Do not disturb" in Heard.MESSAGES.hushed(app)!!)
    }

    // ---- the page

    private fun page() { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Settings("volume")) }; rule.see("Sound effects") }
    private fun bead(name: String) = rule.onNode(hasContentDescription(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
    private fun move(name: String, to: Float) { bead(name).performScrollTo(); bead(name).performSemanticsAction(SemanticsActions.SetProgress) { it(to) }; rule.waitForIdle() }
    private fun says(name: String) = bead(name).fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    @Test fun fourControlsByTouch() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; page()
        assertEquals(List(4) { "100 of 100" }, listOf("Messages", "Ringing", "Voices in a call", "Sound effects").map(::says))
        for ((name, usage) in listOf("Messages" to AudioAttributes.USAGE_NOTIFICATION, "Ringing" to AudioAttributes.USAGE_NOTIFICATION_RINGTONE, "Voices in a call" to AudioAttributes.USAGE_VOICE_COMMUNICATION, "Sound effects" to AudioAttributes.USAGE_GAME)) {
            made.clear(); move(name, 50f)
            rule.holds("$name: an example at the new loudness") { made.any { it.leftVolume == 0.25f && it.audioAttributes?.usage == usage } }
            assertEquals("50 of 100", says(name))
        }
        rule.holds("kept") { e.settings.value.run { listOf(messageLoud, ringLoud, voiceLoud, effectLoud) } == listOf(50, 50, 50, 50) }
        rule.holds("Android has the quieter sound") { Softer.isCopy(one(Notifier.MESSAGES).sound) }
        move("Ringing", 0f); rule.see("Calls still shake the phone and fill the screen."); assertEquals("Silent", says("Ringing"))
        rule.runOnUiThread { assertEquals("the keys at the side change what was touched last", AudioManager.STREAM_RING, rule.activity.volumeControlStream); rule.activity.nav!!.back() }
        rule.holds("and the media again on every other page") { rule.activity.volumeControlStream == AudioManager.USE_DEFAULT_STREAM_TYPE }
        assertEquals(emptyList<String>(), rule.stumbles())
    }

    /** Found on Android 16: only the first movement on a page was kept. */
    @Test fun everyMovementCounts() {
        page()
        for (to in listOf(60, 30, 0, 30, 100)) for ((name, now) in listOf<Pair<String, () -> Int>>("Messages" to { e.settings.value.messageLoud }, "Ringing" to { e.settings.value.ringLoud })) {
            move(name, to.toFloat()); rule.holds("$name at $to is kept") { now() == to }
        }
        assertFalse(Softer.isCopy(one(Notifier.MESSAGES).sound))
    }

    @Test fun whatDidNotWorkGoesBack() {
        page(); closed = setOf(voice("v_loom")); move("Messages", 30f)
        rule.see("There is no room on this phone for a quieter sound."); rule.holds("the bead is back") { says("Messages") == "100 of 100" }
    }

    /** The word comes and goes with the phone while the page is open. */
    @Test fun theWordAboutThePhone() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; page(); assertFalse("on silent" in rule.words())
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT; app.sendBroadcast(Intent(AudioManager.RINGER_MODE_CHANGED_ACTION)); rule.see("Your phone is on silent.")
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; app.sendBroadcast(Intent(AudioManager.RINGER_MODE_CHANGED_ACTION)); rule.holds("gone again") { "on silent" !in rule.words() }
    }
    /** Below Android 13 the page listens to the phone in another way. */
    @Config(sdk = [28]) @Test fun theWordAboutAnOlderPhone() = theWordAboutThePhone()

    /** A voice is heard on the page of the sounds as it will be with a message: with its volume and its control. It played like music before, at the media volume. */
    @Test fun aSoundIsTriedAsItWillBe() {
        rule.work { e.save { it.copy(messageLoud = 50) } }; audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Sounds(Notifier.MESSAGES)) }; rule.see("Loom is in use"); made.clear()
        rule.tap("The phone's sound"); rule.holds("as a notification") { made.any { it.leftVolume == 0.25f && it.audioAttributes?.usage == AudioAttributes.USAGE_NOTIFICATION } }
    }

    private fun looks(name: String, theme: Int, silent: Boolean = false) {
        rule.work { e.save { it.copy(theme = theme, messageLoud = 60, ringLoud = 100, voiceLoud = 85, effectLoud = 0) } }
        if (silent) audio.ringerMode = AudioManager.RINGER_MODE_SILENT else audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        page(); rule.shot("volume/$name"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
        rule.onNode(androidx.compose.ui.test.hasText("Your phone's own volumes", substring = true)).performScrollTo(); rule.shot("volume/$name-end")
    }
    @Test fun looksByDay() = looks("day", Theme.LIGHT)
    @Test fun looksByNight() = looks("night", Theme.DARK, silent = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large", Theme.LIGHT, silent = true)
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun looksOnATablet() = looks("tablet", Theme.DARK)

    @Test fun oldSettingsKnowNothingOfIt() {
        val s = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Settings.serializer(), """{"messageTone":"rain","messageRound":3}""")
        assertEquals(listOf(100, 100, 100, 100, 0), listOf(s.messageLoud, s.ringLoud, s.voiceLoud, s.effectLoud, s.loudRound)); assertEquals("messages.3", Notifier.channel(Notifier.MESSAGES, s))
        assertEquals("messages.3.2", Notifier.channel(Notifier.MESSAGES, s.copy(loudRound = 2))); assertEquals("quiet", Notifier.channel(Notifier.QUIET, s.copy(loudRound = 2)))
    }
}
