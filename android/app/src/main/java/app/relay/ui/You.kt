package app.relay.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import app.relay.R
import app.relay.core.FileRow
import app.relay.core.Mark

/** Copies text. Anything private is marked so that Android does not show or sync it. */
fun copy(c: Context, text: String, private: Boolean = false, name: String = "text") {
    val clip = ClipData.newPlainText(name, text)
    if (private && Build.VERSION.SDK_INT >= 24) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    c.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/**
 * This person's own page: their picture wearing their ring while a status is up, and the way to everything that is theirs.
 * It is a page of its own, so back from any page it leads to comes here again, scrolled as it was.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun YouPage() {
    val nav = LocalNav.current
    val a = LocalActs.current
    val e = a.engine
    val me by e.me.collectAsStateWithLifecycle()
    val hidden = e.settings.collectAsStateWithLifecycle().value.vaultHidden
    val ring = rememberMyRing()
    val cloth = rememberCloth()
    val m = me ?: return
    val dye = dyeOf(m.id); val up = ring?.up == true
    // Your own cloth, with your mark woven in: whoever is you looks the same everywhere.
    PlaceStage(m.name, dye, Figure.Mark(m.id), cloth = cloth, onBack = { nav.back() }, note = "@${m.handle} \u00b7 ${dye.name} thread", woven = true, face = {
        Box(Modifier.size(88.dp), Alignment.Center) {
            Box(Modifier.size(76.dp).myRing(ring, dye.onCloth, 5.dp).clip(Shape.full)
                .combinedClickable(onClickLabel = if (up) "Show my status" else "Edit my profile", onLongClickLabel = if (up) "Edit my profile" else null, onLongClick = if (up) ({ nav.go(Page.Profile) }) else null) { nav.go(if (up) Page.Status(m.id) else Page.Profile) }
                .semantics { contentDescription = if (up) myRingWords(ring!!) else "Your picture" }) { Avatar(m.id, m.name, m.picture, 76.dp) }
        }
    }) {
        Threaded(cloth, dye.solid) {
            Card {
                Item("Edit profile", "Name, picture, mark and handle", R.drawable.ic_edit) { nav.go(Page.Profile) }
                Line(); Item("Then and now", "Your old profile pictures", R.drawable.ic_history) { nav.go(Page.Then()) }
                if (ring != null && ring.up) { Line(); Item("My status", if (ring.sending != null) "Being sent" else "${plural(ring.parts, "part")} \u00b7 ${leftWords(ring.ends, ring.now)}" + if (ring.viewers.isNotEmpty()) " \u00b7 seen by ${ring.viewers.size}" else "", R.drawable.ic_status) { me?.let { nav.go(Page.Status(it.id)) } } }
                Line(); Item("Show my invitation", "A code that connects one person with you", R.drawable.ic_qr_code) { nav.go(Page.Invite()) }
                if (!hidden) { Line(); Item("Vault", "Photos, documents and notes behind a PIN", R.drawable.ic_key) { nav.go(Page.Vault) } }
            }
            Section("Kept for you")
            val kept = rememberKeptWords()
            val own = me?.let { dyeOf(it.id).solid } ?: Ui.dye.solid
            Card { me?.let { m -> Item(NOTES, "Thoughts, links, photos and voice, only for you", R.drawable.ic_edit_note) { a.run { chats.change(m.id) { it }; nav.talk(m.id) } } } }
            Spacer(Modifier.height(10.dp))
            Pair2({ Kept("Lists", Bare.TICKS, own, kept.lists, it) { nav.go(Page.Lists) } }, { Kept("Starred messages", Bare.STAR, own, kept.stars, it) { nav.go(Page.Starred) } }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).tied(at = 40.dp))
            Pair2({ Kept("Reminders", Bare.BELL, own, kept.bells, it) { nav.go(Page.Reminders) } }, { Kept("Scheduled messages", Bare.CLOCK, own, kept.later, it) { nav.go(Page.Waiting(null)) } }, Modifier.padding(horizontal = 16.dp).tied(at = 40.dp))
            WalkCardRow()
            Section("This phone and the app")
            Card {
                Item("Devices", null, R.drawable.ic_devices) { nav.go(Page.Devices) }; Line()
                Item("Backup", null, R.drawable.ic_backup) { nav.go(Page.Backup) }; Line()
                Item("Settings", null, R.drawable.ic_settings) { nav.go(Page.Settings()) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** What a place holds in a few words, and whether there is anything. Null for a moment, until it is known. */
private class Holds(val words: String, val any: Boolean)
private class KeptHolds(val lists: Holds?, val stars: Holds?, val bells: Holds?, val later: Holds?)

/** From the same tables as the four pages themselves. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
private fun rememberKeptWords(): KeptHolds {
    val a = LocalActs.current; val c = androidx.compose.ui.platform.LocalContext.current
    val stars by remember { a.dao.starredFlow().map { all -> Holds(if (all.isEmpty()) "None yet" else plural(all.size, "star"), all.isNotEmpty()) } }.collectAsStateWithLifecycle(null)
    val lists by remember { a.dao.listsFlow(null).flatMapLatest { all ->
        if (all.isEmpty()) flowOf(Holds("None yet", false))
        else combine(all.map { a.dao.itemsFlow(it.id) }) { each -> val done = each.count { i -> i.isNotEmpty() && i.all { it.done } }; Holds(if (done == 0) plural(all.size, "list") else "$done of ${plural(all.size, "list")} done", true) }
    } }.collectAsStateWithLifecycle(null)
    // A reminder in a hidden chat is not betrayed here, and it is not said either that there is none.
    val bells by remember { combine(a.dao.remindersFlow(), a.dao.hiddenRemindersFlow()) { all, hidden ->
        val missed = all.count { it.missed != app.relay.core.Missed.NO }; val next = all.filter { it.missed == app.relay.core.Missed.NO }.minByOrNull { it.at }
        if (missed > 0) Holds("$missed missed", true) else if (next != null) Holds("Next: ${dayAndTimeIn(c, next.at)}", true) else Holds(if (hidden.isEmpty()) "None set" else "None to show here", false)
    } }.collectAsStateWithLifecycle(null)
    val later by remember { a.dao.laterFlow(null).map { all -> val bad = all.count { it.later.failed.isNotEmpty() }; Holds(if (all.isEmpty()) "Nothing waiting" else if (bad > 0) "$bad could not go" else "${all.size} waiting", all.isNotEmpty()) } }.collectAsStateWithLifecycle(null)
    return KeptHolds(lists, stars, bells, later)
}

/** The way to something that was kept, and what is in it: the same figure stands there when its page is empty. Its knot is tied when there is something; otherwise the thread hangs loose. */
@Composable
private fun Kept(name: String, what: Bare, dye: Color, holds: Holds?, modifier: Modifier, onClick: () -> Unit) = Column(modifier.clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).clickable(role = Role.Button, onClick = onClick)) {
    val pale = Ui.c.text3; val ground = Ui.c.surface; val none = holds != null && !holds.any
    BareSign(what, Modifier.fillMaxWidth().height(72.dp), if (none) pale else dye)
    Say(name, Type.titleSmall, Modifier.padding(start = 14.dp, end = 10.dp, top = 6.dp))
    // The line keeps its place while the numbers come.
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 2.dp, bottom = 12.dp), androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(18.dp, 14.dp)) {
            if (holds == null) return@Canvas
            val y = size.height / 2; val w = 2.4.dp.toPx()
            if (holds.any) { thread(Offset(0f, y), Offset(size.width, y), dye, w); knot(center, dye, ground, 4.4.dp.toPx(), ring = 1.2.dp.toPx()) }
            else drawPath(Path().apply { moveTo(0f, y - 2.dp.toPx()); cubicTo(size.width * 0.35f, y - 6.dp.toPx(), size.width * 0.5f, y + 7.dp.toPx(), size.width * 0.72f, y + 1.dp.toPx()); quadraticTo(size.width * 0.86f, y - 3.dp.toPx(), size.width, y + 4.dp.toPx()) }, pale, style = Stroke(w * 0.8f, cap = StrokeCap.Round))
        }
        Whole(holds?.words ?: " ", Type.bodySmall, Modifier.weight(1f), Ui.c.text2)
    }
}

