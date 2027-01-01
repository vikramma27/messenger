package app.relay.ui

import android.Manifest
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.relay.calls.tableSecret
import app.relay.Door
import app.relay.Graph
import app.relay.MainActivity
import app.relay.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import app.relay.calls.CallStrip
import app.relay.calls.callLine
import app.relay.core.Invite
import app.relay.graph

/** Null in tests, where screens are drawn without an activity of their own. */
val LocalHost = staticCompositionLocalOf<MainActivity?> { null }

/** How much room there is. */
enum class Room { COMPACT, MEDIUM, WIDE }

@Composable
fun room(): Room {
    val w = with(androidx.compose.ui.platform.LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (w >= 840.dp) Room.WIDE else if (w >= 600.dp) Room.MEDIUM else Room.COMPACT
}

/** A phone that lies down: often as broad as a tablet, but too low for a game beside a list. */
@Composable
internal fun low() = with(androidx.compose.ui.platform.LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

@Composable
fun Root(host: MainActivity, state: Graph.State) {
    val touched = remember { Touched() }
    val scope = androidx.compose.runtime.rememberCoroutineScope(); val dusk = remember { Dusk(scope) }
    CompositionLocalProvider(LocalTouch provides touched, LocalDusk provides dusk) { Box(Modifier.fillMaxSize().background(Ui.c.bg).noting(touched)) {
        Signed(host)
        when (state) {
            Graph.State.Opening -> Unit
            Graph.State.Locked -> LockedOut(host)
            is Graph.State.Broken -> BrokenPage(host, state.why)
            is Graph.State.Open -> {
                val e = state.engine
                val me by e.me.collectAsStateWithLifecycle()
                val s by e.settings.collectAsStateWithLifecycle()
                val locked by host.graph.lock.shown.collectAsStateWithLifecycle()
                val door by host.door.collectAsStateWithLifecycle()
                val acts = remember { Acts(host.graph, host.graph.scope).also { host.acts = it } }
                // The database tells this at every change of a chat, a draft or a message too: only other colours go on, or every open page would be drawn anew.
                val looks by remember(e) { e.dao.looksFlow().distinctUntilChanged().map(Looks::of) }.collectAsStateWithLifecycle(Looks())
                val out by e.signedOut.collectAsStateWithLifecycle(); val reading by host.graph.reading.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalLooks provides looks, LocalHost provides host, LocalActs provides acts, LocalSaid provides acts, LocalPictures provides { e.media.open(it) }, LocalHaptics provides s.haptics) {
                    val kept = rememberSaveableStateHolder() // after unlocking, the person is where they left
                    var started by remember { mutableStateOf(false) }
                    val cover = host.cover
                    val unlocked = remember { booleanArrayOf(false) }; if (locked) unlocked[0] = true // whoever comes through the lock has seen its cloths part already
                    val full = remember { arrayOfNulls<androidx.compose.ui.unit.Constraints>(1) }
                    // Behind the small window of a call the pages keep the size they had: a board is not made for the size of a stamp.
                    Box(Modifier.layout { page, room ->
                        val size = if (cover != null) full[0] ?: room else room.also { full[0] = it }
                        val p = page.measure(size)
                        layout(room.constrainWidth(p.width), room.constrainHeight(p.height)) { p.place(0, 0) }
                    }) { when {
                        locked -> LockScreen(host)
                        me != null && out > 0 && !reading -> SignedOutPage(host, host.graph, out)
                        // The last picture of the start is the empty chat list: the real one takes its place without a cut.
                        else -> Crossfade(me == null || !s.introDone, animationSpec = if (Ui.still) snap() else tween(200), label = "start") { begins ->
                            if (begins) { SideEffect { started = true }; Onboarding(host.graph, (door as? Door.Link)?.text) { host.door.value = null } }
                            else CompositionLocalProvider(LocalLanded provides started) { kept.SaveableStateProvider("pages") { Pages(host, door, !started && !unlocked[0]) } }
                        }
                    } }
                    // The lock is cut open over the pages; they can be touched while its two cloths still fall.
                    val shut = remember { booleanArrayOf(locked) }; var parts by remember { mutableStateOf(false) }
                    if (shut[0] != locked) { parts = shut[0]; shut[0] = locked }
                    if (parts && !locked) Parting(Ui.c.dyes[LOCK_DYE]) { parts = false }
                    LaunchedEffect(locked) { if (locked) host.graph.passing.value = null }
                    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (!host.isChangingConfigurations) host.graph.passing.value = null } // like the pages of a hidden chat, which close now too
                    if (!locked) {
                        AskCode(host)
                        Passes(host.graph.passing)
                        OldAppsAsk(acts)
                        Notes(acts) // not over the lock: a message such as "... is blocked" says something about the person. It shows after unlocking.
                    }
                    SosStrip(host.graph)
                    if (cover != null) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) { cover() }
                }
            }
        }
        DuskOver(dusk)
    } }
}

