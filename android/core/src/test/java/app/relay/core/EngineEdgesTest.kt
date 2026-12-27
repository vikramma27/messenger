package app.relay.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZoneId

/** What lies under the pages, at its limits: a full phone, a busy service, words changed at the wrong moment, and an app of somebody else's that sends what this one never would. */
@RunWith(RobolectricTestRunner::class)
class EngineEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun phone(name: String) = Phone(name).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); quiet(a, b); return a to b }
    private suspend fun quiet(vararg all: Phone) = all.forEach { p -> until("nothing waits on ${p.name}") { p.e.dao.outboxFlow().first() == 0 } }
    private suspend fun Phone.photo(n: Int = 5_000) = e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(n) { x -> (x * 7).toByte() }) }
    private fun Phone.count(sql: String) = e.db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    /** Something as another app could send it. */
    private suspend fun Phone.sends(body: Content, to: Phone, guid: String = newId(), group: String? = null) = e.tx { with(e) { post(body, listOf(to.id), guid, group, wire = newId()) } }

    /** Nothing more fits into the database of this phone, as when its storage is full; or it does again. */
    private fun Phone.full(on: Boolean) = e.db.runInTransaction {
        e.db.openHelper.writableDatabase.query("PRAGMA max_page_count=" + if (on) 1 else 1_000_000).use { it.moveToFirst() }
    }
    private suspend fun link(a: Phone, n: Phone) = coroutineScope {
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await()
    }

    // ---- a full phone

    @Test fun aMessageThatComesToAFullPhoneIsNotLost() = runBlocking {
        val (a, b) = pair()
        val long = "a long message ".repeat(600)
        b.full(true)
        val g = a.e.chats.send(b.id, long)
        delay(4_000)
        assertNull("there is no room for it", b.e.dao.message(g))
        b.full(false); b.e.kick()
        until("it comes once there is room", 40) { b.e.dao.message(g)?.body == long }
        until("and only now the other side hears that it is there") { a.e.dao.message(g)!!.state in listOf(SendState.DELIVERED, SendState.READ) }
        val h = a.e.chats.send(b.id, "and it goes on")
        until("as before") { b.e.dao.message(h) != null }
    }

    /** The new phone is full when its chats come: it does not take in new messages without knowing the people, and nothing is lost. */
    @Test fun aFullPhoneThatIsBeingLinkedGetsItsChatsLater() = runBlocking {
        val (a, b) = pair()
        repeat(60) { a.e.chats.send(b.id, "$it " + newId().repeat(80)) }
        quiet(a)
        val n = phone("Tablet")
        n.e.account.beforeHandOver = { n.full(true) }
        link(a, n)
        assertNotNull("it belongs to the account", n.e.me.value)
        val g = b.e.chats.send(a.id, "while it was full")
        until("on the first phone") { a.e.dao.message(g) != null }
        delay(2_000)
        assertNull(n.e.dao.message(g))
        n.e.account.beforeHandOver = {}; n.full(false); n.e.kick()
        until("the chats", 40) { n.text(b.id).size == 61 }
        assertEquals("while it was full", n.e.dao.message(g)?.body)
    }

    // ---- files that are nowhere else

    @Test fun aFileInMyNotesIsNotFreedWhileItIsNowhereElse() = runBlocking {
        val a = person("Host")
        val g = a.e.chats.send(a.id, "for me", listOf(a.photo()))
        until("kept") { a.e.dao.message(g)!!.state != SendState.WAITING && a.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        assertEquals(0L, a.e.media.free(a.e.dao.files(g)))
        a.e.dao.files(g).single().let { assertEquals(FileState.READY, it.state); assertTrue(a.e.files.file(it.path!!).exists()) }
        val n = phone("Tablet"); link(a, n)
        until("the other phone has it", 40) { n.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        until("and this one knows", 40) { a.e.account.others.first().isEmpty() && a.e.tx { devices(a.id).isNotEmpty() } }
        assertTrue("now it can go", a.e.media.free(a.e.dao.files(g)) > 0)
    }

    private suspend fun Phone.once() = e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(ByteArray(3_000) { 7 }) }

    @Test fun aPhotoToBeSeenOnceIsSeenOnceOnAllPhonesTogether() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c); befriend(b, c)
        val n = phone("Tablet"); link(b, n); n.online()
        val group = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("everybody is in it") { listOf(b, n, c).all { it.e.dao.chat(group) != null } }
        for (chat in listOf(b.id, group)) {
            val g = a.e.chats.send(chat, "", listOf(a.once()))
            until("on both phones") { listOf(b, n).all { it.e.dao.files(g).isNotEmpty() } }
            for (p in listOf(b, n)) assertEquals(FileState.READY, p.e.media.fetch(p.e.dao.files(g).single().id))
            val there = n.e.dao.files(g).single()
            assertNotNull(b.e.media.lookOnce(b.e.dao.files(g).single()))
            until("the tablet lets go of it") { n.e.dao.files(g).single().let { it.opened && it.state == FileState.GONE && it.path == null } }
            assertNull(n.e.media.lookOnce(there))
            until("the sender reads Opened") { a.e.dao.files(g).single().opened }
        }
    }

    /** It is still on its way to the tablet while it is opened, and burned, on the phone. */
    @Test fun aPhotoToBeSeenOnceIsNotReadableAgainOnTheOtherPhone() = runBlocking {
        val (a, b) = pair()
        val n = phone("Tablet"); link(b, n); n.online()
        val g = a.e.chats.send(b.id, "", listOf(a.once()))
        until("on both phones") { listOf(b, n).all { it.e.dao.files(g).isNotEmpty() } }
        val id = n.e.dao.files(g).single().id
        val at = CompletableDeferred<Unit>(); val go = java.util.concurrent.CountDownLatch(1)
        n.e.media.downloaded = { at.complete(Unit); go.await(30, java.util.concurrent.TimeUnit.SECONDS) }
        val loading = n.e.scope.async { n.e.media.fetch(id) }
        at.await()
        val here = b.e.dao.files(g).single().id
        assertEquals(FileState.READY, b.e.media.fetch(here))
        assertNotNull(b.e.media.lookOnce(b.e.dao.file(here)!!))
        until("the tablet knows") { n.e.dao.file(id)!!.opened }
        go.countDown(); assertEquals(FileState.GONE, loading.await())
        assertNull("nothing went wrong here", n.e.media.whyNow(id))
        n.e.dao.file(id)!!.let { assertEquals(FileState.GONE, it.state); assertNull(it.path); assertEquals("", it.key) }
    }

    // ---- the order of things

    /** The service was busy for the first message only: the second waits behind it, and so does what is changed in the first. */
    @Test fun aBusyServiceDoesNotMixUpTheOrder() = runBlocking {
        val (a, b) = pair()
        for (x in listOf(Refused(500, "internal"), Refused(429, "rate_limited"))) {
            val before = b.text(a.id).size
            var refuse = 1
            a.e.beforeSend = { if (refuse > 0) { refuse--; throw x } }
            val one = a.e.chats.send(b.id, "one")
            until("refused") { refuse == 0 }
            a.e.chats.send(b.id, "two")
            a.e.chats.edit(a.e.dao.message(one)!!, "one, put right")
            until("both are there", 40) { b.text(a.id).size == before + 2 }
            until("with the new words", 40) { b.e.dao.message(one)?.body == "one, put right" }
            assertEquals("in the order they were written", listOf("one, put right", "two"), b.text(a.id).takeLast(2).map { it.body })
            quiet(a)
        }
    }

    /**
     * A message waits for its next try, and the time for that comes while something for somebody else is on its way: it was passed already, and what
     * follows it still goes after it. Else the other phone hears of the change, or that it was deleted, before it has the message, and never minds either.
     */
    @Test fun whatWaitsIsNotOvertakenWhenItsTimeComesMeanwhile() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c); quiet(a, c)
        var refuse = 1
        val go = CompletableDeferred<Unit>()
        a.e.beforeSend = { all ->
            if (all.any { it.to == b.id } && refuse > 0) { refuse--; throw Refused(507, "quota_exceeded") }
            if (all.any { it.to == c.id }) { go.await(); a.moved += 10_000 }
        }
        val one = a.e.chats.send(b.id, "one")
        until("refused, and it waits") { a.count("SELECT COUNT(*) FROM Outbox WHERE tries=1") == 1 }
        val other = a.e.chats.send(c.id, "to somebody else")
        a.e.chats.send(b.id, "two")
        a.e.chats.edit(a.e.dao.message(one)!!, "one, put right")
        go.complete(Unit)
        until("the other one has theirs") { c.e.dao.message(other) != null }
        until("both are there", 40) { b.text(a.id).size == 2 }
        until("with the new words", 20, { "${b.text(a.id).map { it.body }}" }) { b.e.dao.message(one)?.body == "one, put right" }
        assertEquals("in the order they were written", listOf("one, put right", "two"), b.text(a.id).map { it.body })
        quiet(a)
    }

    /** One person's box is full: only what goes to them waits. */
    @Test fun oneFullBoxHoldsUpNobodyElse() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c); quiet(a, c)
        a.e.beforeSend = { all -> if (all.any { it.to == b.id }) throw Refused(507, "quota_exceeded") }
        a.e.chats.send(b.id, "one"); a.e.chats.send(b.id, "two")
        val g = a.e.chats.send(c.id, "to somebody else")
        until("it goes at once", 10) { c.e.dao.message(g) != null }
        a.e.beforeSend = {}
        until("then the others, in order", 40) { b.text(a.id).map { it.body } == listOf("one", "two") }
    }

    @Test fun wordsChangedWhileThePhotoGoesUpReachTheOthers() = runBlocking {
        val (a, b) = pair()
        val go = CompletableDeferred<Unit>(); val at = CompletableDeferred<Unit>()
        a.e.media.beforeUpload = { at.complete(Unit); go.await() }
        val g = a.e.chats.send(b.id, "the see", listOf(a.photo()))
        at.await()
        a.e.chats.edit(a.e.dao.message(g)!!, "the sea")
        delay(1_000)
        go.complete(Unit)
        until("the photo comes") { b.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        delay(1_000)
        assertEquals("the sea", a.e.dao.message(g)!!.body)
        assertEquals("the sea", b.e.dao.message(g)!!.body)
        // Once it is there, a change is a change, and says so.
        a.e.chats.edit(a.e.dao.message(g)!!, "the open sea")
        until("changed") { b.e.dao.message(g)!!.let { it.body == "the open sea" && it.edited > 0 } }
    }

    @Test fun ofTwoQuickProfileChangesTheNewerOneStays() = runBlocking {
        val (a, b) = pair()
        val go = CompletableDeferred<Unit>(); val at = CompletableDeferred<Unit>()
        a.e.media.beforeUpload = { at.complete(Unit); go.await() }
        a.e.account.setProfile("Hots", "", a.photo())
        at.await()
        a.e.account.setProfile("Host at home", "")
        delay(1_500)
        go.complete(Unit)
        until("the picture and the name", 30) { b.e.dao.contact(a.id)!!.let { it.avatar != null && it.name == "Host at home" } }
        quiet(a); delay(1_500)
        assertEquals("Host at home", b.e.dao.contact(a.id)!!.name)
        assertNotNull("who meets this person later gets the picture too", a.e.need().avatar)
    }

    @Test fun aPictureTakenAwayBeforeItWentIsNotSeen() = runBlocking {
        val (a, b) = pair()
        val go = CompletableDeferred<Unit>(); val at = CompletableDeferred<Unit>()
        a.e.media.beforeUpload = { at.complete(Unit); go.await() }
        a.e.account.setProfile("Host", "", a.photo())
        at.await()
        a.e.account.setProfile("Host", "no picture", dropPicture = true)
        delay(1_000)
        go.complete(Unit)
        until("the words") { b.e.dao.contact(a.id)!!.about == "no picture" }
        quiet(a); delay(2_000)
        assertNull(b.e.dao.contact(a.id)!!.avatar)
        assertNull(a.e.need().avatar); assertNull(a.e.need().picture)
    }

    /**
     * A change of a group has a time that may lie some milliseconds ahead. When somebody left in that very millisecond, the others did
     * not note it, and whoever left could not be added again: their phone took the admin for one who had not heard of it.
     */
    @Test fun whoLeavesInTheVeryMomentOfAChangeCanBeAddedAgain() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c)
        val group = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("everybody is in it") { b.e.dao.chat(group) != null && c.e.dao.chat(group) != null }
        a.e.chats.editGroup(group, "Family", "")
        until("the new name") { c.e.dao.chat(group)!!.title == "Family" }
        quiet(a, c)
        // The service's time of the leaving is the time of the last change: said by hand, for in life it is rare.
        c.e.beforeSend = { throw java.io.IOException("told by hand") }
        c.e.chats.leave(group)
        a.e.tx { with(a.e.chats) { repeat(2) { memberLeft(group, c.id, newId(), known(group).filter { it.by == a.id }.last().rev) } } }
        assertFalse(c.id in a.e.tx { members(group) })
        assertEquals("noted once", 1, a.e.tx { with(a.e.chats) { known(group) } }.count { it.by == c.id })
        a.e.chats.addPeople(group, listOf(c.id))
        until("back in the group") { c.e.dao.chat(group)?.left == false }
    }

    // ---- what another app could send

    @Test fun anotherAppCannotReachWhatIsNotItsOwn() = runBlocking {
        val (a, b) = pair()
        val ref = FileRef(FileKind.IMAGE, "image/png", 10, "blob", newId() + newId(), newId())
        // The stickers of this person are kept under a name of the app's own.
        a.e.tx { add(FileRow(message = SHELF, kind = FileKind.IMAGE, mime = "image/webp", size = 1, key = "k", hash = "h", name = "h", state = FileState.READY)) }
        b.sends(Text("", listOf(ref)), a, SHELF)
        b.sends(Delete(SHELF), a)
        // A status that takes the name of a message this person sent.
        val g = a.e.chats.send(b.id, "mine", listOf(a.photo()))
        until("there") { b.e.dao.message(g) != null }
        b.sends(StoryPost("", 0, ref), a, g)
        b.sends(Delete(g), a)
        val end = b.e.chats.send(a.id, "that was all")
        until("all of it came") { a.e.dao.message(end) != null }
        assertEquals("the sticker, and nothing beside it", 1, a.count("SELECT COUNT(*) FROM FileRow WHERE message='$SHELF'"))
        assertNull(a.e.dao.message(SHELF))
        assertNull(a.e.tx { story(g) })
        assertEquals("my own photo", 1, a.count("SELECT COUNT(*) FROM FileRow WHERE message='$g'"))
        assertFalse(a.e.dao.message(g)!!.deleted)
    }

    /** Another app can send words without end; a chat that holds them could hardly be drawn any more. */
    @Test fun wordsWithoutEndAreCutToWhatAMessageHolds() = runBlocking {
        val (a, b) = pair()
        val long = "*a* ".repeat(10_000)
        b.sends(Text(long, reply = Quote("nothing", b.id, long.take(20_000)), mentions = List(600) { Mention(a.id, 0, 1) }), a)
        until("it came") { a.e.dao.latest(b.id, 5).any { it.message.body.startsWith("*a*") } }
        val m = a.e.dao.latest(b.id, 5).first { it.message.body.startsWith("*a*") }.message
        assertEquals(Chats.MAX_TEXT, m.body.length)
        assertEquals("the words it answers", 140, json.decodeFromString(Quote.serializer(), m.reply).text.length)
        assertEquals(500, json.decodeFromString(Extra.serializer(), m.extra).mentions.size)
        b.sends(EditText(m.guid, "b$long"), a)
        until("the edit came") { a.e.dao.message(m.guid)!!.edited > 0 }
        assertEquals(Chats.MAX_TEXT, a.e.dao.message(m.guid)!!.body.length)
    }

    @Test fun aStatusComesFromAContactAndNotThroughAGroup() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(b, c)
        val group = b.e.chats.createGroup("Family group", listOf(a.id, c.id))
        until("everybody is in it") { a.e.dao.chat(group) != null && c.e.dao.chat(group) != null }
        until("they know the members") { c.e.tx { members(group) }.contains(a.id) && a.e.tx { members(group) }.contains(c.id) }
        c.sends(StoryPost("look at me"), a, group = group)
        val end = c.e.chats.send(group, "that was all")
        until("it came") { a.e.dao.message(end) != null }
        assertEquals(0, a.count("SELECT COUNT(*) FROM Story"))
    }

    @Test fun aReminderOnADayThatDoesNotExistKeepsNothingFromRinging() = runBlocking {
        val (a, b) = pair(); val z = ZoneId.of("Asia/Kolkata")
        val day = java.time.LocalDate.now(z).toEpochDay() + 2
        val good = a.e.together.remind(a.id, "Tablets", listOf(a.id), listOf(480), Repeat.DAILY, 0, day, 0)
        for (s in listOf(Long.MAX_VALUE to 0L, Long.MIN_VALUE to 0L, day to Long.MAX_VALUE, -9_000_000L to 0L))
            b.sends(NudgeState(newId(), "never", listOf(a.id), listOf(60), Repeat.DAILY, 0, s.first, s.second, b.e.now(), b.id), a)
        val end = b.e.chats.send(a.id, "that was all")
        until("they came") { a.e.dao.message(end) != null }
        assertEquals("not taken in", 0, a.count("SELECT COUNT(*) FROM Nudge WHERE text='never'"))
        // One that an earlier version of the app took in.
        a.e.tx { put(Nudge("old", b.id, "never", a.id, "60", Repeat.DAILY, 0, Long.MAX_VALUE, 0, 1, b.id, b.id)) }
        a.e.together.plan(a.e.now(), z)
        assertTrue("the others ring", a.e.dao.nudge(good)!!.next > 0)
        assertTrue("that one is over", a.e.dao.nudge("old")!!.let { it.gone && it.start == 0L })
    }

    /** Somebody asks again and again for what is shared in a chat: the long answer would use up what this person may send in a day. */
    @Test fun whoAsksAgainAndAgainIsAnsweredOnce() = runBlocking {
        val (a, b) = pair()
        a.e.together.create(b.id, Shared.LIST, "Shopping"); quiet(a)
        a.e.beforeSend = { throw java.io.IOException("held back, to be counted") }
        repeat(5) { b.sends(SharedAsk(), a) }
        val end = b.e.chats.send(a.id, "that was all")
        until("all of them came") { a.e.dao.message(end) != null }
        assertEquals(1, a.count("SELECT COUNT(*) FROM Outbox WHERE packet LIKE '%Shopping%'"))
    }

    // ---- try again

    /** Waiting when the backup was made: on the new phone each of them can be sent again as it was, or it is said that it cannot. */
    @Test fun afterARestoreWhatHadNotGoneCanBeSentAgainWhole() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); quiet(a, b)
        val key = a.e.account.newRecoveryKey(); a.e.account.setRecoveryKey(key)
        a.e.beforeSend = { throw java.io.IOException("no connection") }; a.e.media.beforeUpload = { throw java.io.IOException("no connection") }
        a.e.chats.sendPoll(b.id, Poll("Tea or coffee?", listOf("Tea", "Coffee")))
        a.e.chats.sendPlace(b.id, Place(12.9, 77.6, label = "The gate"))
        val photo = a.e.chats.send(b.id, "", listOf(a.photo()))
        val all = a.e.dao.latest(b.id, 20).map { it.message }.filter { it.mine && it.state == SendState.WAITING }
        assertEquals(3, all.size)
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = false) }.toByteArray()
        a.close(); phones -= a
        val n = phone("New phone"); n.e.account.restore(file.inputStream(), key); n.online()
        all.forEach { assertEquals(SendState.FAILED, n.e.dao.message(it.guid)!!.state) }
        for (m in all) if (m.guid != photo) n.e.chats.retry(m.guid)
        until("the poll and the place", 30) { all.filter { it.guid != photo }.all { b.e.dao.message(it.guid) != null } }
        val poll = b.e.dao.latest(n.id, 20).map { it.message }.single { it.kind == MessageKind.POLL }
        assertEquals("Tea or coffee?", poll.body); assertTrue("Coffee" in poll.extra)
        assertEquals("files_gone", runCatching { n.e.chats.retry(photo) }.exceptionOrNull()?.message)
        delay(1_500)
        assertNull("no empty message", b.e.dao.message(photo))
        assertEquals("it still says that it did not go", SendState.FAILED, n.e.dao.message(photo)!!.state)
    }

    // ---- the keys a first message is written with

    /** New ones counted as given before the service had them, and the old ones were thrown away at once: a first message written with those could not be opened. */
    @Test fun newKeysAreOfferedUntilTheServiceHasThemAndOldOnesStayAMonth() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        val full = KeyCounts(Crypto.ONE_TIME_KEYS, Crypto.ONE_TIME_KEYS)
        suspend fun mine() = a.e.tx { keys(Crypto.Type.SIGNED).map { it.id } }
        suspend fun given() = b.e.net().bundles(a.id, emptyList()).devices!!.single().signedPreKey.id
        a.e.wanted.value = false; until("away") { a.e.online.value == Online.OFF } // and with it what a phone does by itself after connecting
        val old = mine().single()
        a.moved = 40 * Engine.DAY // back after more than a month without a connection
        val up = a.e.tx { a.e.crypto.topUp(full) }!! // and it breaks before the new ones are over
        assertEquals("the service still gives the old one", old, given())
        assertTrue("so it has to stay", old in mine())
        assertEquals("the same are offered again", up, a.e.tx { a.e.crypto.topUp(full) })
        a.e.topUpKeys()
        assertEquals("now the service has them", up.signedPreKey!!.id, given())
        assertTrue("something written with the old one may still be on its way", old in mine())
        assertNull("and nothing more is offered", a.e.tx { a.e.crypto.topUp(full) })
        a.moved += 31 * Engine.DAY
        a.e.topUpKeys()
        assertFalse("a month later it is gone", old in mine())
        assertTrue("the one after it stays its month", up.signedPreKey.id in mine())
    }

    /** A sign-in lasts a day. When it has run out, the phone signs in anew and nobody notices; what was asked is answered. */
    @Test fun aSignInThatRanOutIsRenewedByItself() = runBlocking {
        val a = person("Host")
        val api = a.e.net()
        assertEquals(a.id, api.me().accountId); val first = api.token
        api.token = "ran-out"
        assertEquals("answered all the same", a.id, api.me().accountId)
        assertTrue("with a new one", api.token != "ran-out" && api.token != null && api.token != first)
        assertEquals("nobody was signed out", 0L, a.e.signedOut.value)
    }

    // ---- what is left behind

    @Test fun halfACopyIsTidiedAwayAtTheNextStart() = runBlocking {
        val a = person("Host"); a.down()
        val left = listOf("handover123.tmp", "backup-x.tmp").map { File(a.root, it).apply { writeText("half") } }
        val other = File(a.root, "backup.txt").apply { writeText("not ours to judge") }
        a.up(); a.online()
        left.forEach { assertFalse(it.name, it.exists()) }
        assertTrue(other.exists())
    }

    /** Signed out of one account, with its chats still here: another one must not begin among them. */
    @Test fun aPhoneWithTheChatsOfOneAccountTakesNoOther() = runBlocking {
        val (a, b) = pair(); val c = person("Player")
        val n = phone("Tablet"); link(a, n); n.online()
        a.e.chats.send(b.id, "between the two of us"); quiet(a)
        until("on both phones") { n.text(b.id).isNotEmpty() }
        a.e.account.removeDevice(n.e.need().device)
        until("signed out") { n.e.signedOut.value > 0 }
        n.e.account.forgetHere(); until("free") { n.e.me.value == null }
        assertEquals("old_chats", runCatching { n.e.account.join(relay.door(), "local_user", "Local User") }.exceptionOrNull()?.message)
        assertEquals("other_account", runCatching { link(c, n) }.exceptionOrNull()?.message)
        assertNull(n.e.me.value)
        assertEquals("the chats are untouched", 1, n.text(b.id).size)
        n.e.wanted.value = true
        link(a, n); n.online()
        assertEquals("its own account is welcome", a.id, n.id); assertEquals(1, n.text(b.id).size)
    }
}
