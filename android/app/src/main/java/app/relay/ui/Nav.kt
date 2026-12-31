package app.relay.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import app.relay.Graph
import app.relay.core.Engine
import app.relay.core.FileRow
import app.relay.core.FileState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
sealed interface Page : NavKey {
    @Serializable data object Home : Page
    @Serializable data class Talk(val chat: String, val jump: String? = null, /** With the keyboard open, as for a quick note. */ val write: Boolean = false, /** The words the message was found by: they are marked. */ val find: String? = null, /** The message that is answered as soon as the chat is open. */ val reply: String? = null) : Page
    @Serializable data class Info(val chat: String) : Page
    @Serializable data class Members(val chat: String) : Page
    @Serializable data class Gallery(val chat: String?) : Page
    @Serializable data class Safety(val who: String) : Page
    @Serializable data class Viewer(val file: Long, val chat: String?) : Page
    /** A PDF or a sound, shown in the app. */
    @Serializable data class Look(val file: Long) : Page
    @Serializable data class MessageInfo(val guid: String) : Page
    @Serializable data object NewChat : Page
    @Serializable data class NewGroup(val add: String? = null, val temporary: Boolean = false) : Page
    @Serializable data class EditGroup(val chat: String) : Page
    @Serializable data class Invite(val group: Boolean = false) : Page
    /** An invitation straight to one phone number, from the address book or typed in. */
    @Serializable data object InviteNumber : Page
    @Serializable data class Scan(val what: Int) : Page
    @Serializable data object Asked : Page
    @Serializable data object Starred : Page
    @Serializable data class Archive(val locked: Boolean = false) : Page
    @Serializable data object Lists : Page
    @Serializable data class OneList(val id: String, /** Whose it is: with a hidden chat it closes. */ val chat: String? = null) : Page
    /** The journal of a list: its photos, videos and words by day. With [item]: one thing of it, with what belongs to it. */
    @Serializable data class Journal(val chat: String, val list: String, val item: String = "") : Page
    @Serializable data object Reminders : Page
    /** Lists, notes and reminders of one chat. */
    @Serializable data class Together(val chat: String) : Page
    /** A reminder of a chat; a new one without [id]. */
    @Serializable data class Nudge(val chat: String, val id: String? = null) : Page
    /** Waking the other person of a chat, or oneself; a new one without [id]. */
    /** Support without words, greetings, patches: what is only between two people. */
    @Serializable data class Near(val chat: String) : Page
    /** Old profile pictures: those of a contact, or one's own. */
    @Serializable data class Then(val chat: String? = null) : Page
    /** A word chain of the two, and the beginning of one. */
    @Serializable data class Chain(val chat: String, val id: String) : Page
    @Serializable data class NewChain(val chat: String) : Page
    /** The four worlds: skies, a garden, the map of history, and what sounds look like. [seed]: one that somebody sent. */
    @Serializable data object Worlds : Page
    @Serializable data class Gravity(val seed: String = "") : Page
    @Serializable data class Garden(val seed: String = "") : Page
    @Serializable data class Atlas(val seed: String = "", /** Where it was sent, and whether from this side. */ val chat: String = "", val mine: Boolean = false) : Page
    /** [file]: a voice message or a song of a chat. */
    @Serializable data class Shapes(val file: Long = 0) : Page
    /** A countdown of a chat, and the making of one. */
    @Serializable data class Thread(val chat: String, val id: String) : Page
    @Serializable data class NewThread(val chat: String) : Page
    @Serializable data class Wake(val chat: String, val id: String? = null) : Page
    @Serializable data class Waiting(val chat: String?) : Page
    @Serializable data class PickPlace(val chat: String) : Page
    @Serializable data class SeePlace(val guid: String) : Page
    /** The room in which two people hear the same music. */
    @Serializable data class Listen(val chat: String) : Page
    @Serializable data class GiveCard(val chat: String) : Page
    @Serializable data class Meeting(val chat: String, val guid: String? = null) : Page
    @Serializable data class Sketch(val chat: String) : Page
    /** [seen]: opens with the list of who saw it. */
    @Serializable data class Status(val who: String, val seen: Boolean = false) : Page
    @Serializable data class NewStatus(val camera: Boolean) : Page
    /** [file]: a photo or video taken already, whose message could not be made: its last look again. */
    @Serializable data class Camera(val chat: String, val file: String? = null, /** What it is taken for, see [app.relay.core.Memory]. */ val memory: app.relay.core.Memory? = null) : Page
    @Serializable data object Profile : Page
    /** This person's own page: their picture and status, and the way to everything that is theirs. */
    @Serializable data object You : Page
    /** What the last update brought. */
    @Serializable data object New : Page
    @Serializable data class Settings(val section: String = "") : Page
    /** Which voice messages, groups or calls have: one of the kinds of Notifier. */
    @Serializable data class Sounds(val kind: String) : Page
    /** Recorded calls: all of them, or those of one chat. */
    @Serializable data class Recordings(val chat: String? = null) : Page
    @Serializable data class Recorded(val id: String) : Page
    /** The person's own walk: steps, distance, calories and time. */
    @Serializable data object Walk : Page
    /** A card of it: of the time [span] (see [app.relay.core.Span]) around [day], and its [part]. */
    @Serializable data class WalkMake(val span: Int, val part: Int, val day: Long) : Page
    /** A card that was sent in a chat, large. */
    @Serializable data class WalkSeen(val chat: String, val guid: String) : Page
    /** The invitation to the walk, shown by itself once after an update. */
    @Serializable data object WalkOffer : Page
    /** What the suggestions above the text field have learned. */
    @Serializable data object Learned : Page
    @Serializable data object Devices : Page
    @Serializable data object Backup : Page
    @Serializable data object Vault : Page
    /** The silent SOS: its setup, and what runs. [safe]: comes with the question whether this person is safe. */
    @Serializable data class Sos(val safe: Boolean = false) : Page
    /** The SOS that somebody sent. */
    @Serializable data class SosSeen(val chat: String) : Page
    @Serializable data class Game(val room: String, val secret: String = "") : Page
    @Serializable data class NewGame(val kind: String, val chat: String? = null) : Page
    /** Every game score with one person. */
    @Serializable data class HeadToHead(val with: String) : Page
    @Serializable data class Share(val id: Int) : Page
    /** Stickers from elsewhere; [id]: what another app gave, see [Outside]. */
    @Serializable data class Bring(val id: Int = 0) : Page
    /** The packs of stickers on our website; [at]: the one it opens at. */
    @Serializable data class Packs(val at: String = "") : Page
    @Serializable data class Forward(val guids: List<String>) : Page
}

