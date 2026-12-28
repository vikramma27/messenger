package app.relay.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.semantics
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.R
import app.relay.core.Accounts
import app.relay.core.DeviceInfo
import app.relay.core.DeviceList
import app.relay.work.Backups
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val DAY = 86_400_000L

@Composable
fun DevicesPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val host = LocalHost.current
    var again by remember { mutableIntStateOf(0) }
    var bad by remember { mutableStateOf<String?>(null) }
    val list by produceState<DeviceList?>(null, again) { try { value = a.engine.account.devices(); bad = null } catch (x: CancellationException) { throw x } catch (x: Exception) { bad = explain(x) } }
    var drop by remember { mutableStateOf<DeviceInfo?>(null) }
    var link by remember { mutableStateOf(false) }
    val copying by a.engine.account.copying.collectAsStateWithLifecycle()
    val others by remember { a.engine.account.others }.collectAsStateWithLifecycle(emptyMap())
    if (link) return LinkPage { link = false; again++ }
    val cloth = rememberCloth(); val woad = Ui.c.dyes[4] // the colour of the settings, from where this page is opened
    PlaceStage("Devices", woad, Figure.Icon(R.drawable.ic_devices), cloth = cloth, onBack = { nav.back() }, woven = true) {
        val all = list
        Threaded(cloth, woad.solid, inside = PaddingValues(top = HEM_ROOM, bottom = 24.dp), gap = 12.dp) {
            Say("Every device has its own keys. Messages are encrypted for each of them separately.", Type.bodySmall, Modifier.padding(start = 20.dp, top = 6.dp, end = 20.dp), Ui.c.text2)
            if (all == null) copying?.let { k -> Card { Coming(k.done, k.all, "They come from your other device in the background. Keep it online until all are here.", Modifier.padding(16.dp)) } }
            if (all == null) { if (bad == null) Skeleton(2) else Box(Modifier.padding(horizontal = 16.dp)) { NoticeCard(bad!!, "Try again") { again++ } } }
            else {
                DeviceCard(all, copying, others, { drop = it }) { if (host?.canLock() == true) host.confirm("Link a device") { link = true } else link = true }
                Say(if (all.devices.size < 5) "Install the app on the other device and choose “Link to my other phone” there. Up to five devices can be linked." else "Five devices are linked, which is the most. Remove one to link another.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            }
        }
    }
    drop?.let { d -> Ask("Remove “${d.name}”?", "It is signed out at once. $SIGNED_OUT The chats on it stay there until they are erased on it, and it can be linked again.", "Remove", onNo = { drop = null }) { drop = null; a.run({ again++ }) { engine.account.removeDevice(d.id) } } }
}

/** The devices of the person on one thread, and at its dashed end the way to one more. */
@Composable
internal fun DeviceCard(all: DeviceList, copying: Accounts.Copying?, others: Map<Int, Accounts.Copying>, onDrop: (DeviceInfo) -> Unit, onLink: () -> Unit) {
    val ink = Ui.dye.solid; val c = Ui.c; val some = all.devices.sortedByDescending { it.id == all.current }
    // The devices hang on one thread, this phone first; a dashed end is left for the next one.
    Card {
        some.forEachIndexed { i, d ->
            if (i > 0) Line(Modifier.padding(start = 56.dp))
            val here = d.id == all.current
            val days = System.currentTimeMillis() / DAY - d.seenDay; val old = !here && days >= 30
            val gets = if (here) copying?.let { it.done to it.all } else others[d.id]?.let { it.done to it.all }
            val what = if (here) thisGadget() else gadget(d.name); val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
            var head by remember { mutableStateOf(0) } // how high the name with its sign is: the knot stands beside them, whatever follows below
            Column(Modifier.fillMaxWidth().drawBehind {
                val more = gets != null || !here && large
                val at = Offset(28.dp.toPx(), if (more && head > 0) 10.dp.toPx() + head / 2f else size.height / 2); val last = i == some.lastIndex
                if (i > 0) thread(Offset(at.x, 0f), at, ink, 3.dp.toPx())
                if (!last) thread(at, Offset(at.x, size.height), ink, 3.dp.toPx()) else if (some.size < 5) thread(at, Offset(at.x, size.height), c.lineStrong, 2.dp.toPx(), effect = future())
                // Tied: it is in use. An open ring: nobody has seen it for a month.
                knot(at, if (old) c.warn else ink, c.surface, (if (here) 10 else 8).dp.toPx(), open = old, ring = 3.dp.toPx())
            }.heightIn(min = 64.dp).padding(start = 52.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), Arrangement.Center) {
                Row(Modifier.onSizeChanged { head = it.height }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    GadgetSign(what)
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                        Say(d.name.ifEmpty { "Phone" }, Type.titleSmall)
                        Say(if (here) (if (what == Gadget.TABLET) "This tablet" else "This phone") else if (old) "Not seen for ${ago(days)}" else "Last used ${day(d.seenDay * DAY).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }}", Type.bodySmall, color = if (old) c.warn else c.text2)
                    }
                    if (!here && !large) Button("Remove", kind = Btn.TEXT, small = true) { onDrop(d) }
                }
                gets?.let { (n, of) -> Coming(n, of, if (here) "They come from your other device in the background. Keep it online until all are here." else "Keep this phone online until all are there.", Modifier.padding(start = 38.dp, end = 8.dp, top = 8.dp)) }
                if (!here && large) Button("Remove", Modifier.padding(start = 28.dp), Btn.TEXT, small = true) { onDrop(d) }
            }
        }
        // The dashed end of the thread is the way to the next one.
        if (some.size < 5) Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { onLink() }.drawBehind {
            val at = Offset(28.dp.toPx(), size.height / 2); val r = 10.dp.toPx(); val k = 4.4.dp.toPx(); val w = 2.2.dp.toPx()
            thread(Offset(at.x, 0f), at, c.lineStrong, 2.dp.toPx(), effect = future()); knot(at, ink, c.surface, r, open = true, ring = w)
            drawLine(ink, at - Offset(k, 0f), at + Offset(k, 0f), w, androidx.compose.ui.graphics.StrokeCap.Round); drawLine(ink, at - Offset(0f, k), at + Offset(0f, k), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }.heightIn(min = 72.dp).padding(start = 52.dp, end = 16.dp, top = 12.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_qr_code, tint = ink)
            Column(Modifier.weight(1f)) { Say("Link a device", Type.titleSmall, color = ink); Say(if (some.size == 4) "Room for one more" else "Room for ${5 - some.size} more", Type.bodySmall, color = c.text2) }
        }
    }
}

