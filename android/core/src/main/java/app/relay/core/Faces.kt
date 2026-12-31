package app.relay.core

import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What somebody allows about their old profile pictures: whether this contact may keep them ([on]), and which ones, by their hash, have to go
 * ([gone]). Between the phones of one person also: the choice for everybody ([all]), and of whom [gone] were deleted ([of]). Older apps leave it out;
 * they never keep an old picture.
 */
@Serializable @SerialName("oldFaces")
data class OldFaces(val at: Long, val on: Boolean = false, val gone: List<String> = emptyList(), val all: Boolean = false, val of: String = "") : Content

/** A profile picture that was replaced or taken away at [until]. The file is the one that was shown, encrypted as it came. */
@Serializable data class OldFace(val path: String, val key: String, val hash: String, val size: Long, val until: Long) { val ref get() = "$path:$key" }

/** The old pictures of one person. [may]: they allow it, as they [said] last. [gone]: deleted ones, which do not come back when they are replaced only later. */
@Serializable data class FaceBook(val may: Boolean = false, val said: Long = 0, val old: List<OldFace> = emptyList(), val gone: List<String> = emptyList())

/** What this person allows: everybody, or [each]. [told]: what each contact heard last. [anew]: this phone took the place of another, and nobody knows what was said since. */
@Serializable data class FaceRule(val all: Boolean = false, val each: Map<String, Boolean> = emptyMap(), val at: Long = 0, val told: Map<String, Boolean> = emptyMap(), val anew: Boolean = false) {
    fun allows(who: String) = each[who] ?: all
}

/**
 * Then and now: profile pictures stay on the phone when a new one takes their place. One's own always, those of a contact only while that contact
 * allows it. No file is copied: the one that was shown goes on lying there, and is counted, swept and backed up under these books.
 */
class Faces internal constructor(private val e: Engine) {
    private fun ByteArray?.book() = this?.let { runCatching { json.decodeFromString(FaceBook.serializer(), it.decodeToString()) }.getOrNull() } ?: FaceBook()
    private fun ByteArray?.rule() = this?.let { runCatching { json.decodeFromString(FaceRule.serializer(), it.decodeToString()) }.getOrNull() } ?: FaceRule()
    private fun Tx.book(of: String) = kv(KEY + of).book()
    private fun Tx.rule() = kv(RULE).rule()
    private fun Tx.keep(r: FaceRule) = put(Kv(RULE, json.encodeToString(FaceRule.serializer(), r).encodeToByteArray()))
    /** Writes the book; the files of pictures that are no longer in it go. */
    private fun Tx.keep(of: String, b: FaceBook) {
        val stay = b.old.map { it.path }.toSet()
        book(of).old.filter { it.path !in stay }.forEach { x -> after { e.files.drop(x.path) } }
        if (b == FaceBook()) dropKv(KEY + of) else put(Kv(KEY + of, json.encodeToString(FaceBook.serializer(), b).encodeToByteArray()))
    }
    private fun of(who: String?) = who ?: OWN

    /** The old pictures of [who], the oldest first; null: one's own. One whose file did not come along with a backup is left out. */
    fun flow(who: String?): Flow<FaceBook> = e.dao.kvFlow(KEY + of(who)).map { v -> v.book().let { b -> b.copy(old = b.old.filter { e.files.file(it.path).exists() }) } }.distinctUntilChanged()
    fun ruleFlow(): Flow<FaceRule> = e.dao.kvFlow(RULE).map { it.rule() }.distinctUntilChanged()
    /** How many there are of everybody together, and their bytes. */
    fun roomFlow(): Flow<Pair<Int, Long>> = e.dao.kvStartingFlow(KEY).map { all -> all.flatMap { it.v.book().old }.let { x -> x.size to x.sumOf { it.size } } }.distinctUntilChanged()

    // ---- what this person allows

    /** Whether [who] may keep this person's old pictures; null: everybody, which also takes back what was chosen for single people. */
    suspend fun allow(who: String?, on: Boolean) = e.tx {
        val r = rule()
        if (who != null) {
            check(contact(who)?.bond == Bond.FRIEND) { "not_connected" }
            keep(r.copy(each = if (on == r.all) r.each - who else r.each + (who to on))); tell(listOf(who))
        } else {
            val t = maxOf(e.now(), r.at + 1)
            keep(r.copy(all = on, each = emptyMap(), at = t)); with(e.chats) { sync(OldFaces(t, on, all = true)) }
            tell(friends().map { it.id }, own = false)
        }
    }

    /** Tells those who have heard something else, or with [again] everybody who may. [own]: this person's other phones hear it as well. */
    private fun Tx.tell(who: List<String>, own: Boolean = true, again: Boolean = false) {
        val r = rule(); val t = e.now()
        for ((on, all) in who.filter { (r.told[it] ?: false) != r.allows(it) || again && r.allows(it) }.groupBy(r::allows)) with(e) { post(OldFaces(t, on), all, chat = all.singleOrNull().takeIf { own }) }
        keep(rule().let { x -> x.copy(told = x.told + who.associateWith(x::allows)) })
    }

    /** Before a new picture goes out: said once more, so that also an app that was too old the first time knows it now. */
    internal fun Tx.again() = tell(friends().map { it.id }, own = false, again = true)

    /** This phone was filled from a backup: what the contacts heard after it was made is not known here. Said to all of them at the next connection. */
    internal fun Tx.restored() = keep(rule().copy(told = emptyMap(), anew = true))
    internal fun Tx.settle() {
        val r = rule().takeIf { it.anew } ?: return
        val t = e.now()
        for ((on, all) in friends().map { it.id }.groupBy(r::allows)) with(e) { post(OldFaces(t, on), all) }
        keep(r.copy(anew = false, told = friends().associate { it.id to r.allows(it.id) }))
    }

