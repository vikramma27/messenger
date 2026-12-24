package app.relay

import org.junit.Assume.assumeTrue
import org.junit.BeforeClass

/**
 * GamesTest once more, to find a test that only sometimes fails: `--tests 'app.relay.GamesTest*'` runs it three times in one go,
 * each in a process of its own. Only when the check asks for it by that name; a whole run takes GamesTest once.
 */
private fun asked() = assumeTrue("only when asked for", System.getenv("CHECK").orEmpty().contains("GamesTest*"))

class GamesTestAgain : GamesTest() {
    companion object { @JvmStatic @BeforeClass fun only() = asked() }
}

class GamesTestOnceMore : GamesTest() {
    companion object { @JvmStatic @BeforeClass fun only() = asked() }
}