/** Short messages at the bottom, above everything; on a game table under the title, where they cover no key and no board. */
@Composable
fun Notes(acts: Acts, modifier: Modifier = Modifier) {
    val playing = acts.engine.open.collectAsStateWithLifecycle().value?.startsWith("game/") == true
    val still = Ui.still; val reader = androidx.compose.ui.platform.LocalAccessibilityManager.current
    var last by remember { mutableStateOf<Acts.Note?>(null) }; val away = remember { Animatable(0f) }
    LaunchedEffect(acts) { acts.graph.words.collect { acts.say(it) } }
    val n = acts.note
    LaunchedEffect(n) {
        if (n == null) { if (last != null && !still) away.animateTo(1f, tween(160)); last = null; return@LaunchedEffect }
        away.snapTo(0f); last = n
        if (n.stays) return@LaunchedEffect
        kotlinx.coroutines.delay(reader?.calculateRecommendedTimeoutMillis(n.rests, containsText = true, containsControls = n.action != null) ?: n.rests) // longer for whoever asked Android for more time
        if (acts.note === n) acts.clear()
    }
    Box(if (playing) modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp) else modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(bottom = 76.dp), if (playing) Alignment.TopCenter else Alignment.BottomCenter) {
        // Only its button takes touches; the notice itself must not block what lies under it. A rim in the colour of the page keeps it apart from a black button below.
        (n ?: last)?.let { x -> key(x) { if (!playing) androidx.compose.runtime.DisposableEffect(x) { onDispose { acts.noteTop = Float.MAX_VALUE } }
            Told(x, Modifier.onGloballyPositioned { if (!playing) acts.noteTop = it.positionInRoot().y }.widthIn(max = 600.dp).padding(horizontal = 12.dp, vertical = 10.dp).graphicsLayer { alpha = 1f - away.value; translationY = -12.dp.toPx() * away.value }.letDown(Ui.dye.solid).border(2.dp, Ui.c.bg, Shape.s).padding(2.dp)) { if (acts.note === x) { acts.clear(); x.onAction() } } } }
    }
}