    // ---- people who come and go

    /** [c] became a contact, was blocked or removed. [here]: on this phone, so it is this phone that tells. */
    internal fun Tx.bond(c: Contact, here: Boolean = true) {
        if (c.bond == Bond.FRIEND) { if (here) tell(listOf(c.id)); return }
        if (c.bond != Bond.BLOCKED && c.bond != Bond.STRANGER) return
        val r = rule()
        // While somebody is blocked nothing of them is heard, also not that they take it back: so nothing of them is kept.
        if (here && c.bond == Bond.BLOCKED && r.told[c.id] == true) with(e) { post(OldFaces(e.now(), false), listOf(c.id)) }
        if (c.id in r.told || c.id in r.each) keep(r.copy(told = r.told - c.id, each = if (c.bond == Bond.STRANGER) r.each - c.id else r.each))
        keep(c.id, FaceBook())
    }

    /** The contact has a new account: what was chosen for the old one holds for it. Their book was renamed with the other rows. */
    internal fun Tx.moved(old: String, new: String) {
        fun Map<String, Boolean>.with() = if (old in this) this - old + (new to getValue(old)) else this
        val r = rule(); val x = r.copy(each = r.each.with(), told = r.told.with()); if (x != r) keep(x)
    }

    // ---- pictures

    /** [picture] is no longer the one of [who]. [next]: the hash of what takes its place; the same one again, as when only the name changed, is no old picture. */
    internal fun Tx.was(who: String, picture: String?, next: String?) {
        val path = picture?.substringBefore(':') ?: return
        val of = if (who == e.need().id) OWN else who
        val b = book(of)
        if (of != OWN && !(b.may && contact(who)?.bond == Bond.FRIEND)) return
        val f = e.files.file(path); if (!f.exists()) return
        val hash = MessageDigest.getInstance("SHA-256").also { d -> DigestInputStream(f.inputStream().buffered(1 shl 16), d).use { s -> val p = ByteArray(1 shl 16); while (s.read(p) >= 0) Unit } }.digest().b64()
        if (hash == next || hash in b.gone || b.old.any { it.hash == hash || it.path == path }) return
        keep(of, b.copy(old = (b.old + OldFace(path, picture.substringAfter(':'), hash, f.length(), e.now())).takeLast(if (of == OWN) MINE else THEIRS)))
        room()
    }

    /** All of them together take no more than [MOST]: the oldest of others go first, then one's own. */
    private fun Tx.room() {
        val all = kvStarting(KEY).flatMap { k -> k.v.book().old.map { k.k.removePrefix(KEY) to it } }
        var over = all.sumOf { it.second.size } - MOST
        for ((of, x) in all.sortedWith(compareBy({ it.first == OWN }, { it.second.until }))) { if (over <= 0) return; over -= x.size; book(of).let { b -> keep(of, b.copy(old = b.old - x)) } }
    }

    private fun Tx.without(of: String, gone: List<String>) = book(of).let { b ->
        val all = gone.filter(HASH::matches).take(FORGET)
        keep(of, b.copy(old = b.old.filter { it.hash !in all }, gone = (b.gone + all).distinct().takeLast(FORGET)))
    }

    /** Deletes one old picture. One's own also goes on the phones of the contacts who keep it; everything on this person's other phones. */
    suspend fun drop(who: String?, hash: String) = e.tx {
        without(of(who), listOf(hash))
        with(e.chats) { sync(OldFaces(e.now(), gone = listOf(hash), of = of(who))) }
        if (who == null) { val r = rule(); friends().map { it.id }.filter(r::allows).takeIf { it.isNotEmpty() }?.let { with(e) { post(OldFaces(e.now(), true, listOf(hash)), it) } } }
    }

    // ---- what comes

    internal fun Tx.came(from: String, b: OldFaces) {
        if (contact(from)?.bond != Bond.FRIEND) return
        val at = b.at.coerceAtMost(e.now() + Engine.HOUR)
        if (b.gone.isNotEmpty()) without(from, b.gone)
        val x = book(from); if (at < x.said) return
        keep(from, x.copy(may = b.on, said = at, old = if (b.on) x.old else emptyList()))
    }

    /** From another phone of this person; [chat]: the contact it was said to. */
    internal fun Tx.own(chat: String?, b: OldFaces) {
        val r = rule()
        if (b.of.isNotEmpty()) { if (b.of == OWN || contact(b.of) != null) without(b.of, b.gone) }
        else if (b.all) { if (b.at > r.at) keep(r.copy(all = b.on, each = emptyMap(), at = b.at, told = friends().associate { it.id to b.on })) }
        else if (chat != null && contact(chat)?.bond == Bond.FRIEND) keep(r.copy(each = if (b.on == r.all) r.each - chat else r.each + (chat to b.on), told = r.told + (chat to b.on)))
    }

    companion object {
        /** A book for each person, under their account; one's own under [OWN]. */
        const val KEY = "then/"; const val OWN = "me"
        const val RULE = "thenRule"
        /** So many of one's own, so many of each contact, and so many bytes of all together. */
        const val MINE = 36; const val THEIRS = 12; const val MOST = 20L shl 20
        private const val FORGET = 60
        private val HASH = Regex("[A-Za-z0-9_-]{43}")
        /** The files that belong to the books, for those who sweep and those who copy. */
        internal fun paths(d: Dao): List<String> = d.kvStarting(KEY).flatMap { x -> runCatching { json.decodeFromString(FaceBook.serializer(), x.v.decodeToString()).old.map { it.path } }.getOrDefault(emptyList()) }
    }
}
