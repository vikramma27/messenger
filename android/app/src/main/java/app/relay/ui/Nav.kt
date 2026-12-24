package app.relay.ui

import androidx.compose.runtime.MutableState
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
    @Serializable data class Talk(val chat: String, val jump: String? = null) : Page
    @Serializable data class Info(val chat: String) : Page
    @Serializable data class Gallery(val chat: String?) : Page
    @Serializable data class Safety(val who: String) : Page
    @Serializable data class Viewer(val file: Long, val chat: String?) : Page
    @Serializable data class MessageInfo(val guid: String) : Page
    @Serializable data object NewChat : Page
    @Serializable data class NewGroup(val add: String? = null, val temporary: Boolean = false) : Page
    @Serializable data class EditGroup(val chat: String) : Page
    @Serializable data class Invite(val group: Boolean = false) : Page
    @Serializable data class Scan(val what: Int) : Page
    @Serializable data object Asked : Page
    @Serializable data object Starred : Page
    @Serializable data class Archive(val locked: Boolean = false) : Page
    @Serializable data object Lists : Page
    @Serializable data class OneList(val id: String) : Page
    @Serializable data object Reminders : Page
    /** Lists, notes and reminders of one chat. */
    @Serializable data class Together(val chat: String) : Page
    /** A reminder of a chat; a new one without [id]. */
    @Serializable data class Nudge(val chat: String, val id: String? = null) : Page
    @Serializable data class Waiting(val chat: String?) : Page
    @Serializable data class PickPlace(val chat: String) : Page
    @Serializable data class SeePlace(val guid: String) : Page
    @Serializable data class GiveCard(val chat: String) : Page
    @Serializable data class Meeting(val chat: String, val guid: String? = null) : Page
    @Serializable data class Sketch(val chat: String) : Page
    @Serializable data class Status(val who: String) : Page
    @Serializable data class NewStatus(val camera: Boolean) : Page
    @Serializable data class Camera(val chat: String) : Page
    @Serializable data object Profile : Page
    @Serializable data class Settings(val section: String = "") : Page
    /** Which voice messages, groups or calls have: one of the kinds of Notifier. */
    @Serializable data class Sounds(val kind: String) : Page
    @Serializable data object Devices : Page
    @Serializable data object Backup : Page
    @Serializable data object Vault : Page
    @Serializable data class Game(val room: String, val secret: String = "") : Page
    @Serializable data class NewGame(val kind: String, val chat: String? = null) : Page
    /** Every game score with one person. */
    @Serializable data class HeadToHead(val with: String) : Page
    @Serializable data class Share(val id: Int) : Page
    @Serializable data class Forward(val guids: List<String>) : Page
}

object Scan { const val INVITE = 0; const val SAFETY = 1; const val LINK = 2 }

/** Where the person is. The last page is on screen; the first is always Home. */
@Stable
class Nav(val stack: MutableList<NavKey>, spot: MutableState<Spot> = mutableStateOf(Spot.CHATS)) {
    var tab by spot

    fun go(p: Page) { if (stack.lastOrNull() != p) stack.add(p) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replace(p: Page) { if (stack.size > 1) stack[stack.lastIndex] = p else stack.add(p) }
    /** Opens a chat as if from the list, whatever was open before. */
    fun talk(chat: String, jump: String? = null) { while (stack.size > 1) stack.removeAt(stack.lastIndex); tab = Spot.CHATS; stack.add(Page.Talk(chat, jump)) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

/** Runs what a tap asks for, outlives the screen, and says so when it fails. */
@Stable
class Acts(val graph: Graph, private val scope: CoroutineScope) {
    val engine: Engine get() = graph.engine
    val chats get() = engine.chats
    val dao get() = engine.dao

    class Note(val text: String, val action: String? = null, val onAction: () -> Unit = {})
    /** People choose times by this phone's clock; messages are timed by the common one. */
    fun due(wall: Long) = wall + engine.now() - System.currentTimeMillis()
    fun wall(due: Long) = due - engine.now() + System.currentTimeMillis()

    var note by mutableStateOf<Note?>(null)
        private set

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) { note = Note(text, action, onAction) }
    fun clear() { note = null }

    fun run(onDone: () -> Unit = {}, block: suspend Acts.() -> Unit): Job = scope.launch {
        try { block(); onDone() } catch (x: CancellationException) { throw x } catch (x: Exception) { if (app.relay.core.Trouble.of(x) == app.relay.core.Trouble.FULL) say(explain(x), "Free up space") { freeSpace(graph.app) } else say(explain(x)) }
    }

    /** Gets a file that is not on this phone and says what happens when it is not here at once. */
    suspend fun load(f: FileRow): Boolean {
        when (engine.media.fetch(f.id)) {
            FileState.READY -> return true
            FileState.ASKED -> say(when (val who = engine.media.source(f.id)) {
                null -> "The other phones of this chat were asked. It loads by itself as soon as one that has it is online."
                engine.me.value?.id -> "Your other phone has it and sends it as soon as it can."
                else -> "The phone of ${engine.tx { contact(who) }?.shown ?: "somebody in this chat"} has it and sends it as soon as it can."
            })
            FileState.GONE -> say(if (f.once) "This can no longer be opened." else "No phone in this chat has this file any more.")
            else -> engine.media.whyNow(f.id).let { why -> if (why == app.relay.core.LoadTrouble.FULL) say(notLoaded(why), "Free up space") { freeSpace(graph.app) } else say(notLoaded(why)) }
        }
        return false
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("no nav") }
val LocalActs = staticCompositionLocalOf<Acts> { error("no acts") }