@Composable
private fun Pages(host: MainActivity, door: Door?, opens: Boolean) {
    val dawn = rememberDawn(opens && door == null)
    val stack = rememberNavBackStack(Page.Home)
    val spot = rememberSaveable { mutableStateOf(Spot.CHATS) } // turning the phone must not lead back to the chats
    // A table somebody comes to from outside is there from the first picture of the pages on, also after the lock.
    val nav = remember(stack) { Nav(stack, spot).also { n -> host.nav = n; (door as? Door.Open)?.room?.let { n.table(it, host.graph.tableSecret(it)) } } }
    DisposableEffect(host) { host.paged = true; onDispose { host.paged = false } }
    val acts = LocalActs.current
    var link by remember { mutableStateOf<Invite?>(null) }
    var ring by remember { mutableStateOf<Door.Call?>(null) }
    LaunchedEffect(door) {
        when (door) {
            null -> return@LaunchedEffect
            // "Call back" outside the app: the chat with the missed call opens, and the call goes out from there.
            is Door.Call -> acts.engine.tx { chat(door.chat) }?.let { c -> fun go() { nav.talk(c.id); ring = door }; if (!c.locked) go() else { nav.home(); host.confirm("Open a hidden chat", ::go) } } ?: run { nav.home(); acts.say("This chat is no longer on this phone.") }
            is Door.Link -> Invite.parse(door.text, app.relay.BuildConfig.SCHEME)?.let { link = it } ?: acts.say(if (app.relay.core.Accounts.LinkCode.parse(door.text, app.relay.BuildConfig.SCHEME) != null) "This code links a device. Open it on the new phone, not here." else "This link is not an invitation, or it is damaged.")
            is Door.Open -> door.target.split('/', limit = 2).let { t ->
                when (t[0]) {
                    // A hidden chat opens from outside (a notification, a shortcut, a link) only after the lock.
                    "chat" -> acts.engine.tx { chat(t[1]) }?.let { c -> if (!c.locked) nav.talk(c.id) else { nav.home(); host.confirm("Open a hidden chat") { nav.talk(c.id) } } }
                    "note" -> acts.engine.me.value?.id?.let { me -> val c = acts.engine.tx { with(acts.chats) { notes() } }; if (!c.locked) nav.talk(me, write = true) else { nav.home(); host.confirm("Open a hidden chat") { nav.talk(me, write = true) } } } ?: nav.home()
                    "status" -> { nav.home(); nav.tab = Spot.STATUS; if (t.size > 1) nav.go(Page.Status(t[1])) else nav.tab = Spot.STATUS } // back from it: the place it belongs to
                    // This person's own SOS, or somebody's: that of a hidden chat behind the lock.
                    "sos" -> { nav.home(); if (t.size < 2 || t[1] == "safe") nav.go(Page.Sos(t.size > 1)) else acts.engine.tx { chat(t[1]) }?.let { c -> if (!c.locked) nav.go(Page.SosSeen(c.id)) else host.confirm("Open a hidden chat") { nav.go(Page.SosSeen(c.id)) } } }
                    // A reminder that rang: its chat's lists, notes and reminders, behind the lock for a hidden chat.
                    "together" -> acts.engine.tx { chat(t[1]) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Together(c.id)) else host.confirm("Open a hidden chat") { nav.go(Page.Together(c.id)) } } ?: nav.home()
                    "near" -> acts.engine.tx { chat(t[1]) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Near(c.id)) else host.confirm("Open a hidden chat") { nav.go(Page.Near(c.id)) } } ?: nav.home()
                    "listen" -> acts.engine.tx { chat(t[1]) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Listen(c.id)) else host.confirm("Open a hidden chat") { nav.go(Page.Listen(c.id)) } } ?: nav.home()
                    "nudge" -> t[1].split('/').let { (where, id) -> acts.engine.tx { chat(where) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Nudge(c.id, id)) else host.confirm("Open a hidden chat") { nav.go(Page.Nudge(c.id, id)) } } ?: nav.home() }
                    "wake" -> t[1].split('/').let { (where, id) -> acts.engine.tx { chat(where) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Wake(c.id, id)) else host.confirm("Open a hidden chat") { nav.go(Page.Wake(c.id, id)) } } ?: nav.home() }
                    "chain" -> t[1].split('/').let { (where, id) -> acts.engine.tx { chat(where) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Chain(c.id, id)) else host.confirm("Open a hidden chat") { nav.go(Page.Chain(c.id, id)) } } ?: nav.home() }
                    "thread" -> t[1].split('/').let { (where, id) -> acts.engine.tx { chat(where) }?.let { c -> nav.home(); if (!c.locked) nav.go(Page.Thread(c.id, id)) else host.confirm("Open a hidden chat") { nav.go(Page.Thread(c.id, id)) } } ?: nav.home() }
                    "game" -> nav.table(t[1], acts.graph.tableSecret(t[1]))
                    "asked" -> { nav.home(); nav.go(Page.Asked) }
                    "waiting" -> { nav.home(); nav.go(Page.Waiting(null)) }
                    "calls" -> { nav.home(); nav.tab = Spot.CALLS }
                    // The recording that plays, from Android's media controls; that of a hidden chat behind the lock.
                    "recording" -> acts.engine.tx { recording(t[1])?.let { it to (chat(it.chat)?.locked == true) } }?.let { (r, locked) -> nav.home(); if (!locked) nav.go(Page.Recorded(r.id)) else host.confirm("Open a hidden chat") { nav.go(Page.Recorded(r.id)) } } ?: nav.home()
                    "play" -> { nav.home(); nav.tab = Spot.PLAY }
                    "atlas" -> { nav.home(); nav.go(Page.Atlas()) }
                    "backup" -> { nav.home(); nav.go(Page.Backup) }
                    "update" -> { nav.home(); nav.go(Page.Settings("update")) }
                    "storage" -> { nav.home(); nav.go(Page.Settings("storage")) }
                    else -> nav.home()
                }
            }
            is Door.Share -> { nav.home(); nav.go(Page.Share(Outside.keep(door.text, door.files, door.chat))); if (door.left > 0) acts.say("Only the first ${door.files.size} of ${door.files.size + door.left} files were taken.") }
        }
        host.door.compareAndSet(door, null) // only this one: another may stand at the door already
    }
    OffersWalk(nav, door)
    // Everything of a hidden chat closes when the app goes, whatever page lies on top; not for the camera or a picker opened from there.
    val secret by remember { acts.dao.hiddenChatsFlow() }.collectAsStateWithLifecycle(emptyList(), minActiveState = androidx.lifecycle.Lifecycle.State.CREATED)
    if (stack.any { (it as? Page)?.ofChat in secret }) Private() // and nobody takes a picture of it, nor of what was opened from there
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        if (host.isChangingConfigurations || acts.graph.lock.tripping) return@LifecycleEventEffect
        val under = stack.dropLast(1).any { it is Page.Archive && it.locked } // the list of hidden chats itself closes and asks again
        if (under || stack.any { (it as? Page)?.ofChat in secret }) nav.home()
    }
    // Reminders that came while the phone could not show them are told once, when the app is open again.
    val untold by remember { acts.dao.untoldFlow() }.collectAsStateWithLifecycle(0)
    LaunchedEffect(untold) {
        if (untold == 0) return@LaunchedEffect
        acts.say(if (untold == 1) "1 reminder while you were away" else "$untold reminders while you were away", "Show") { nav.go(Page.Reminders) }
        acts.engine.tx { told() }
    }
    NewsOnce(nav, door == null && link == null && ring == null)
    CompositionLocalProvider(LocalNav provides nav, LocalDawn provides dawn) {
        val wide = room() == Room.WIDE
        val beside by rememberUpdatedState(wide)
        // A table has the whole window on a phone that lies down: beside the list a board had half of its size, too small for a finger.
        val alone = low() && stack.lastOrNull() is Page.Game
        val lists = rememberSaveableStateHolder() // the list comes back where it was left
        // Many phones have room for two pages when they are turned. The pages move to their other place then and stay as they are:
        // what was typed, chosen or begun in them would be gone if they were made anew.
        val tab = remember(nav) { movableContentOf { Tab(nav) } }
        val pages = remember(nav) { movableContentOf { Shown(stack, nav) { if (beside) Empty("Nothing open", "What you choose on the left opens here.") else Home(nav, tab) } } }
        // The line of a call stands under the clock: the pages begin right below it, and the clock takes the colour that can be read on the line.
        val line = callLine(host.graph)
        val white = Ui.c.onSuccess.luminance() > 0.5f
        DisposableEffect(line, white) { host.signs.line = if (line) white else null; onDispose { host.signs.line = null } }
        Column(Modifier.fillMaxSize()) {
            CallStrip(host.graph)
            Box(Modifier.weight(1f).fillMaxWidth().then(if (line) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else Modifier)) {
                if (wide && !alone && stack.lastOrNull() !is Page.Shapes) Row(Modifier.fillMaxSize()) {
                    Rail(nav)
                    Box(Modifier.width(360.dp).fillMaxHeight().clipToBounds()) { lists.SaveableStateProvider("tab") { tab() } }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Ui.c.line))
                    Box(Modifier.weight(1f).fillMaxHeight()) { pages() }
                } else if (alone) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { pages() } // clear of the camera and of buttons at the side
                else pages()
                ButtonGround(host.signs)
                VoiceStrip()
                if (dawn != null && room() == Room.COMPACT && stack.size == 1) Daybreak(dawn, firstBead())
            }
        }
        link?.let { FriendLink(it) { link = null } }
        val call = app.relay.calls.rememberCaller(); LaunchedEffect(ring) { ring?.let { call(it.chat, it.video); ring = null } }
        nav.met?.let { m -> MeetingOver(m) { if (nav.met === m) nav.met = null } }
    }
}