/** The chat a page belongs to, if it is one of a chat's own. */
val Page.ofChat: String? get() = when (this) {
    is Page.Talk -> chat; is Page.Info -> chat; is Page.Members -> chat; is Page.Gallery -> chat; is Page.Recordings -> chat; is Page.Safety -> who; is Page.Viewer -> chat; is Page.EditGroup -> chat
    is Page.Together -> chat; is Page.OneList -> chat; is Page.Journal -> chat; is Page.Nudge -> chat; is Page.Wake -> chat; is Page.Near -> chat; is Page.Then -> chat; is Page.Listen -> chat; is Page.Chain -> chat; is Page.NewChain -> chat; is Page.Thread -> chat; is Page.NewThread -> chat; is Page.Waiting -> chat; is Page.PickPlace -> chat; is Page.GiveCard -> chat; is Page.Meeting -> chat
    is Page.Sketch -> chat; is Page.Camera -> chat; is Page.WalkSeen -> chat; is Page.SosSeen -> chat; is Page.HeadToHead -> with; is Page.NewGame -> chat
    else -> null
}

object Scan { const val INVITE = 0; const val SAFETY = 1; const val LINK = 2 }

/** Where the person is. The last page is on screen; the first is always Home. */
@Stable
class Nav(val stack: MutableList<NavKey>, spot: MutableState<Spot> = mutableStateOf(Spot.CHATS)) {
    var tab by spot
    /** Two who have just met: shown over the page that lies there, and gone by itself. */
    internal var met by mutableStateOf<Met?>(null)

    fun go(p: Page) { if (stack.lastOrNull() != p) stack.add(p) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replace(p: Page) { if (stack.size > 1) stack[stack.lastIndex] = p else stack.add(p) }
    /** Opens a chat as if from the list, whatever was open before. */
    fun talk(chat: String, jump: String? = null, write: Boolean = false, reply: String? = null) { while (stack.size > 1) stack.removeAt(stack.lastIndex); tab = Spot.CHATS; stack.add(Page.Talk(chat, jump, write, reply = reply)) }
    /** Straight to a game table, whatever was open before; back from it is the page of games. There is no movement on the way: nothing that lies between is seen. */
    fun table(room: String, secret: String = "") {
        if ((stack.lastOrNull() as? Page.Game)?.room == room) return
        home(); tab = Spot.PLAY
        Page.Game(room, secret).let { straight = it; stack.add(it) }
    }
    private var straight: NavKey? = null
    /** Whether the page now on top came straight (see [table]); asked once, when it comes. */
    internal fun cameStraight(k: NavKey?) = (k != null && straight == k).also { straight = null }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
    /** Work begun on [page] is done and leads to [chat]: only if nothing else is in front by now, such as a second text that was shared meanwhile. Says whether it went there. */
    fun talkFrom(page: NavKey?, chat: String): Boolean = (page != null && stack.lastOrNull() == page).also { if (it) talk(chat) }
    /** Closes [page] when the work begun there is done, also while the lock lies over it; not another page that is in front by now. */
    fun done(page: NavKey?) { if (page != null && stack.lastOrNull() == page) back() }
}

/** Whether what asked is still on screen, for work that takes a moment and then leads somewhere. */
@androidx.compose.runtime.Composable
fun rememberThere(): () -> Boolean {
    val there = androidx.compose.runtime.remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { there.set(false) } }
    return there::get
}