@Composable
fun ProfilePage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val m = me ?: return
    var name by rememberSaveable { mutableStateOf(m.name) }
    var about by rememberSaveable { mutableStateOf(m.about) }
    var handle by rememberSaveable { mutableStateOf(m.handle) }
    var found by rememberSaveable { mutableStateOf(m.discoverable) }
    var picture by rememberSaveable(stateSaver = Picture) { mutableStateOf<FileRow?>(null) }
    val own = LocalLooks.current.dye(m.id)
    var dye by rememberSaveable { mutableIntStateOf(Mark.dye(m.mark) ?: own) }
    var drawn by rememberSaveable { mutableStateOf(m.mark.substringAfter('|', "")) }
    val mark = Mark.of(dye, Mark.lines("$dye|$drawn"))
    val redrawn = mark != m.mark && (m.mark.isNotEmpty() || dye != own || drawn.isNotEmpty())
    var drop by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val changed = name.trim() != m.name || about.trim() != m.about || picture != null || drop || handle != m.handle || found != m.discoverable || redrawn
    val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val cloth = rememberCloth()
    // The cloth is yours as it will be: a colour that is chosen runs into it, and the mark is woven in while it is drawn.
    CompositionLocalProvider(LocalLooks provides Looks(mapOf(m.id to mark))) { PlaceStage("Profile", dyeOf(m.id), Figure.Mark(m.id), Modifier.imePadding(), cloth, onBack = { nav.back() }, stand = if (typing) Stand.SLIM else Stand.FULL, woven = true, actions = {
            Button("Save", small = true, enabled = changed && name.isNotBlank() && handle.length >= 3, busy = busy, modifier = Modifier.padding(end = 12.dp)) {
                busy = true
                a.run {
                    try {
                        if (handle != m.handle || found != m.discoverable) engine.account.setHandle(handle, found)
                        if (name.trim() != m.name || about.trim() != m.about || picture != null || drop || redrawn) engine.account.setProfile(name.trim(), about.trim(), picture, drop, if (redrawn) mark else null)
                        nav.done(Page.Profile)
                    } finally { busy = false }
                }
            }
        }) {
        // Each thing that is said about you has its knot on your thread, which takes the new colour with the cloth.
        val line = with(androidx.compose.ui.platform.LocalDensity.current) { Type.label.lineHeight.toDp() } // the label is the first line, however large the letters are
        val knot = @Composable { Modifier.tied(out = 20.dp, at = line / 2, short = 5.dp) }
        Threaded(cloth, dyeOf(m.id).solid, inside = PaddingValues(start = 20.dp, top = HEM_ROOM, end = 20.dp)) {
            Dyed(m.id) {
            PicturePick(m.id, name, picture?.let { "${it.path}:${it.key}" } ?: if (drop) null else m.picture, onPick = { picture = it; drop = false }, onDrop = { picture = null; drop = true })
            Refused("profile") // the service did not take the new picture: why, and try again
            Say("Your mark", Type.label, knot().padding(bottom = 8.dp), Ui.c.text2)
            MarkPad(drawn, dye) { drawn = it }
            Swatches(dye) { dye = it }
            Say(if (picture != null || m.picture != null && !drop) "Your picture is shown instead of the drawing. Your colour stays." else "Your drawing is shown wherever you have no picture.", Type.bodySmall, Modifier.padding(bottom = 16.dp), Ui.c.text2)
            }
            Field(name, { name = it.take(60) }, "Your name", knot(), keyboard = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            Spacer(Modifier.height(16.dp))
            Field(about, { about = it.take(200) }, "About", knot(), hint = "A line for the people you know", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Spacer(Modifier.height(16.dp))
            Field(handle, { handle = it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' }.take(24) }, "Handle", knot(), start = { Say("@", color = Ui.c.text3) }, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii),
                note = "3 to 24 letters, digits or underscores, starting with a letter.")
            Box(Modifier.padding(top = 12.dp).clip(Shape.m)) { Toggle("Let people find me by handle", "Anybody on the service who types your exact handle can ask to connect. Off: only your invitation works.", found) { found = it } }
            Say("Your name, picture and this line go only to your contacts and groups, encrypted. The service knows your handle.", Type.bodySmall, Modifier.padding(vertical = 16.dp), Ui.c.text2)
        }
    } }
}

/** A large round picture that can be changed. */
@Composable
fun PicturePick(id: String, name: String, ref: String?, group: Boolean = false, onPick: (FileRow) -> Unit, onDrop: () -> Unit) {
    val a = LocalActs.current
    val c = androidx.compose.ui.platform.LocalContext.current
    val pick = rememberGallery { u -> a.run { onPick(Attach.avatar(c, engine, u.first())) } }
    fun choose() = pick.open()
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(id, name, ref, 96.dp, Modifier.clip(Shape.full).clickable(onClickLabel = "Choose a picture") { choose() }, group)
        Row { Button(if (ref == null) "Add a picture" else "Change picture", kind = Btn.TEXT, small = true) { choose() }; if (ref != null) Button("Remove", kind = Btn.TEXT, small = true, onClick = onDrop) }
    }
}