@Composable
private fun Shown(stack: MutableList<NavKey>, nav: Nav, home: @Composable () -> Unit) {
    PageStage(stack, { nav.back() }, pages(home), nav::cameStraight)
}

@Composable
private fun pages(home: @Composable () -> Unit): (NavKey) -> androidx.navigation3.runtime.NavEntry<NavKey> = remember(home) { entryProvider<NavKey> {
            entry<Page.Home> { home() }
            entry<Page.Talk> { Conversation(it.chat, it.jump, write = it.write, find = it.find, reply = it.reply) }
            entry<Page.Info> { ChatInfo(it.chat) }
            entry<Page.Members> { MembersPage(it.chat) }
            entry<Page.Gallery> { GalleryPage(it.chat) }
            entry<Page.Recordings> { ReelsPage(it.chat) }
            entry<Page.Recorded> { ReelPage(it.id) }
            entry<Page.Safety> { SafetyPage(it.who) }
            entry<Page.Viewer> { Viewer(it.file, it.chat) }
            entry<Page.Look> { FileLook(it.file) }
            entry<Page.MessageInfo> { MessageInfoPage(it.guid) }
            entry<Page.NewChat> { NewChatPage() }
            entry<Page.NewGroup> { NewGroupPage(it.add, it.temporary) }
            entry<Page.EditGroup> { EditGroupPage(it.chat) }
            entry<Page.Invite> { InvitePage() }
            entry<Page.InviteNumber> { InviteNumberPage() }
            entry<Page.Scan> { ScanPage(it.what) }
            entry<Page.Asked> { AskedPage() }
            entry<Page.Starred> { StarredPage() }
            entry<Page.Archive> { ArchivePage(it.locked) }
            entry<Page.Lists> { ListsPage() }
            entry<Page.OneList> { ListPage(it.id) }
            entry<Page.Journal> { JournalPage(it.chat, it.list, it.item) }
            entry<Page.New> { NewPage() }
            entry<Page.Reminders> { RemindersPage() }
            entry<Page.Together> { TogetherPage(it.chat) }
            entry<Page.Nudge> { NudgePage(it.chat, it.id) }
            entry<Page.Near> { NearPage(it.chat) }
            entry<Page.Then> { ThenPage(it.chat) }
            entry<Page.Sos> { SosPage(it.safe) }
            entry<Page.SosSeen> { SosSeenPage(it.chat) }
            entry<Page.Listen> { ListenPage(it.chat) }
            entry<Page.Chain> { ChainPage(it.chat, it.id) }
            entry<Page.NewChain> { NewChainPage(it.chat) }
            entry<Page.Worlds> { app.relay.worlds.WorldsPage() }
            entry<Page.Gravity> { app.relay.worlds.GravityPage(it.seed) }
            entry<Page.Garden> { app.relay.worlds.GardenPage(it.seed) }
            entry<Page.Atlas> { app.relay.worlds.AtlasPage(it.seed, it.chat, it.mine) }
            entry<Page.Shapes> { app.relay.worlds.ShapesPage(it.file) }
            entry<Page.Thread> { app.relay.worlds.ThreadPage(it.chat, it.id) }
            entry<Page.NewThread> { app.relay.worlds.NewThreadPage(it.chat) }
            entry<Page.Wake> { WakePage(it.chat, it.id) }
            entry<Page.Waiting> { WaitingPage(it.chat) }
            entry<Page.PickPlace> { PickPlacePage(it.chat) }
            entry<Page.SeePlace> { SeePlacePage(it.guid) }
            entry<Page.GiveCard> { GiveCardPage(it.chat) }
            entry<Page.Meeting> { MeetingPage(it.chat, it.guid) }
            entry<Page.Sketch> { SketchPage(it.chat) }
            entry<Page.Status> { StatusPage(it.who, it.seen) }
            entry<Page.NewStatus> { NewStatusPage(it.camera) }
            entry<Page.Camera> { CameraPage(it.chat, it.file, it.memory) }
            entry<Page.Profile> { ProfilePage() }
            entry<Page.You> { YouPage() }
            entry<Page.Settings> { SettingsPage(it.section) }
            entry<Page.Sounds> { SoundsPage(it.kind) }
            entry<Page.Walk> { WalkPage() }
            entry<Page.WalkMake> { WalkMakePage(it) }
            entry<Page.WalkSeen> { WalkSeenPage(it.chat, it.guid) }
            entry<Page.WalkOffer> { WalkOfferPage() }
            entry<Page.Devices> { DevicesPage() }
            entry<Page.Backup> { BackupPage() }
            entry<Page.Learned> { LearnedPage() }
            entry<Page.Vault> { VaultPage() }
            entry<Page.Game> { app.relay.calls.TableCall(it.room) { app.relay.games.GamePage(it.room, it.secret) } }
            entry<Page.NewGame> { app.relay.games.NewGamePage(it.kind, it.chat) }
            entry<Page.HeadToHead> { app.relay.games.HeadToHeadPage(it.with) }
            entry<Page.Share> { SharePage(it.id) }
            entry<Page.Bring> { BringPage(it.id) }
            entry<Page.Packs> { PacksPage(it.at) }
            entry<Page.Forward> { ForwardPage(it.guids) }
        }
    }