/** What a device is, as far as its name tells. */
internal enum class Gadget { PHONE, TABLET, COMPUTER, OTHER }
internal fun gadget(name: String): Gadget {
    val n = " ${name.lowercase()} "
    fun any(vararg w: String) = w.any { it in n }
    return when {
        any("tablet", "ipad", "matepad", "mediapad", " pad ", " tab ", "sm-t", "sm-x", "kindle") -> Gadget.TABLET
        any("laptop", "notebook", "macbook", "chromebook", "desktop", "computer", "windows", "linux", "imac", " pc ") -> Gadget.COMPUTER
        any("phone", "pixel", "galaxy", "sm-", "redmi", "oneplus", "moto", "nokia", "xperia", "huawei", "honor", "oppo", "vivo", "realme", "poco") -> Gadget.PHONE
        else -> Gadget.OTHER
    }
}
/** This one is known without its name. */
@Composable
private fun thisGadget() = if (androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600) Gadget.TABLET else Gadget.PHONE

/** So long ago, in weeks and then in months. */
internal fun ago(days: Long): String = if (days < 90) plural((days / 7).toInt(), "week") else plural((days / 30).toInt(), "month")

@Composable
private fun GadgetSign(what: Gadget) {
    val c = Ui.c.text2
    if (what == Gadget.OTHER) return Glyph(R.drawable.ic_devices, tint = c)
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val k = size.width / 24f; val s = androidx.compose.ui.graphics.drawscope.Stroke(2f * k, cap = androidx.compose.ui.graphics.StrokeCap.Round); val r = androidx.compose.ui.geometry.CornerRadius(2.4f * k)
        fun box(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(c, Offset(x * k, y * k), androidx.compose.ui.geometry.Size(w * k, h * k), r, s)
        when (what) {
            Gadget.PHONE -> { box(6.5f, 2.5f, 11f, 19f); drawLine(c, Offset(11 * k, 18.4f * k), Offset(13 * k, 18.4f * k), 1.8f * k, androidx.compose.ui.graphics.StrokeCap.Round) }
            Gadget.TABLET -> { box(1.6f, 4.5f, 20.8f, 15f); drawCircle(c, 1.1f * k, Offset(19.2f * k, 12 * k)) }
            else -> { box(4f, 4.5f, 16f, 11.5f); drawLine(c, Offset(1.6f * k, 19.6f * k), Offset(22.4f * k, 19.6f * k), 2.2f * k, androidx.compose.ui.graphics.StrokeCap.Round) }
        }
    }
}