/** Runs what a tap asks for, outlives the screen, and says so when it fails. */
@Stable
class Acts(val graph: Graph, private val scope: CoroutineScope) {
    val engine: Engine get() = graph.engine
    val chats get() = engine.chats
    val dao get() = engine.dao

    class Note(val text: String, val action: String? = null, /** Work is going on: it stands until that work puts another in its place. Any other goes by itself, also one with a button. */ val stays: Boolean = false, /** So long it can be read and answered. */ val rests: Long = if (action != null) 8_000L else 4_000L, val onAction: () -> Unit = {})
    /** People choose times by this phone's clock; messages are timed by the common one. */
    fun due(wall: Long) = wall + engine.now() - System.currentTimeMillis()
    fun wall(due: Long) = due - engine.now() + System.currentTimeMillis()

    var note by mutableStateOf<Note?>(null)
        private set
    /** Where the notice at the foot of the page begins, from the top of the window: a round button there rises above it. */
    var noteTop by androidx.compose.runtime.mutableFloatStateOf(Float.MAX_VALUE)

    /** [rests]: longer than usual for what would be lost with the notice, such as words that did not go. */
    fun say(text: String, action: String? = null, stays: Boolean = false, rests: Long = if (action != null) 8_000L else 4_000L, onAction: () -> Unit = {}) { note = Note(text, action, stays, rests, onAction) }
    fun clear() { note = null }

    fun run(onDone: () -> Unit = {}, block: suspend Acts.() -> Unit): Job = scope.launch {
        try { block(); onDone() } catch (x: CancellationException) { throw x } catch (x: Exception) { fault(x) }
    }

    /** People whose app is too old for the group they were to be in: see [OldAppsAsk]. */
    var old by mutableStateOf<app.relay.core.OldApps?>(null)

    /** What went wrong, and the way to more room when that is what is missing. [before]: how much of it went well. */
    fun fault(x: Exception, before: String = "") {
        if (x is app.relay.core.OldApps) old = x
        else if (app.relay.core.Trouble.of(x) == app.relay.core.Trouble.FULL) say(before + explain(x), "Free up space") { freeSpace(graph.app) } else say(before + explain(x))
    }

    /** Gets a file that is not on this phone and says what happens when it is not here at once. */
    suspend fun load(f: FileRow): Boolean {
        when (engine.media.fetch(f.id)) {
            FileState.READY -> return true
            FileState.ASKED -> say(if (engine.straight.far(f.size)) "A file this large goes straight from phone to phone. It comes by itself when both are online." else when (val who = engine.media.source(f.id)) {
                null -> "The other phones of this chat were asked. It loads by itself as soon as one that has it is online."
                engine.me.value?.id -> "Your other phone has it and sends it as soon as it can."
                else -> "The phone of ${engine.tx { contact(who) }?.shown ?: "somebody in this chat"} has it and sends it as soon as it can."
            })
            FileState.GONE -> say(if (f.once) "This can no longer be opened." else "No phone in this chat has this file any more.")
            else -> engine.media.whyNow(f.id).let { why -> if (why == app.relay.core.LoadTrouble.FULL) say(notLoaded(why), "Free up space") { freeSpace(graph.app) } else say(notLoaded(why, engine.settings.value.atticPlace)) }
        }
        return false
    }
}

/**
 * A sheet that leads to pages and is there again when the person comes back: back from the page it opened shows it as it was.
 * It is closed while the page is in front, and given up when the person went elsewhere from there (another chat, home).
 */
@Stable
class Hub internal constructor(private val open: MutableState<Boolean>, private val at: MutableState<Int>, private val via: MutableState<String>) {
    val shown get() = open.value
    fun show() { open.value = true }
    fun close() { open.value = false; at.value = -1 }
    /** Leaves the sheet for [p]; back from there opens it again. */
    fun go(nav: Nav, p: Page) { at.value = nav.stack.size; via.value = p.toString(); open.value = false; nav.go(p) }
    internal fun follow(stack: List<NavKey>) {
        val k = at.value
        if (k < 0) return
        when {
            stack.size == k -> { open.value = true; at.value = -1 }
            stack.size < k || stack[k].toString() != via.value -> at.value = -1
        }
    }
}

@Composable
fun rememberHub(): Hub {
    val open = rememberSaveable { mutableStateOf(false) }
    val at = rememberSaveable { mutableStateOf(-1) }
    val via = rememberSaveable { mutableStateOf("") }
    val hub = remember { Hub(open, at, via) }
    val stack = LocalNav.current.stack
    val now = stack.toList()
    LaunchedEffect(now) { hub.follow(now) }
    return hub
}

val LocalNav = staticCompositionLocalOf<Nav> { error("no nav") }
val LocalActs = staticCompositionLocalOf<Acts> { error("no acts") }
/** The same for what lies in a window of its own and covers the bottom of the page, where short messages stand: it shows them itself. */
val LocalSaid = staticCompositionLocalOf<Acts?> { null }