/** No screenshots and no preview in the list of recent apps while this is shown. */
@Composable
fun Private() {
    val host = LocalHost.current ?: return
    DisposableEffect(Unit) { host.guard(true); onDispose { host.guard(false) } }
}

@Composable
private fun LockedOut(host: MainActivity) {
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), androidx.compose.foundation.layout.Arrangement.Center) {
        Say("The data on this phone cannot be opened", Type.headline)
        Say("Android has replaced the key that protects it, for example after a repair or a change to the phone's lock. Nobody can bring that key back. Start again and restore your backup with its recovery key.", Type.body, Modifier.padding(vertical = 16.dp), Ui.c.text2)
        Button("Start again", kind = Btn.DANGER) { sure = true }
    }
    if (sure) Ask("Remove the unreadable data?", "It cannot be opened any more, on this phone or any other.", "Remove", onNo = { sure = false }) { host.graph.reset() }
}

/** What another app handed over, until the person has chosen a chat. */
object Outside {
    /** [chat]: picked in Android's share sheet. */
    class Parcel(val text: String, val files: List<android.net.Uri>, val chat: String? = null, /** A card of the person's own walk: the chosen numbers beside its picture. */ val walk: app.relay.core.WalkCard? = null)
    private val all = HashMap<Int, Parcel>()
    /** The number is by chance: one that counts from 1 in every process would find the chats chosen for something shared before. */
    fun keep(text: String, files: List<android.net.Uri>, chat: String? = null, walk: app.relay.core.WalkCard? = null): Int = kotlin.random.Random.nextInt(1, Int.MAX_VALUE).also { all[it] = Parcel(text, files, chat, walk) }
    operator fun get(id: Int) = all[id]
}

internal val NOTIFY = Manifest.permission.POST_NOTIFICATIONS