/** Photos and files that come to a device by and by: the thread is as long as what has arrived. */
@Composable
private fun Coming(done: Int, all: Int, note: String, modifier: Modifier) = Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(4.dp)) {
    Say("Getting photos and files: $done of $all", Type.bodySmall)
    Sewing(done / all.coerceAtLeast(1).toFloat(), ink = Ui.dye.solid)
    Say(note, Type.bodySmall, color = Ui.c.text2)
}

/** The old phone's side of linking: a code, then the same six digits on both screens. */
@Composable
private fun LinkPage(onClose: () -> Unit) {
    val a = LocalActs.current
    var code by remember { mutableStateOf<Accounts.LinkCode?>(null) }
    var who by remember { mutableStateOf<Accounts.Newcomer?>(null) }
    var history by remember { mutableStateOf(true) }; var last by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    val me by a.engine.me.collectAsStateWithLifecycle(); val nav = LocalNav.current
    Private()
    // Stopping tells the new phone at once; it would otherwise wait out its five minutes.
    fun stop() { code?.let { c -> a.graph.scope.launch { runCatching { a.engine.account.refuse(c) } } }; onClose() }
    BackHandler(onBack = { if (!busy) stop() })
    LaunchedEffect(turn) {
        bad = null; who = null; code = null
        try {
            val c = a.engine.account.openLink()
            code = c
            who = a.engine.account.awaitNewcomer(c)
            if (who == null) { code = null; bad = "The code was not used in five minutes, so it no longer works." }
        } catch (x: CancellationException) { throw x } catch (x: Exception) { code = null; bad = explain(x) }
    }
    // The code hangs on a tag, like an invitation. Once the new phone has read it, the tag turns over, and on its back stand the digits to compare.
    val swing = rememberSwing(turn); val still = Ui.still
    val turned = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(who != null) { val to = if (who != null) 1f else 0f; if (still) turned.snapTo(to) else if (turned.value != to) turned.animateTo(to, androidx.compose.animation.core.tween(420, easing = Film.glide)) }
    val near = androidx.compose.ui.platform.LocalDensity.current
    val low = with(near) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() / fontScale.coerceIn(1f, 1.35f) } < 780.dp
    val side = if (low) 200.dp else 248.dp
    val tight = low && near.fontScale > 1.3f // then the digits, what to do when they differ and both keys still stand on one page
    // The words on both keys have one size and one line each: so large that the longer one has room on its key.
    val wide = with(near) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }.value.coerceAtMost(480f); val fit = minOf(near.fontScale, ((wide - 60f) * 0.6f - 40f) / 84f).coerceAtLeast(1f)
    val c = code; val n = who
    Dyed(me?.id.orEmpty()) { Column(Modifier.fillMaxSize()) {
        TopBar("Link a device", { if (!busy) stop() }, soft = false)
        val at = rememberScrollState(); val asks = n != null && c != null // the answer stands fast below, whatever the phone and the letters
        Column(Modifier.weight(1f).fades(at).verticalScroll(at).then(if (asks) Modifier else Modifier.safeBottom()), horizontalAlignment = Alignment.CenterHorizontally) {
            HungTag({ swing.value }, { turned.value }, back = {
                Column(Modifier.fillMaxWidth().heightIn(min = 132.dp).padding(top = if (tight) 0.dp else 4.dp), Arrangement.spacedBy(if (tight) 6.dp else 12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    if (n != null) { Say("Does “${n.name}” show the same digits?", Type.titleSmall, align = TextAlign.Center); Whole(n.check.chunked(3).joinToString(" "), Type.number, color = Ui.c.text) }
                }
            }) {
                Box(Modifier.heightIn(min = side).widthIn(min = side), Alignment.Center) {
                    when {
                        bad != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) { Say(bad!!, Type.body, align = TextAlign.Center); Button("Show a new code", kind = Btn.TONAL, small = true) { turn++ } }
                        c != null -> Qr(c.text(BuildConfig.SCHEME), Modifier.size(side), "Code for linking a device")
                        else -> Spinner(36.dp)
                    }
                }
            }
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = if (tight) 12.dp else 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                if (n != null && c != null) {
                    Say(if (tight) "If they differ, tap “Stop”." else "If the digits differ, somebody else read your code. Tap “Stop”.", Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center)
                    if (!tight) Card(out = 0.dp) { Toggle("Copy my chats", "Chats appear on the new device at once. Photos and files follow in the background while this phone is online.", history, enabled = !busy) { history = it } }
                } else if (bad == null) {
                    Say("On the new device, open the app, choose “Link to my other phone” and point its camera at this code.", Type.body, align = TextAlign.Center)
                    Say("Show it to nobody. It works once, for five minutes.", Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center)
                }
            }
        }
        if (n != null && c != null) Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().align(Alignment.CenterHorizontally).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp).safeBottom().heightIn(min = 56.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (busy) { Spinner(); Say("Copying. Keep both apps open.", Type.body) }
            else {
                val one: @Composable (@Composable () -> Unit) -> Unit = { key -> androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(near.density, fit), LocalLetters provides fit) { key() } }
                one { Button("Stop", Modifier.weight(if (tight) 0.8f else 1f), Btn.TONAL) { stop() } }
                fun link(copy: Boolean) { busy = true; a.run({ a.say(if (copy) "“${n.name}” is linked. Keep this phone online while it gets the photos and files." else "“${n.name}” is linked"); me?.let { nav.met = Met(it.id, n.check, it.name, n.name, it.picture) }; onClose() }) { try { engine.account.admit(c, n, copy) } finally { busy = false } } }
                // On a low phone with large letters there is no room for the switch, or it lies below the edge: what nobody has seen is asked now.
                one { Button("They match", Modifier.weight(if (tight) 1.2f else 1f)) { if (tight || at.canScrollForward) last = true else link(history) } }
                if (last) Sheet({ last = false }) {
                    Private()
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
                        Say("Copy my chats?", Type.title)
                        Say("Chats appear on the new device at once. Photos and files follow in the background while this phone is online.", Type.body, color = Ui.c.text2)
                        Button("Copy my chats", Modifier.fillMaxWidth()) { last = false; link(true) }
                        Button("Link without them", Modifier.fillMaxWidth(), Btn.TONAL) { last = false; link(false) }
                    }
                }
            }
        }
    } }
}

