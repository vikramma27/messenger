package app.relay

import app.relay.work.PieceShelf
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

/** For one run only: whether a test like [LiveBlompTest] reaches a real address over https. No account, nothing said. */
class LookOutTest {
    @Test fun out() { for (u in listOf("https://storage.blomp.com/info", "https://authenticate.blomp.com/v2.0/")) PieceShelf.client.newCall(Request.Builder().url(u).build()).execute().use { println("LOOK ${it.code}"); assertEquals(200, it.code) } }
}
