package app.relay

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Vault
import app.relay.core.VaultItem
import app.relay.core.VaultKind
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VaultTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val vault get() = app.graph.vault
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        runBlocking { until("engine") { app.phone.e.ready.value }; app.phone.e.account.join(relay.door(), "local_user", "Local User"); app.phone.e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Vault) }
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun pin(p: String) { p.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }

    @Test fun thousandsOfNotesAreReadAPageAtATime() {
        rule.see("Choose a PIN")
        rule.work {
            vault.create("258025")
            val dao = vault.space!!.dao
            repeat(2000) { dao.add(VaultItem(kind = VaultKind.NOTE, title = "Entry $it", createdAt = 1, changedAt = it + 1L)) }
        }
        val first = rule.work { vault.space!!.dao.paged(0, true, -1, "").load(PagingSource.LoadParams.Refresh(null, 60, false)) } as PagingSource.LoadResult.Page
        assertEquals(60, first.data.size)
        assertEquals("Entry 1999", first.data[0].title)
        rule.see("Entry 1999")
    }

    @Test fun keepsNotesBehindItsPin() {
        rule.tap("Choose a PIN")
        rule.shot("vault-1-new")
        pin("258025"); rule.see("The same PIN again"); pin("258026"); rule.see("The two PINs differ")
        pin("258025"); pin("258025")
        rule.see("Nothing here yet")
        rule.tap("Add"); rule.tap("Note")
        rule.write("Title", "Locker"); rule.write("Note", "Number 4711")
        rule.see("4711")
        Thread.sleep(700); rule.waitForIdle()
        rule.tap("Back")
        rule.see("Locker")
        rule.shot("vault-2-inside")
        rule.tap("Lock now")
        rule.see("Tie the knot with your PIN")
        pin("111111"); rule.see("Wrong PIN")
        rule.shot("vault-3-locked")
        pin("258025"); rule.see("Locker")
        rule.tap("More"); rule.tap("PIN and fingerprint"); rule.tap("Second PIN")
        rule.write("Second PIN", "9999"); rule.write("The same again", "9999"); rule.tap("Save")
        rule.see("The second PIN is set")
        runBlocking { vault.close() } // the message still lies over the keypad and must not swallow touches
        rule.see("Tie the knot with your PIN"); pin("9999"); rule.see("Nothing here yet")
        runBlocking { vault.close() }
        rule.see("Tie the knot with your PIN"); pin("258025"); rule.see("Locker")
        assertEquals("Number 4711", runBlocking { vault.space!!.dao.items(0, -1, "").first()[0].body })
    }
}