// ---- backup

@Composable
fun BackupPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val host = LocalHost.current
    val c = LocalContext.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var again by remember { mutableIntStateOf(0) }
    val key by produceState<String?>("", again) { value = a.engine.account.recoveryKey() }
    var make by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) {
            runCatching { c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            busy = true
            a.run({ a.say("Backup finished") }) { try { engine.save { it.copy(backupFolder = u.toString(), backupError = "") }; Backups.plan(c); Backups.run(c, engine) } finally { busy = false } }
        }
    }
    val file = rememberPlace(trip = false) { u, down ->
        run { busy = true; a.run({ a.say(placed("The copy is saved", down)) }) { try { Backups.single(c, u) { engine.account.backup(it, engine.settings.value.backupMedia) } } finally { busy = false } } }
    }
    /** The place a new code is chosen for. Where the choice of a place was lost with the app, the page begins anew. */
    var code by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val attics = a.graph.attics
    if (code != null && code == attics.goal.place) return CloudCode({ code = null; attics.chooseNothing() }) { code = null; again++ }
    var place by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (place) return PlacePage(attics, attics.typed, s.atticPlace.isNotEmpty() && attics.grant.possible, if (!s.attic) null else if (s.atticPlace == app.relay.work.Way.OTHER) "your cloud" else cloudName(s.atticPlace), { place = false }) { place = false }
    val cloud = s.attic || attics.grant.possible || s.atticPlace.isNotEmpty() || attics.next != null
    if (make) return NewKeyPage({ make = false }) { make = false; again++; if (s.backupFolder.isEmpty()) folder.launch(Backups.start) }
    BackHandler(busy) { a.say("Wait for the backup to finish.") }
    val on = key != null && s.backupFolder.isNotEmpty()
    val cloth = rememberCloth(); val woad = Ui.c.dyes[4]
    PlaceStage("Backup", woad, Figure.Icon(R.drawable.ic_backup), cloth = cloth, onBack = { nav.back() }, woven = true) {
        Threaded(cloth, woad.solid, inside = PaddingValues(top = HEM_ROOM, bottom = 24.dp)) { Column(Modifier.oneColumn().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (cloud) CloudCard(s, !busy, { place = true }) { code = attics.goal.place }
            if (key == null && cloud) {
                Section("Or a file of your own", side = 4.dp)
                Say("The same, as one encrypted file every day in a folder you choose, such as a memory card. A recovery key of 30 letters opens it.", Type.body, Modifier.padding(4.dp), Ui.c.text2)
                Button("Use a folder", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_folder) { make = true }
                return@Column
            }
            if (key == null) {
                Say("There is no copy of your chats anywhere else: the service deletes messages as soon as they arrive. If this phone is lost, only a backup brings your account, chats and contacts back.", Type.body, Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp, bottom = 4.dp), Ui.c.text2)
                Button("Turn backups on", Modifier.fillMaxWidth(), icon = R.drawable.ic_backup) { make = true }
                OwnCloud(!busy) { place = true }
                return@Column
            }
            if (s.backupError.isNotEmpty()) NoticeCard(when (s.backupError) { "folder" -> "The folder for backups can no longer be opened."; "full" -> "The last backup could not be written: the phone or the folder is full."; else -> "The last backup could not be written. Check the free space in the folder." }, if (s.backupError == "folder") "Choose again" else "Try again") {
                if (s.backupError == "folder") folder.launch(Backups.start) else { busy = true; a.run { try { Backups.run(c, engine) } finally { busy = false } } }
            }
            if (cloud) Section(if (on) "The file in your folder" else "Or a file of your own", side = 4.dp)
            Card(out = 0.dp, tie = true) {
                val late = Backups.health(s.copy(attic = false), true, System.currentTimeMillis()).let { it != null && (on || !s.attic) }
                Item(if (!on) "No folder chosen" else if (s.backupLast > 0) "Last backup ${dayAndTimeIn(c, s.backupLast)}" else "No backup yet", if (on) "A new one every day. The last three are kept." else "Choose where the encrypted file is kept.", R.drawable.ic_backup, danger = late, end = { if (busy) Spinner() }); Line()
                Item("Folder", folderName(s.backupFolder).ifEmpty { "Choose" }, R.drawable.ic_folder, enabled = !busy) { folder.launch(Backups.start) }; Line()
                Toggle("With photos, videos and files", "Without them the backup is small, and media has to be asked for again.", s.backupMedia, enabled = !busy, icon = R.drawable.ic_image) { x -> a.run { engine.save { it.copy(backupMedia = x) } } }
            }
            if (on) Button("Back up now", Modifier.fillMaxWidth(), busy = busy) { busy = true; a.run({ a.say("Backup finished") }) { try { Backups.run(c, engine) } finally { busy = false } } }
            Button("Save one copy elsewhere", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { file(Backups.name(System.currentTimeMillis())) }
            Card(out = 0.dp, tie = true) {
                Item("Show the recovery key", "Without it nobody can open a backup, you included.", R.drawable.ic_key) { if (host?.canLock() == true) host.confirm("Show the recovery key") { show = true } else show = true }; Line()
                Item("Make a new key", "Older backup files keep needing the old one. The copy in your cloud takes the new one by itself.", R.drawable.ic_restart_alt, enabled = !busy) { make = true }
            }
            if (!cloud) OwnCloud(!busy) { place = true }
            Say("Pick a folder that is copied off this phone, such as a memory card or a folder your computer syncs. The file is encrypted before it is written, so the place does not have to be secret. The vault is not part of the backup; export from it what you want to keep. Wallpapers stay on this phone too.", Type.bodySmall, Modifier.padding(4.dp), Ui.c.text2)
        } }
    }
    if (show) Sheet({ show = false }) { Private(); Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) { Say("Recovery key", Type.title); KeyBlock(key.orEmpty()); Button("Copy", kind = Btn.TONAL, icon = R.drawable.ic_content_copy) { copy(c, spaced(key.orEmpty()), true) } } }
}

