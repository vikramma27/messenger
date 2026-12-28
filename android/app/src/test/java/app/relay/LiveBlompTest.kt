package app.relay

import app.relay.work.Blomp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The real Blomp, asked with a real account. Only when its address and password stand in the environment, which happens in one step of one job
 * that the maintainer starts by hand (build.yml, blomp). It says what [BlompCheck] says, into the file named there, and nothing else.
 */
class LiveBlompTest {
    @Test fun theRealPlace() {
        val mail = System.getenv("BLOMP_EMAIL")?.trim().orEmpty(); val word = System.getenv("BLOMP_PASSWORD")?.trim('\r', '\n').orEmpty(); val to = System.getenv("BLOMP_SAYS").orEmpty()
        assumeTrue("no account to try it with", mail.isNotEmpty() && word.isNotEmpty() && to.isNotEmpty())
        val dir = Files.createTempDirectory("live").toFile()
        try { assertTrue("a step failed", runBlocking { BlompCheck(mail, word, Blomp.Doors(), dir, large = if (System.getenv("BLOMP_LARGE") == "true") 300_000_000 else 0) { File(to).appendText(it + "\n") }.run() }) } finally { dir.deleteRecursively() }
    }
}
