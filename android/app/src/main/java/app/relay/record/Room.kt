package app.relay.record

import app.relay.core.Recording

/** How long what is free lasts at the rate of the last recordings, in words; empty when there is nothing to go by. */
fun roomWords(free: Long, all: List<Recording>, now: Long): String {
    val bytes = all.sumOf { it.bytes }; val hours = all.sumOf { it.millis } / 3_600_000.0
    if (bytes <= 0 || hours <= 0) return ""
    val left = (free - Taping.STOP).coerceAtLeast(0)
    if (left == 0L) return "This phone is almost full. New calls are not recorded."
    val days = (now - all.minOf { it.startedAt }) / DAY.toDouble()
    if (all.size < 3 || days < 7) return (left / (bytes / hours)).let { "There is room for about ${if (it < 2) "one more hour" else "${rounded(it)} more hours"}." }
    val more = left / (bytes / days)
    return "At this rate the free space lasts " + when { more < 2 -> "about a day"; more < 60 -> "about ${rounded(more)} days"; more < 730 -> "about ${rounded(more / 30.4)} months"; more < 7300 -> "about ${rounded(more / 365)} years"; else -> "for many years" } + "."
}
private fun rounded(x: Double): String { val n = x.toLong(); return "%,d".format(java.util.Locale.ENGLISH, when { n < 20 -> n; n < 100 -> n / 5 * 5; n < 1000 -> n / 50 * 50; else -> n / 500 * 500 }) }