private fun spaced(key: String) = key.chunked(5).joinToString("-")

private fun folderName(tree: String): String = if (tree.isEmpty()) "" else runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)).let { it.substringAfter(':').ifEmpty { it.substringBefore(':') } } }.getOrDefault("Chosen folder")

/**
 * The key on a patch that is sewn on once round. One thread leads through its groups in the order they are read: out of one group into the
 * number of the next, and from the end of a line back to the beginning of the one below.
 */
@Composable
private fun KeyBlock(key: String) {
    val groups = key.chunked(5); val ink = Ui.dye.solid; val on = Ui.dye.onSolid; val near = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface2).sewn(ink, 24.dp, fresh = true, done = false).padding(horizontal = 16.dp, vertical = 20.dp)) {
        val across = if (maxWidth > 420.dp && near.fontScale <= 1.25f) 3 else 2; val cell = maxWidth / across
        // All groups in one size: the largest at which the widest of them stands beside its number, with a piece of thread after it.
        val ruler = androidx.compose.ui.text.rememberTextMeasurer(); val ball = 20.dp; val room = with(near) { (cell - ball - 6.dp - 16.dp).toPx() }
        val letters = (LocalLetters.current ?: near.fontScale) / near.fontScale // a sheet knows only the size of the phone's letters
        val (look, wide) = remember(key, room, near, letters) {
            // Tried and measured, not calculated: Android sets small letters larger than their share.
            fun at(k: Float) = Type.title.run { copy(fontSize = fontSize * (letters * k), lineHeight = lineHeight * (letters * k), letterSpacing = (1.5f * k).sp) }.let { s -> s to groups.map { ruler.measure(it, s, softWrap = false).size.width.toFloat() } }
            generateSequence(1f) { it - 0.05f }.takeWhile { it > 0.4f }.map(::at).firstOrNull { it.second.max() <= room } ?: at(0.4f)
        }
        val high = maxOf(lineHigh(look), ball) + 4.dp; val gap = 22.dp; val digit = Type.captionBold
        Column(Modifier.fillMaxWidth().drawBehind {
            val r = ball.toPx() / 2; val c = cell.toPx(); val h = high.toPx(); val g = gap.toPx(); val w = 2.4.dp.toPx(); val pad = 6.dp.toPx(); val end = size.width - w
            fun y(row: Int) = row * (h + g) + h / 2
            groups.indices.forEach { i ->
                val row = i / across; val col = i % across; val from = col * c + 2 * r + pad + wide[i] + pad; val m = y(row)
                if (i < groups.lastIndex) {
                    if (col < across - 1) thread(Offset(from, m), Offset((col + 1) * c, m), ink, w)
                    else { // round the end of the line and back below it
                        val low = m + h / 2 + g / 2; val b = minOf(8.dp.toPx(), end - from).coerceAtLeast(1f)
                        drawPath(androidx.compose.ui.graphics.Path().apply {
                            moveTo(from, m); lineTo(end - b, m); quadraticTo(end, m, end, m + b); lineTo(end, low - b); quadraticTo(end, low, end - b, low)
                            lineTo(r + b, low); quadraticTo(r, low, r, low + b); lineTo(r, y(row + 1) - r)
                        }, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
            }
        }, Arrangement.spacedBy(gap)) {
            groups.chunked(across).forEachIndexed { y, row -> Row(Modifier.fillMaxWidth().height(high), verticalAlignment = Alignment.CenterVertically) {
                row.forEachIndexed { x, it -> val n = y * across + x + 1
                    Row(Modifier.width(cell).clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString("Group $n: ${it.toList().joinToString(" ")}") }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(ball).clip(Shape.full).background(ink), Alignment.Center) { androidx.compose.foundation.text.BasicText("$n", style = digit.copy(color = on, fontSize = with(near) { 12.dp.toSp() }, lineHeight = with(near) { 14.dp.toSp() })) }
                        androidx.compose.foundation.text.BasicText(it, style = look.copy(color = Ui.c.text), softWrap = false, maxLines = 1)
                    }
                }
            } }
        }
    }
}

