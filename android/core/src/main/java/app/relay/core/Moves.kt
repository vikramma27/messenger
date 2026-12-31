package app.relay.core

import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Sent by a person who opened a new account with the chats of one the service no longer has. [sig] is "[old] is now the sender",
 * signed with the identity key that the contacts already know for [old]. Older apps leave it aside.
 */
@Serializable @SerialName("moved") data class Moved(val old: String, val sig: String) : Content

/**
 * A contact learns a new account by itself. Only for somebody already known here, only with the same identity key and its
 * signature, and only once the service no longer knows the old account: a stranger cannot take a chat over, and neither can a
 * phone that was removed from an account that still exists (a stolen one, for example).
 */
internal class Moves(private val e: Engine) {

    /** From the inbox: checked here, then [settle] asks the service whether the old account is gone. */
    fun Tx.heard(from: String, b: Moved) {
        if (from == b.old || from == e.need().id) return
        val c = contact(b.old) ?: return
        if (c.bond == Bond.BLOCKED || c.bond == Bond.ME || c.bond == Bond.STRANGER && kv(WAS + b.old) == null && sharedGroups(b.old) == 0) return
        val key = e.crypto.identityOf(b.old) ?: return
        val theirs = e.crypto.identityOf(from) ?: return // the key the message itself came with
        if (!key.contentEquals(theirs)) return
        val sig = runCatching { b.sig.unb64() }.getOrNull() ?: return
        if (!verifyMove(key, b.old, from, sig)) return
        put(Kv(PENDING + from, b.old.encodeToByteArray()))
        after { e.scope.launch { e.attempt { settle() } } }
    }

    /** Moves the chats of those whose old account the service no longer has. Called again after a break in the connection. */
    suspend fun settle() {
        for (kv in e.tx { kvStarting(PENDING) }) {
            val new = kv.k.removePrefix(PENDING); val old = kv.v.decodeToString()
            val gone = try { e.net().bundles(old, emptyList()); false } catch (x: Refused) { if (x.status == 404) true else throw x }
            e.tx {
                dropKv(kv.k)
                if (gone && contact(old) != null) {
                    val was = kv(WAS + old)?.decodeToString()?.toIntOrNull() // a friend that looked gone is a friend again
                    dropKv(WAS + old)
                    rename(old, new)
                    if (was != null) contact(new)?.let { put(it.copy(bond = was)) }
                    with(e.chats) { if (chat(new) != null) notice(new, Notice("moved", listOf(new))) } // groups: their rows were renamed too
                }
            }
        }
    }

    internal companion object {
        const val PENDING = "moved/"
        const val WAS = "wasBond/"

        /** Every row that names [old] names [new] instead. Rows of [new] that are in the way give way. */
        fun Tx.rename(old: String, new: String, e: Engine) = e.db.openHelper.writableDatabase.run {
            fun swap(sql: String) = execSQL(sql, arrayOf<Any>(new, old))
            with(e.threads) { moved(old, new) }
            execSQL("DELETE FROM Contact WHERE id=?", arrayOf<Any>(new))
            swap("UPDATE Contact SET id=? WHERE id=?")
            execSQL("DELETE FROM Chat WHERE id=?", arrayOf<Any>(new))
            swap("UPDATE Chat SET id=? WHERE id=?")
            swap("UPDATE OR REPLACE Member SET who=? WHERE who=?")
            swap("UPDATE Message SET chat=? WHERE chat=?")
            swap("UPDATE Message SET sender=? WHERE sender=?")
            swap("UPDATE OR REPLACE Reaction SET who=? WHERE who=?")
            swap("UPDATE OR REPLACE Receipt SET who=? WHERE who=?")
            swap("UPDATE OR REPLACE Ballot SET who=? WHERE who=?")
            swap("UPDATE OR REPLACE StoryViewer SET who=? WHERE who=?")
            swap("UPDATE Story SET who=? WHERE who=?")
            swap("UPDATE Kv SET v=CAST(? AS BLOB) WHERE k LIKE '${OnePerson.KEY}%' AND v=CAST(? AS BLOB)")
            swap("UPDATE OR REPLACE Kv SET k='${Faces.KEY}'||? WHERE k='${Faces.KEY}'||?")
            swap("UPDATE CallRow SET chat=? WHERE chat=?")
            swap("UPDATE CallRow SET caller=? WHERE caller=?")
            swap("UPDATE ListRow SET chat=? WHERE chat=?")
            swap("UPDATE OR REPLACE InFolder SET chat=? WHERE chat=?")
            // The people a reminder is for, one after the other with commas between.
            execSQL("UPDATE Nudge SET people=TRIM(REPLACE(','||people||',', ','||?||',', ','||?||','), ',') WHERE INSTR(','||people||',', ','||?||',')>0", arrayOf<Any>(old, new, old))
            swap("UPDATE ListItem SET who=? WHERE who=?")
            swap("UPDATE ListRow SET bodyWho=? WHERE bodyWho=?")
            swap("UPDATE Nudge SET chat=? WHERE chat=?")
            swap("UPDATE Nudge SET maker=? WHERE maker=?")
            swap("UPDATE Nudge SET who=? WHERE who=?")
            swap("UPDATE OR REPLACE NudgeSeen SET who=? WHERE who=?")
            swap("UPDATE WakeUp SET chat=? WHERE chat=?")
            swap("UPDATE WakeUp SET maker=? WHERE maker=?")
            swap("UPDATE WakeUp SET sleeper=? WHERE sleeper=?")
            swap("UPDATE Later SET chat=? WHERE chat=?")
            swap("UPDATE Reminder SET chat=? WHERE chat=?")
            swap("UPDATE OR REPLACE IdentityRow SET account=? WHERE account=?")
            execSQL("DELETE FROM SessionRow WHERE account=?", arrayOf<Any>(old))
            execSQL("DELETE FROM PeerDevice WHERE account=?", arrayOf<Any>(old))
        }
    }

    private fun Tx.rename(old: String, new: String) { rename(old, new, e); with(e.faces) { moved(old, new) } }
}
