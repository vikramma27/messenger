package app.relay.core

import kotlinx.serialization.Serializable

/**
 * One change of a group as this phone knows it: the [state] as [by] sent it, or as somebody's leaving left it.
 * [mine]: made on this phone; [sent] is then the service's time when it took it, 0 while it waits for a connection.
 * [view]: how the group really is after it, when something was taken in that [by] did not know.
 */
@Serializable internal data class Known(val by: String, val state: GroupState, val mine: Boolean = false, val sent: Long = 0, val view: GroupState? = null) {
    val rev get() = state.rev
}

/** The apps of [who] are too old for a group of more than fifty people. [group]: the group it is about, null for a new one. */
class OldApps(val who: List<String>, val group: String?, val title: String) : IllegalStateException("old_apps")

/**
 * Admins change a group without asking each other, sometimes at the same moment, sometimes for hours without a connection.
 * Every state therefore says which changes its writer knew ([GroupState.knows]). What the writer did not know is not undone by
 * it: each phone takes both changes together in the same way. Where both changed the same thing the later one counts. Whether
 * somebody may change the group is decided by the order in which the service got the news, which no phone can set back.
 */
internal object Groups {
    /** So many changes are remembered; news from before the oldest is taken as it was before there was a memory. */
    const val KEEP = 8

    /**
     * A revision is the time of the change. Two admins who save in the same millisecond must not have the same one, or each phone
     * keeps what it saw first: the rest of the number by 64 is the writer's place among the members.
     */
    fun revision(after: Long, now: Long, place: Int): Long = maxOf(after + 1, now).let { it + Math.floorMod(place - it, 64L) }

    /**
     * The place of [me] in the group as it was [before] the change, which is the same list for everybody who changes it now. Counted
     * after the change it was not: of two who removed each other each found a shorter list, and both could have the same place in it.
     */
    fun place(me: String, before: Collection<String>): Int = before.sorted().indexOf(me).coerceAtLeast(0)

    /** The order of changes, the same on every phone: by their time, and by the writer should two have the same one after all. */
    val ORDER: Comparator<Known> = compareBy({ it.rev }, { it.by })

    /**
     * Whether the writer of [b] knew this change. The revision alone does not say it: who already sees a newcomer counts the places of
     * [revision] in another list than who does not, and can have the same one in the same moment. The other change was lost for everybody.
     */
    fun Known.heardBy(b: GroupState): Boolean = b.knows.orEmpty().withIndex().any { (i, r) -> r == rev && b.whose?.getOrNull(i).let { it.isNullOrEmpty() || it == by } }

    /** What [base] became when one writer made [late] of it and another one [early], neither knowing of the other. */
    fun merge(base: GroupState, late: GroupState, early: GroupState): GroupState {
        // What an older app does not know arrives as null: it was not changed.
        fun <T> pick(f: (GroupState) -> T): T { val x = f(late); return if (x != null && x != f(base)) x else f(early) ?: f(base) }
        val (b, l, e) = listOf(base, late, early).map { s -> s.people.associateBy { it.id } }
        val people = (l.keys + e.keys).filter { id -> val was = id in b; if ((id in l) != was) id in l else id in e }.map { id ->
            val x = l[id]; val y = e[id]
            val admin = if (x == null) y!!.admin else if (y == null) x.admin else if (x.admin != (b[id]?.admin == true)) x.admin else y.admin
            (x?.takeIf { it.key.isNotEmpty() } ?: y ?: x!!).copy(admin = admin)
        // Two additions of which neither made a large group do not make one together: nobody has asked then whether everybody's app can take it.
        // An app from before counts in the same way, so the result is the same on every phone.
        }.take(if (late.people.size > Engine.SMALL_GROUP || early.people.size > Engine.SMALL_GROUP) Engine.MAX_GROUP else Engine.SMALL_GROUP)
        // Two who give up their right at the same moment do not leave the group without anybody who can change it.
        if (people.none { it.admin }) return late
        return late.copy(title = pick { it.title }, about = pick { it.about }, timer = pick { it.timer }, dye = pick { it.dye }, everyone = pick { it.everyone }, quiet = pick { it.quiet },
            avatar = if (late.avatar?.hash != base.avatar?.hash) late.avatar else early.avatar, people = people)
    }
}