/** Shows a new key and lets nobody go on before a part of it was typed from paper. */
@Composable
private fun NewKeyPage(onClose: () -> Unit, onDone: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    // The key on the screen stays the same through the lock and a look into another app: it may be on paper already.
    val kept = rememberKept("new-key", kotlinx.serialization.serializer<String>()) { a.engine.account.newRecoveryKey() }
    val key = kept.value
    val part = androidx.compose.runtime.saveable.rememberSaveable { (0..5).random() }
    var check by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    Private()
    BackHandler { if (check) check = false else onClose() }
    val tight = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() / fontScale } < 640.dp // there the key itself needs the room
    Column(Modifier.fillMaxSize().imePadding()) { // around the part that moves: inside it, the part behind the keyboard would count as in sight
        TopBar(if (check) "Check the key" else "Your recovery key", { if (check) check = false else onClose() })
        val at = rememberScrollState()
        Column(Modifier.weight(1f).fillMaxWidth().fades(at).verticalScroll(at).oneColumn().padding(20.dp).then(if (check) Modifier.safeBottom() else Modifier), Arrangement.spacedBy(16.dp)) {
            if (!check) {
                if (!tight) BareSign(Bare.SPOOL, Modifier.fillMaxWidth().height(120.dp)) // the same spool that stands for a backup while one is brought back
                Say("Write this down and keep it away from this phone. It is the only thing that opens a backup. Nobody can give it to you again.", Type.body, color = Ui.c.text2)
                KeyBlock(key)
                Button("Copy", kind = Btn.TONAL, icon = R.drawable.ic_content_copy) { copy(c, spaced(key), true) }
            } else {
                val names = listOf("first", "second", "third", "fourth", "fifth", "sixth")
                val same = a.engine.account.let { it.tidy(typed.padEnd(30, '0'))?.take(5) } == key.substring(part * 5, part * 5 + 5) && typed.count { it.isLetterOrDigit() } == 5
                Say("Type the ${names[part]} group from your note.", Type.body, color = Ui.c.text2)
                Field(typed, { typed = it.take(6).uppercase() }, "Five letters and digits", bad = typed.length >= 5 && !same, note = if (typed.length >= 5 && !same) "That is not the ${names[part]} group." else null)
                Button("Turn backups on", Modifier.fillMaxWidth(), enabled = same) { a.run({ onDone() }) { engine.account.setRecoveryKey(key); engine.save { it.copy(backupNoted = true) } } }
            }
        }
        // The way on is in sight, however low the phone and large the letters.
        if (!check) Button("I have written it down", Modifier.fillMaxWidth().oneColumn().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp).safeBottom()) { check = true }
    }
}
