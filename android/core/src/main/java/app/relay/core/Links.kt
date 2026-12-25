package app.relay.core

import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** A relay server. [pin] is the SHA-256 of its public key when it signs its own certificate. */
@Serializable
data class ServerRef(val host: String, val pin: String? = null, val name: String = "") {
    val url get() = "https://$host"
}

/**
 * One link does both jobs: it opens the door to the server ([code]) and names the person who
 * invited ([user], with the fingerprint of the encryption key in [key]).
 */
data class Invite(
    val server: ServerRef, val code: String? = null,
    val user: String? = null, val who: String = "", val key: String? = null, val secret: String? = null,
    /** A group's link: the group, and its name to show before joining. */
    val group: String? = null, val title: String = "",
    /** A group's link: the other admins, who can let people in as well. */
    val admins: List<String> = emptyList(),
    /** The inviter's own sign and colour, so that the first sheet shows them as they are. See [Mark.brief]. */
    val mark: String = "",
) {
    fun link(scheme: String) = "$scheme://join?" + query()

    /**
     * The same as a web address that every messenger, mail and SMS app lets people tap. Everything after `#` stays on the phone:
     * browsers never send it, so the service sees nothing of it. Its page offers to open the app.
     */
    fun web() = "https://${server.host}/#" + query()

    /** What is shared: one plain sentence and the link. */
    fun message(app: String) =
        if (group != null) "Join the group “${title.ifEmpty { "of $who" }}” on $app. Open this on your phone: ${web()}"
        else "I would like to talk to you on $app. Open this on your phone: ${web()}"

    private fun query() = listOf("h" to server.host, "p" to server.pin, "n" to server.name, "c" to code, "u" to user, "w" to who, "k" to key, "s" to secret, "g" to group, "t" to title, "m" to Mark.brief(mark), "a" to admins.joinToString(".").ifEmpty { null })
        .filter { !it.second.isNullOrEmpty() }
        .joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }

    companion object {
        internal val HOST = Regex("""([A-Za-z0-9.-]{1,253}|\[[0-9A-Fa-f:.]{2,45}])(:\d{1,5})?""")
        private val TOKEN = Regex("[A-Za-z0-9_-]{8,128}")

        private val LINK = Regex("""\b[A-Za-z][A-Za-z0-9+.-]*://\S+""")

        /** The first invitation inside a text, such as the whole message somebody was sent. Null when there is none. */
        fun find(text: String, scheme: String): String? =
            LINK.findAll(text.take(8000)).map { it.value.trimEnd('.', ',', ';', '!', ')', '"', '\u201D') }.firstOrNull { parse(it, scheme) != null }

        /** Accepts the app link and the web page that wraps it. Null when it is anything else. */
        fun parse(text: String, scheme: String): Invite? = runCatching {
            val uri = URI(text.trim())
            val raw = when {
                uri.scheme.equals(scheme, true) && uri.host.equals("join", true) -> uri.rawQuery
                uri.scheme.equals("https", true) -> uri.rawFragment
                else -> null
            } ?: return null
            val q = raw.split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            fun token(k: String) = q[k]?.also { require(TOKEN.matches(it)) { k } }
            val host = q.getValue("h").also { require(HOST.matches(it)) { "host" } }
            Invite(ServerRef(host, token("p"), q["n"].orEmpty().take(60)), token("c"), token("u"), q["w"].orEmpty().take(60), token("k"), token("s"), token("g"), q["t"].orEmpty().take(80),
                q["a"].orEmpty().split('.').filter { TOKEN.matches(it) }.take(20), Mark.unbrief(q["m"].orEmpty()))
        }.getOrNull()
    }
}
