package app.relay.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
fun copy(c: Context, text: String, private: Boolean = false) {
    val clip = ClipData.newPlainText("text", text)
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
    val e = LocalActs.current.engine
    val me by e.me.collectAsStateWithLifecycle()
    val hidden = e.settings.collectAsStateWithLifecycle().value.vaultHidden
    val ring = rememberMyRing()
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        TopBar("You", { nav.back() }, line = scroll.value > 0)
        Column(Modifier.weight(1f).verticalScroll(scroll).safeBottom()) {
            me?.let { m ->
                val up = ring?.up == true
                // Your own cloth, as on the settings: whoever is you looks the same everywhere.
                val dye = dyeOf(m.id)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp).clip(Shape.l).cloth(dye.cloth).padding(horizontal = 14.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(88.dp), Alignment.Center) {
                        Box(Modifier.size(76.dp).myRing(ring, dye.onCloth, 5.dp).clip(Shape.full)
                            .combinedClickable(onClickLabel = if (up) "Show my status" else "Edit my profile", onLongClickLabel = if (up) "Edit my profile" else null, onLongClick = if (up) ({ nav.go(Page.Profile) }) else null) { nav.go(if (up) Page.Status(m.id) else Page.Profile) }
                            .semantics { contentDescription = if (up) myRingWords(ring!!) else "Your picture" }) { Avatar(m.id, m.name, m.picture, 76.dp) }
                    }
                    Column(Modifier.weight(1f)) {
                        Say(m.name, Type.title, color = dye.onCloth, lines = 2)
                        Say("@${m.handle}", Type.bodySmall, color = dye.onCloth, lines = 1)
                        Say("${dye.name} thread", Type.bodySmall, color = dye.onCloth, lines = 1)
                    }
                }
            }
            Card {
                Item("Edit profile", "Name, picture, mark and handle", R.drawable.ic_edit) { nav.go(Page.Profile) }
                if (ring != null && ring.up) { Line(); Item("My status", if (ring.sending != null) "Being sent" else "${plural(ring.parts, "part")} \u00b7 ${leftWords(ring.ends, ring.now)}" + if (ring.viewers.isNotEmpty()) " \u00b7 seen by ${ring.viewers.size}" else "", R.drawable.ic_status) { me?.let { nav.go(Page.Status(it.id)) } } }
                Line(); Item("Show my invitation", "A code that connects one person with you", R.drawable.ic_qr_code) { nav.go(Page.Invite()) }
                if (!hidden) { Line(); Item("Vault", "Photos, documents and notes behind their own PIN", R.drawable.ic_key) { nav.go(Page.Vault) } }
            }
            Section("Kept for you")
            val own = me?.let { dyeOf(it.id).solid } ?: Ui.dye.solid
            Pair2({ Kept("Lists", Bare.TICKS, own, it) { nav.go(Page.Lists) } }, { Kept("Starred messages", Bare.STAR, own, it) { nav.go(Page.Starred) } })
            Pair2({ Kept("Reminders", Bare.BELL, own, it) { nav.go(Page.Reminders) } }, { Kept("Scheduled messages", Bare.CLOCK, own, it) { nav.go(Page.Waiting(null)) } })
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

/** Two things side by side, equally high. */
@Composable
private fun Pair2(one: @Composable (Modifier) -> Unit, two: @Composable (Modifier) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp).height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
    one(Modifier.weight(1f).fillMaxHeight()); two(Modifier.weight(1f).fillMaxHeight())
}

/** The way to something that was kept: the same figure stands there when its page is empty. */
@Composable
private fun Kept(name: String, what: Bare, dye: Color, modifier: Modifier, onClick: () -> Unit) = Column(modifier.clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).clickable(role = Role.Button, onClick = onClick)) {
    BareSign(what, Modifier.fillMaxWidth().height(72.dp), dye)
    Say(name, Type.titleSmall, Modifier.padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 12.dp))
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
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Profile", { nav.back() }) {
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
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).safeBottom()) {
            CompositionLocalProvider(LocalLooks provides Looks(mapOf(m.id to mark))) { Dyed(m.id) {
            PicturePick(m.id, name, picture?.let { "${it.path}:${it.key}" } ?: if (drop) null else m.picture, onPick = { picture = it; drop = false }, onDrop = { picture = null; drop = true })
            Refused("profile") // the service did not take the new picture: why, and try again
            Say("Your mark", Type.label, Modifier.padding(bottom = 8.dp), Ui.c.text2)
            MarkPad(drawn, dye) { drawn = it }
            Swatches(dye) { dye = it }
            Say(if (picture != null || m.picture != null && !drop) "Your picture is shown instead of the drawing. Your colour stays." else "Your drawing is shown wherever you have no picture.", Type.bodySmall, Modifier.padding(bottom = 16.dp), Ui.c.text2)
            } }
            Field(name, { name = it.take(60) }, "Your name", keyboard = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            Spacer(Modifier.height(16.dp))
            Field(about, { about = it.take(200) }, "About", hint = "A line for the people you know", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Spacer(Modifier.height(16.dp))
            Field(handle, { handle = it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' }.take(24) }, "Handle", start = { Say("@", color = Ui.c.text3) }, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii),
                note = "3 to 24 letters, digits or underscores, starting with a letter.")
            Box(Modifier.padding(top = 12.dp).clip(Shape.m)) { Toggle("Let people find me by handle", "Anybody on the service who types your exact handle can ask to connect. Off: only your invitation works.", found) { found = it } }
            Say("Your name, picture and this line go only to your contacts and groups, encrypted. The service knows your handle.", Type.bodySmall, Modifier.padding(vertical = 16.dp), Ui.c.text2)
        }
    }
}

/** A large round picture that can be changed. */
@Composable
fun PicturePick(id: String, name: String, ref: String?, group: Boolean = false, onPick: (FileRow) -> Unit, onDrop: () -> Unit) {
    val a = LocalActs.current
    val c = androidx.compose.ui.platform.LocalContext.current
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> a.graph.lock.returned(u != null); if (u != null) a.run { onPick(Attach.avatar(c, engine, u)) } }
    fun choose() = a.graph.lock.trip().also { pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(id, name, ref, 96.dp, Modifier.clip(Shape.full).clickable(onClickLabel = "Choose a picture") { choose() }, group)
        Row { Button(if (ref == null) "Add a picture" else "Change picture", kind = Btn.TEXT, small = true) { choose() }; if (ref != null) Button("Remove", kind = Btn.TEXT, small = true, onClick = onDrop) }
    }
}
