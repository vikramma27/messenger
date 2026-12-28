package app.relay

import android.content.Intent
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Invite
import app.relay.core.Refused
import app.relay.core.ServerRef
import app.relay.ui.explain
import app.relay.ui.forms
import app.relay.ui.invitation
import app.relay.ui.links
import app.relay.ui.named
import app.relay.ui.notSent
import app.relay.ui.seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the app says when something goes wrong, and what it shares. */
@RunWith(RobolectricTestRunner::class)
class WordsTest {
    @Test fun troubleOnThePhoneIsNotANetworkFault() {
        val network = "No connection to the service. Check your network and try again."
        val full = "This phone is full. Free some space, then try again."
        for ((x, words) in listOf(
            java.io.IOException("write failed: ENOSPC (No space left on device)") to full,
            android.database.sqlite.SQLiteFullException("database or disk is full") to full,
            java.io.IOException(java.io.IOException("No space left on device")) to full, // a backup that cannot be written
            java.io.FileNotFoundException("/storage/x.jpg: open failed: ENOENT") to "This file cannot be read. It may have been moved or deleted.",
            java.net.UnknownHostException("service") to network,
            java.net.SocketTimeoutException() to network,
            Refused(404, "small_groups") to "This service is not ready yet for groups of more than 50 people. Up to 50 can be in one.",
            Refused(507, "quota_exceeded") to "The free service has reached its limit for now. Try again later.",
            IllegalArgumentException("wrong_key") to "That key does not open this backup. Check each group. If the key is right, the file is damaged.",
        )) assertEquals(x.toString(), words, explain(x))
    }

    /** "Last here" with the time for a whole week, a day keeps its capital, and nothing is said of what is not known. */
    @Test fun lastHereIsToldExactly() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        fun at(day: Int, hour: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, java.util.Calendar.DECEMBER, day, hour, 41) }.timeInMillis
        val now = at(28, 23)
        fun said(t: Long) = seen(c, Contact("x", seenAt = t), false, now).replace('\u00A0', ' ')
        assertEquals("last here at 9:41 PM", said(at(28, 21))); assertEquals("last here yesterday, 11:41 PM", said(at(27, 23)))
        assertEquals("last here Friday, 9:41 AM", said(at(25, 9))); assertEquals("", said(0))
        assertTrue(said(at(3, 9)), said(at(3, 9)).startsWith("last here ") && !said(at(3, 9)).contains("9:41"))
        assertEquals("online", seen(c, Contact("x", seenAt = 5), true, now))
    }

    /** Who is meant, however many there are. */
    @Test fun namesAreSaidShortly() {
        assertEquals("", named(emptyList())); assertEquals("Player", named(listOf("Player"))); assertEquals("Player and Guest", named(listOf("Player", "Guest")))
        assertEquals("Player, Guest and Host", named(listOf("Player", "Guest", "Host"))); assertEquals("Player, Guest and 98 others", named(List(100) { if (it == 0) "Player" else "Guest" }))
    }

    @Test fun everyReasonForANotSentMessageIsASentence() {
        for (why in listOf(Engine.WHY_LARGE, Engine.WHY_REFUSED, Engine.WHY_LIMIT, Engine.WHY_GONE, Engine.WHY_UNDELIVERED, Engine.WHY_UPLOAD, Engine.WHY_ADMINS, null)) {
            val s = notSent(why)
            assertTrue(s, s.endsWith(".") && s.length in 10..120)
            assertFalse(s, s.contains("server", ignoreCase = true))
        }
        assertEquals("This account no longer exists.", notSent(Engine.WHY_GONE))
        assertEquals("Not delivered: the phone was not reached for 30 days.", notSent(Engine.WHY_UNDELIVERED))
    }

    /** A long text can hold thousands of bold words. Each of them once searched the whole text for addresses again while the chat was being drawn. */
    @Test fun aLongTextFullOfBoldWordsIsDrawnAtOnce() {
        val address = "https://service.example/*not*bold"
        val text = "$address " + "*a* ".repeat(25_000)
        val from = System.nanoTime()
        val found = forms(text, links(text).map { it.range }.toList())
        val took = (System.nanoTime() - from) / 1_000_000
        assertEquals("every bold word, and nothing inside the address", 25_000, found.size)
        assertTrue("$took ms", took < 3_000)
    }

    @Test fun theSharedInvitationCanBeTapped() {
        val i = Invite(ServerRef("service.example", null, "Wagtongue"), "code-1234567890", "user-1234567890", "Local User", "k".repeat(43), "secret-1234567890")
        val text = invitation(i, "Wagtongue").getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.startsWith("I would like to talk to you on Wagtongue. Open this on your phone: https://service.example/#"))
        assertFalse("nothing secret before #", text.substringBefore('#').contains("secret"))
        assertEquals(i, Invite.parse(text.substringAfter(": "), BuildConfig.SCHEME))
    }
}
