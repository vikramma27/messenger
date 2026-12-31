package app.relay.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Attic
import app.relay.core.Settings
import app.relay.core.ShelfTrouble
import app.relay.work.Drive
import app.relay.work.Grant
import app.relay.work.Way
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin

/**
 * Asks Google for this app's own folder, on Google's own page when it wants to ask the person. The result is a function to start with:
 * [onOpen] runs once the folder is open, [onNot] with a sentence when it is not. No sentence: the person went back.
 */
@Composable
internal fun rememberDrive(grant: Grant, onNot: (String?) -> Unit, onOpen: () -> Unit): (Boolean) -> Unit {
    val scope = rememberCoroutineScope()
    val open by rememberUpdatedState(onOpen); val not by rememberUpdatedState(onNot)
    fun heard(a: Grant.Answer) = if (a is Grant.Answer.Pass) open() else not(if (a is Grant.Answer.No) "Google did not open the folder. On its page, leave the tick for this app's own data in Drive." else null)
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) not(null) else try { heard(grant.read(r.data ?: Intent())) } catch (_: java.io.IOException) { not(NO_GOOGLE) }
    }
    return { choose ->
        scope.launch {
            try {
                when (val a = grant.ask(choose)) { is Grant.Answer.Page -> page.launch(IntentSenderRequest.Builder(a.go).build()); else -> heard(a) }
            } catch (x: CancellationException) { throw x } catch (_: Exception) { not(NO_GOOGLE) }
        }
    }
}
private const val NO_GOOGLE = "Google could not be reached. Check your network and try again."

/** The part of the page Backup about the person's own cloud. [onCode]: the page asks for a new code of six digits. [onPlace]: it asks for a cloud other than Google's; the one named, or empty: the one of now, or the list of them. */
@Composable
internal fun CloudCard(s: Settings, enabled: Boolean, onPlace: (String) -> Unit, onCode: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val attics = a.graph.attics
    val e = a.engine
    val going by e.attic.now.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var other by rememberSaveable { mutableStateOf<Attic.Found?>(null) }
    /** At which place that was found: Android may have closed the app meanwhile, and then the choice of a new place is lost. */
    var met by rememberSaveable { mutableStateOf("") }
    var off by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }
    var stuck by remember { mutableStateOf<String?>(null) }
    /** What lies nowhere but in the Drive: asked about before it is deleted there, or before the person turns to another account. */
    var only by remember { mutableStateOf<Attic.OnlyThere?>(null) }
    /** To where the person turns meanwhile: another "account" at Google, or another "place". */
    var leaves by remember { mutableStateOf<String?>(null) }
    var back by remember { mutableStateOf(0) }
    var pass by remember { mutableStateOf(false) }; val host = LocalHost.current
    val held by produceState(0 to 0L, going == null, s.atticLast) { value = e.attic.held() }
    val lying by remember { e.attic.cloud() }.collectAsState(null); val over = lying?.takeIf { s.atticPlace.isNotEmpty() }?.over ?: 0; val overBytes = lying?.overBytes ?: 0L
    val owner by produceState<Drive.Owner?>(null, s.attic, s.atticError) { if (s.attic) value = attics.owner(e) }
    /** Looks what lies at the place the person chose, and goes on from there. [told]: they know that some files lie only at the place of before. */
    fun meet(told: Boolean = false) { busy = true; a.graph.scope.launch {
        try {
            if (!told && attics.moves) onlyThere(a, second = attics.goal.place.let { it.isNotEmpty() && it != Way.BLOMP })?.let { only = it; leaves = "place"; return@launch }
            when (val f = e.attic.look(attics.goal)) {
                // Only allowed again, or another account of the same person: the code stays as it is.
                Attic.Found.MINE -> if (e.attic.known()) { attics.turn(e); e.attic.goOn(attics.goal); attics.settle(e); attics.owner(e); copy(a) } else onCode()
                Attic.Found.NOTHING -> onCode()
                else -> { met = attics.goal.place; other = f }
            }
        } catch (x: CancellationException) { throw x } catch (x: Exception) {
            val lost = x is ShelfTrouble && x.why == ShelfTrouble.Why.ASK && attics.goal.place.isNotEmpty()
            attics.chooseNothing(); a.say(explain(x)); if (lost) onPlace("")
        } finally { busy = false }
    } }
    val connect = rememberDrive(attics.grant, { busy = false; attics.chooseNothing(); if (it != null) a.say(it) }) { meet() }
    fun start(choose: Boolean) { busy = true; attics.chooseGoogle(); connect(choose) }
    LaunchedEffect(Unit) { attics.next?.let { if (other == null || met != it.shelf.place) { other = null; if (it.shelf.place.isEmpty()) start(true) else meet() } } } // back from the page of the places
    /** Where the copy will lie once the person goes on; and what the page speaks of: while it is on, where it lies. */
    val then = attics.next?.shelf?.place ?: s.atticPlace
    val place = if (s.attic) s.atticPlace else then
    val name = cloudName(place); val short = cloudShort(place); val google = place.isEmpty()
    /** Where no "your" stands before it. */
    val called = if (place == Way.OTHER) "your cloud" else name

    val at = going
    val part by animateFloatAsState(if (at == null) (if (s.atticLast > 0 && s.attic) 1f else 0f) else if (!at.files) 0.12f * at.part() else 0.12f + 0.88f * at.part(), tween(500), label = "cloth")
    val large = LocalDensity.current.fontScale > 1.25f
    // On a low screen, or with large letters, the picture is smaller: the tag has to be read, and the button below it seen.
    val small = large || lowScreen()
    val side = if (small) 48.dp else 72.dp; val high = if (small) 88.dp else 132.dp
    val trouble = if (s.attic && at == null) s.atticError else ""
    /** What is missing there yet: new messages, or photos that wait for Wi-Fi. */
    val newer by produceState(false, s.attic, s.atticLast, s.atticError, s.atticMedia, s.atticMobile, at == null) { value = s.attic && at == null && e.attic.due() }
    val since = if (s.atticLast > 0) "In your $short since ${dayAndTimeIn(c, s.atticLast)}" else ""
    fun whole(bytes: Long) = size(c, bytes).replace(' ', '\u00a0') // a number and its unit stay on one line
    val lies = if (over > 0) listOfNotNull("In your $name: the chats" + if (held.first > 0) ", and ${plural(held.first, "photo or file", "photos and files")}, ${whole(held.second)}" else "", "In your Google Drive: ${if (s.atticBeside) "the chats, and " else ""}${plural(over, "photo or file", "photos and files")}, ${whole(overBytes)}").joinToString("\n") else if (held.first > 0) "The chats, and ${plural(held.first, "photo or file", "photos and files")}, ${whole(held.second)}" else "The chats"
    Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
        TwinCloth(part, moving = at != null, on = s.attic, Modifier.padding(vertical = 4.dp), loose = if (trouble.isEmpty()) null else if (trouble == Attic.PHONE_FULL) Loose.HERE else Loose.THERE, side = side, high = high)
        if (s.attic) {
            // The answer hangs from the knot between the two: it stands [CLOUD_OUT] of a cloth, halved, to the left of the middle.
            val swing = rememberSwing(trouble)
            Box(Modifier.fillMaxWidth().padding(top = 4.dp + high / 2 + side * 0.215f + 20.dp, end = side * CLOUD_OUT), Alignment.TopCenter) {
                PaperTag(if (small) 16.dp else 22.dp, Modifier.widthIn(max = 340.dp).semantics(mergeDescendants = true) { if (at == null) liveRegion = LiveRegionMode.Polite }, edge = if (trouble.isEmpty()) Ui.c.lineStrong else Ui.c.danger, wrong = trouble.isNotEmpty(), swing = { swing.value }) {
                    @Composable fun told(title: String, note: String) { Say(title, Type.titleSmall, align = TextAlign.Center); if (note.isNotEmpty()) Say(note, Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center) }
                    when {
                        at != null && !at.files -> told("Copying the chats", "Photos and files follow.")
                        at != null -> { told("${size(c, at.done)} of ${size(c, at.all)}", "Copying photos and files"); Sewing(at.part(), Modifier.width(180.dp), Ui.dye.solid) }
                        trouble == Attic.ASK -> if (google) told("Nothing new goes there", "Google asks you to allow this app its folder again.") else told("The way in is closed", "Your $name does not take the name or the password any more. Nothing new goes there.")
                        trouble == Attic.FULL -> told("No room there", when { lying?.full == true && s.atticBeside -> "Your $name is full, and your Google Drive has only a little room left, which stays free for your mail. New photos and files are on this phone only."; s.atticBeside && s.atticBesideError == Attic.ASK -> "Your $name is full. Photos and files go on in your Google Drive once you allow it again."; attics.second(s) && !s.atticBeside -> "Your $name is full. Switch on Google Drive below, and photos and files go on there."; else -> "Your $name is full. Free some space there, or leave photos and files out." })
                        trouble == Attic.PHONE_FULL -> told("No room here", "This phone is full: the copy could not be prepared.")
                        trouble == Attic.CODE -> told("A new code is needed", "Somebody typed ten wrong codes, so the old code no longer opens the copy.")
                        trouble.isNotEmpty() -> told("Not copied", "The last copy did not get through. It is tried again by itself.")
                        s.atticLast == 0L -> told("Nothing is there yet", "")
                        newer -> told("Nearly all safe", since)
                        else -> told("All safe", since)
                    }
                    if (!large && at == null && trouble.isEmpty() && s.atticLast > 0) Say(lies, Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center)
                }
            }
        }
    }
    if (place != Way.BLOMP && attics.next == null && remember(s.atticComing) { attics.coming.now != null }) Offer("Your account at Blomp is nearly ready", "Open the link in the e-mail from Blomp. Then go on here: the app signs in by itself.", "Go on", "Forget it", enabled && !busy, { a.run { attics.forgetComing() } }) { onPlace(Way.BLOMP) }
    if (!s.attic) {
        if (s.atticError == Attic.MOVED) NoticeCard("Another phone of yours keeps the copy in $called now.", "Keep it here") { if (google) start(false) else meet() }
        Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp)) {
            Say(if (google) "Your own copy in the cloud" else "Your own copy in $called", Type.title)
            Knotted(if (google) "Chats, photos, videos and files go into a folder of your own there, all day by themselves." else "Chats, photos, videos and files go into a folder of your own $short, all day by themselves. You see it there; leave what is in it.")
            Knotted("They are encrypted on this phone first: nobody there can read them, and we never get them.")
            Knotted("On a new phone you connect the same place, type a code of six digits, and go on where you left off.")
            Knotted("Wallpapers are not in the copy: they stay on this phone.")
        }
        if (attics.next != null && !google) Button("Connect $called", Modifier.fillMaxWidth(), busy = busy, enabled = enabled) { meet() }
        else if (!google) {
            Button("Connect $called again", Modifier.fillMaxWidth(), busy = busy, enabled = enabled) { meet() }
            Button("Forget this place", Modifier.fillMaxWidth(), Btn.TONAL, enabled = enabled && !busy) { a.run { only = onlyThere(a); if (only == null) attics.part(e) else forget = true } }
        } else {
            Button("Connect Blomp", Modifier.fillMaxWidth(), enabled = enabled && !busy) { onPlace(Way.BLOMP) }
            Say("40 GB free, with an e-mail address and a password.", Type.bodySmall, Modifier.fillMaxWidth().padding(bottom = 4.dp), Ui.c.text2, align = TextAlign.Center)
            if (attics.grant.possible) Button("Connect Google Drive", Modifier.fillMaxWidth(), Btn.TONAL, busy = busy, enabled = enabled) { a.run { engine.save { it.copy(atticOffered = true) } }; start(true) } // they saw both, and chose
        }
        Button("Use another cloud", Modifier.fillMaxWidth(), Btn.TONAL, enabled = enabled && !busy) { onPlace("") }
    } else {
        // Below the tag only what one can do now: what helps, then a copy at once.
        when (trouble) {
            "" -> Unit
            Attic.ASK -> if (google) Button("Allow", Modifier.fillMaxWidth(), busy = busy, enabled = enabled) { start(false) } else Button("Type them again", Modifier.fillMaxWidth(), enabled = enabled && !busy) { onPlace("") }
            Attic.FULL -> Button("Try again", Modifier.fillMaxWidth(), enabled = enabled && !busy) { copy(a) }
            Attic.PHONE_FULL -> Button("Free up space", Modifier.fillMaxWidth()) { freeSpace(c) }
            Attic.CODE -> Button("New code", Modifier.fillMaxWidth(), enabled = enabled && !busy, onClick = onCode)
            else -> Button("Try now", Modifier.fillMaxWidth(), enabled = enabled && !busy) { copy(a) }
        }
        Button("Copy now", Modifier.fillMaxWidth(), if (trouble.isEmpty()) Btn.PRIMARY else Btn.TONAL, busy = at != null, enabled = !busy && enabled) { copy(a) }
        val more = listOf(if (newer && trouble.isEmpty() && s.atticLast > 0) "What is newer, or waits for Wi-Fi, follows by itself." else "", if (trouble.isNotEmpty() || at != null) since else "", if ((large || trouble.isNotEmpty() || at != null) && s.atticLast > 0) lies else "").filter { it.isNotEmpty() }
        if (more.isNotEmpty()) Say(more.joinToString("\n"), Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
        val wrong by produceState(0, s.atticLast) { value = e.attic.wrong() }
        if (wrong in 1 until Attic.TRIES) NoticeCard("$wrong wrong codes were tried for your copy. If that was not you, change the password of your ${if (google) "Google account" else name}.", "New code", onCode)
        BesideCloud(s, enabled && !busy && at == null) { onPlace(Way.BLOMP) }
        Card(out = 0.dp, tie = true) {
            val mail = owner?.mail ?: s.atticMail
            val room = owner?.room?.let { "${size(c, it)} free there. " }.orEmpty()
            Item(mail.ifEmpty { if (google) "Google account" else called.replaceFirstChar(Char::uppercase) }, if (google) "${room}Tap to use another account." else "${room}Tap to type the password again, or to change the place.", R.drawable.ic_person, enabled = at == null && !busy) { if (!google) onPlace("") else a.run { only = onlyThere(a); if (only == null) start(true) else leaves = "account" } }; Line()
            if (place == Way.BLOMP) { Item("Show the password for Blomp", "For a computer, or a new phone.", R.drawable.ic_visibility) { val open = { pass = true }; if (host?.canLock() == true) host.confirm("Show the password for Blomp", open) else open() }; Line() }
            if (over > 0) { Item("At two places", lies, R.drawable.ic_storage); Line() }
            if (google) { Item("Use another cloud", "Instead of Google Drive", R.drawable.ic_swap_horiz, enabled = at == null && !busy) { onPlace("") }; Line() }
            Toggle("Photos, videos and files, too", "Without them only the chats are copied, and what is there already leaves your $short, except what is no longer on this phone.", s.atticMedia, enabled = at == null, icon = R.drawable.ic_image) { x -> a.run { engine.save { it.copy(atticMedia = x) }; copy(a) } }; Line()
            Toggle("Photos and files over mobile data", "Otherwise they wait for Wi-Fi. The chats go over any network.", s.atticMobile, icon = R.drawable.ic_wifi_off) { x -> a.run { engine.save { it.copy(atticMobile = x) }; if (x) copy(a) } }; Line()
            Item("Change the code", "Six digits for a new phone.", R.drawable.ic_key, enabled = at == null && !busy, onClick = onCode); Line()
            Item("Switch this copy off", null, R.drawable.ic_close, danger = true, enabled = !busy) { stuck = null; off = true }
        }
    }
    other?.takeIf { met == attics.goal.place }?.let { f ->
        fun no() { other = null; attics.chooseNothing() }
        val there = if (then == Way.OTHER) "place" else cloudShort(then)
        if (f == Attic.Found.OTHER_PHONE) Ask("Keep the copy from this phone?", "Another phone of yours keeps a copy in this $there. From now on this phone keeps it, with a new code, and the other one stops. Nothing is lost.", "Go on", danger = false, onNo = { no() }) { other = null; onCode() }
        else Ask("Replace the copy that is there?", "This $there holds the chats of another account of this app. If you go on, they are deleted there for good. To keep them, choose another ${if (then.isEmpty()) "Google account" else "place"}.", "Replace it", onNo = { no() }) { other = null; onCode() }
    }
    if (pass) attics.word()?.let { w -> Sheet({ pass = false }) { Private(); Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("Your account at Blomp", Type.title); Say(w.user, Type.body, color = Ui.c.text2); androidx.compose.foundation.text.selection.SelectionContainer { Say(w.word, Type.title) }
        Say("On a new phone you sign in with the same address and this password. If you lose it, Blomp's page makes a new one: \"Forgot password\".", Type.bodySmall, color = Ui.c.text2)
        Button("Copy", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_content_copy) { copy(c, w.word, true) }
    } } }
    val o = only; val two = s.atticBeside && !google
    fun fetch(then: suspend () -> Unit) { busy = true; stuck = null; a.run {
        try {
            val not = engine.space.bringBack(phoneFree(c) ?: 0) { back = it }
            if (not > 0) stuck = "${plural(not, "file")} could not be brought back. Try again later." else { only = null; then() }
        } catch (x: CancellationException) { throw x } catch (x: Exception) { stuck = if (x.message == "no_space") "This phone has not enough room for ${o?.let { size(c, it.bytes) }}." else explain(x) } finally { busy = false; back = 0 }
    } }
    val to = leaves
    if (to != null && o != null) Sheet({ if (!busy) { leaves = null; only = null; attics.chooseNothing() } }) {
        fun go() { leaves = null; only = null; if (to == "place") meet(true) else start(true) }
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("${plural(o.files, "file")} lie${if (o.files == 1) "s" else ""} only in your ${cloudName(s.atticPlace)}", Type.title)
            Say("${size(c, o.bytes)} left this phone to make room. While another ${if (to == "place") "place" else "Google account"} is chosen, you cannot open ${if (o.files == 1) "it" else "them"} here.", Type.body, color = Ui.c.text2)
            stuck?.let { Say(it, Type.body, color = Ui.c.danger) }
            Button(if (back > 0) "$back to go" else "Bring back first", Modifier.fillMaxWidth(), busy = busy) { fetch { go() } }
            Button(if (to == "place") "Go on all the same" else "Choose another account now", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { go() }
        }
    }
    if (forget && o != null) Sheet({ if (!busy) { forget = false; only = null } }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("${plural(o.files, "file")} lie${if (o.files == 1) "s" else ""} only in your $name", Type.title)
            Say("${size(c, o.bytes)} left this phone to make room. Without the password you cannot open ${if (o.files == 1) "it" else "them"} here.", Type.body, color = Ui.c.text2)
            stuck?.let { Say(it, Type.body, color = Ui.c.danger) }
            Button(if (back > 0) "$back to go" else "Bring back first", Modifier.fillMaxWidth(), busy = busy) { fetch { forget = false; attics.part(e) } }
            Button("Forget it all the same", Modifier.fillMaxWidth(), Btn.DANGER, enabled = !busy) { forget = false; only = null; a.run { attics.part(e) } }
        }
    }
    if (off && o != null) Sheet({ if (!busy) { off = false; only = null } }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("${plural(o.files, "file")} would be lost", Type.title)
            Say("${size(c, o.bytes)} left this phone to make room, and lie${if (o.files == 1) "s" else ""} only in your $short. Bring ${if (o.files == 1) "it" else "them"} back to this phone first, then the copy there is deleted.", Type.body, color = Ui.c.text2)
            stuck?.let { Say(it, Type.body, color = Ui.c.danger) }
            Button(if (back > 0) "$back to go" else "Bring back, then delete there", Modifier.fillMaxWidth(), busy = busy) { fetch { eraseCloud(a); off = false; a.say("The copy is gone from your $name") } }
            Button(if (o.files == 1) "Delete it, too" else "Delete them, too", Modifier.fillMaxWidth(), Btn.DANGER, enabled = !busy) { busy = true; stuck = null; a.run { try { eraseCloud(a, lost = true); off = false; only = null; say("The copy is gone from your $name") } catch (x: CancellationException) { throw x } catch (x: Exception) { stuck = explain(x) } finally { busy = false } } }
        }
    }
    if (off && o == null) Sheet({ if (!busy) off = false }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Switch the copy off?", Type.title)
            Say("Nothing new goes to your $short any more. What is there can stay, and still opens with your code or the recovery key.${if (two) " The chats in your Google Drive stay as well." else ""}${if (google) "" else " This phone keeps the password only if files lie nowhere but there."}", Type.body, color = Ui.c.text2)
            stuck?.let { Say("The copy is still there. $it", Type.body, color = Ui.c.danger) }
            Button("Switch off and leave it there", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { off = false; a.run { attics.leave(engine) } }
            Button(if (two) "Delete it at both places" else "Delete it from my $short", Modifier.fillMaxWidth(), Btn.DANGER, busy = busy) {
                busy = true; stuck = null
                a.run {
                    try { eraseCloud(a); off = false; say("The copy is gone from your $name") }
                    catch (x: CancellationException) { throw x } catch (x: Attic.OnlyThere) { only = x } catch (x: Exception) { stuck = explain(x) } finally { busy = false }
                }
            }
        }
    }
}

private suspend fun onlyThere(a: Acts, first: Boolean = true, second: Boolean = true) = a.engine.attic.onlyThere(first, second).let { if (it.isEmpty()) null else Attic.OnlyThere(it.size, it.sumOf { f -> f.size }) }

private fun Attic.Now.part() = if (all <= 0) 0f else (done.toFloat() / all).coerceIn(0f, 1f)

/** Takes the copy out of the person's cloud, then gives up the way in there: hands Google's permission back, or forgets the password. [lost]: also what lies nowhere else. */
internal suspend fun eraseCloud(a: Acts, lost: Boolean = false) {
    val mail = a.engine.settings.value.atticMail
    val google = a.engine.settings.value.atticPlace.isEmpty()
    if (!lost) onlyThere(a)?.let { throw it }
    a.graph.attics.endBeside(a.engine, lost = true)
    a.engine.attic.end(a.graph.attics.shelf, erase = true, lost = lost)
    if (!google) a.graph.attics.part(a.engine)
    else if (mail.isNotEmpty()) runCatching { a.graph.attics.grant.giveBack(mail) }.onFailure { if (it is CancellationException) throw it }
}

/** Goes on after the page is closed. */
private fun copy(a: Acts) {
    a.graph.scope.launch {
        try { val all = a.graph.attics.now(a.engine); val name = cloudName(a.engine.settings.value.atticPlace); a.graph.words.emit(if (all && (a.engine.attic.cloud().first()?.over ?: 0) > 0) "Everything is copied, to your $name and your Google Drive" else if (all) "Everything is in your $name" else "The chats are in your $name. Photos and files follow on Wi-Fi.") }
        catch (x: CancellationException) { throw x } catch (_: Exception) { /* the card says what is wrong */ }
    }
}

/** A new code: typed twice, and never one that is guessed first. */
@Composable
internal fun CloudCode(onClose: () -> Unit, onDone: () -> Unit) {
    val a = LocalActs.current
    var first by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Private()
    val f = first
    if (f == null) PinPad("Choose a code of six digits", if (a.graph.attics.goal.place.isEmpty()) "On a new phone it opens your copy, together with your Google account." else "On a new phone it opens your copy, once you have connected the same place.", false, onClose, Attic.DIGITS, word = "code", dye = 4, note = null, max = Attic.DIGITS,
        foot = "Remember it well: we cannot tell it to you. If you forget it, the recovery key on this page still opens the copy.") { x, wrong -> if (Attic.plain(x)) wrong("Too easy to guess. Choose another one.") else first = x }
    else PinPad("The same code again", "So that no digit is wrong.", busy, { if (!busy) first = null }, Attic.DIGITS, word = "code", dye = 4, note = null, max = Attic.DIGITS) { x, wrong ->
        if (x != f) { wrong("That was a different code. Go back to choose a new one."); return@PinPad }
        busy = true
        a.graph.scope.launch {
            try { a.graph.attics.turn(a.engine); a.engine.attic.begin(a.graph.attics.goal, x); a.graph.attics.settle(a.engine); a.graph.attics.owner(a.engine); onDone(); copy(a) }
            catch (y: CancellationException) { throw y } catch (y: Exception) { wrong(explain(y)) } finally { busy = false }
        }
    }
}

/** Whoever has a whole copy in Google Drive hears once that there is a larger place. */
internal fun moreRoom(s: Settings) = s.attic && s.atticPlace.isEmpty() && !s.atticOffered && s.atticLast > 0 && s.atticError.isEmpty() && s.atticBefore.isEmpty() && s.atticComing == 0L

/** A question on the page that can wait: what it is about, and two ways to answer. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Offer(title: String, body: String, yes: String, no: String, enabled: Boolean, onNo: () -> Unit, onYes: () -> Unit) = Card(out = 0.dp) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Say(title, Type.titleSmall); Say(body, Type.bodySmall, color = Ui.c.text2)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
            Button(yes, small = true, kind = Btn.PRIMARY, enabled = enabled, onClick = onYes); Button(no, small = true, kind = Btn.TEXT, enabled = enabled, onClick = onNo)
        }
    }
}

/** What Blomp and Google have to do with each other, below the state of the copy: the larger place, the chats at both, and the sign-in once a year. [onBlomp]: the way in there. */
@Composable
private fun BesideCloud(s: Settings, enabled: Boolean, onBlomp: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val attics = a.graph.attics; val e = a.engine
    var busy by remember { mutableStateOf(false) }
    var ask by rememberSaveable { mutableStateOf(false) }
    /** Another phone or account keeps a copy in that Drive. */
    var other by remember { mutableStateOf<Attic.Found?>(null) }
    fun put(take: Boolean = false) { busy = true; a.graph.scope.launch { try { other = attics.beside(e, take); if (other == null) ask = false } catch (x: CancellationException) { throw x } catch (x: Exception) { a.say(explain(x)) } finally { busy = false } } }
    val google = rememberDrive(attics.grant, { busy = false; if (it != null) a.say(it) }) { put() }
    fun start() { busy = true; google(false) }
    val second = attics.second(s)
    /** Photos and files at Google that lie nowhere else, when the person wants nothing there any more. */
    var only by remember { mutableStateOf<Attic.OnlyThere?>(null) }
    var togo by remember { mutableStateOf(0) }; var stuck by remember { mutableStateOf<String?>(null) }
    val over = remember { e.attic.cloud() }.collectAsState(null).value?.over ?: 0
    // Once, when Blomp is new here. Who allowed Google before is not asked: then it is simply so, and the switch below says it.
    LaunchedEffect(second, s.atticBesideAsked) { if (second && !s.atticBesideAsked) ask = !a.graph.scope.async { attics.besideAtOnce(e) }.await() } // not on this page alone: the answer changes what this waits for, and the chats would stop on their way
    val back = s.atticPlace.isEmpty() && s.atticBefore == Way.BLOMP
    when {
        back -> Offer("Your photos and files lie at Blomp", "The chats came back from Google Drive. Connect Blomp again, and photos and files follow. The code stays the same.", "Connect Blomp", "Leave them there", enabled, { a.run { engine.save { it.copy(atticBefore = "") } } }, onBlomp)
        moreRoom(s) -> Offer("More room for your copy", "Blomp gives 40 GB free. If you like, your copy moves there, and Google Drive keeps the chats, too. If not, everything stays as it is.", "Move to Blomp", "No, thank you", enabled, { a.run { engine.save { it.copy(atticOffered = true) } } }) { onBlomp() }
        app.relay.work.Backups.closes(s, System.currentTimeMillis()) -> Offer("Sign in at Blomp once", "Blomp can close a free account that nobody has signed in to for a year. Open its page, sign in there, and come back.", "Open Blomp's page", "Done", true, { a.run { attics.seen(e) } }) { if (!web(c, app.relay.work.Blomp.OWN)) a.say(NO_BROWSER) }
    }
    if (second && (s.atticBeside || s.atticBesideError.isNotEmpty())) {
        val wrong = s.atticBesideError
        if (wrong.isNotEmpty()) NoticeCard(when (wrong) {
            Attic.ASK -> "The chats in your Google Drive are behind: Google asks you to allow this app its folder again."
            Attic.FULL -> "The chats in your Google Drive are behind: it is full."
            Attic.MOVED -> "Another phone of yours keeps a copy in your Google Drive now. From here the chats go to Blomp only."
            Attic.PHONE_FULL -> "The chats in your Google Drive are behind: this phone is full."
            else -> "The chats in your Google Drive are behind. It is tried again by itself."
        }, when (wrong) { Attic.ASK -> "Allow"; Attic.MOVED -> "Keep it here"; else -> "Try now" }) { if (wrong == Attic.ASK || wrong == Attic.MOVED) start() else { busy = true; a.graph.scope.launch { try { attics.besideNow(e) } finally { busy = false } } } }
        else if (s.atticError.isNotEmpty() && s.atticBesideLast > 0) Say("Only Blomp is behind. The chats are safe in your Google Drive, since ${dayAndTimeIn(c, s.atticBesideLast)}.", Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
    }
    // A new phone knows from the chats that some lie at Google, and has no way in there yet.
    if (second && !s.atticBeside && over > 0 && s.atticBesideError.isEmpty()) NoticeCard("${plural(over, "photo or file lies", "photos and files lie")} in your Google Drive, from when Blomp was full. Connect it, and they open here again.", "Connect") { start() }
    only?.let { o -> Sheet({ if (!busy) { only = null; stuck = null } }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("${plural(o.files, "file")} lie${if (o.files == 1) "s" else ""} only in your Google Drive", Type.title)
            Say("${size(c, o.bytes)} went there because Blomp was full, and left this phone to make room. Bring ${if (o.files == 1) "it" else "them"} back to this phone first, then nothing is lost.", Type.body, color = Ui.c.text2)
            stuck?.let { Say(it, Type.body, color = Ui.c.danger) }
            Button(if (togo > 0) "$togo to go" else "Bring back first", Modifier.fillMaxWidth(), busy = busy) { busy = true; stuck = null; a.run {
                try {
                    val not = engine.space.bringBack(phoneFree(c) ?: 0, first = false) { togo = it }
                    if (not > 0) stuck = "${plural(not, "file")} could not be brought back. Try again later." else { attics.stopBeside(e); only = null }
                } catch (x: CancellationException) { throw x } catch (x: Exception) { stuck = if (x.message == "no_space") "This phone has not enough room for ${size(c, o.bytes)}." else explain(x) } finally { busy = false; togo = 0 }
            } }
            Button("Leave everything as it is", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { only = null; stuck = null }
        }
    } }
    if (second) Card(out = 0.dp) {
        Toggle("Keep the chats in Google Drive, too", "If Blomp ever loses them or closes your account, the same code opens them there. When Blomp is full, new photos and files go on there, too, until 1 GB is left for your mail.", s.atticBeside, enabled = enabled && !busy, icon = R.drawable.ic_backup) { on ->
            if (on) start() else { busy = true; a.run { try { attics.stopBeside(e) } catch (x: Attic.OnlyThere) { only = x } finally { busy = false } } }
        }
    }
    if (ask && second && !s.atticBesideAsked && other == null) Sheet({ if (!busy) ask = false }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Keep the chats in Google Drive, too?", Type.title)
            Say("Then they lie at two places. If Blomp ever loses them or closes your account, the same code opens them in your Google Drive. It takes little room: photos and files go there only when Blomp is full, and never the last gigabyte.", Type.body, color = Ui.c.text2)
            Button("Keep them there, too", Modifier.fillMaxWidth(), busy = busy) { start() }
            Button("Only at Blomp", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { ask = false; a.run { engine.save { it.copy(atticBesideAsked = true) } } }
        }
    }
    other?.let { f ->
        fun no() { other = null; ask = false; a.run { engine.save { it.copy(atticBesideAsked = true) } } }
        if (f == Attic.Found.OTHER_PHONE) Ask("Keep the copy from this phone?", "Another phone of yours keeps a copy in this Drive. From now on this phone keeps the chats there, and the other one stops.", "Go on", danger = false, onNo = { no() }) { other = null; put(true) }
        else Ask("Replace the copy that is there?", "This Drive holds the chats of another account of this app. If you go on, they are deleted there for good.", "Replace it", onNo = { no() }) { other = null; put(true) }
    }
}

/** What happened when a copy was opened on a new phone. [place]: where it was looked for. */
internal fun whyNot(x: Throwable, place: String = ""): String = when {
    x is Attic.WrongCode && x.left > 0 -> "Wrong code. ${plural(x.left, "more try", "more tries")}, then only the recovery key opens it."
    x is Attic.WrongCode -> "This code opens nothing any more. Use the recovery key."
    x.message == "nothing" && place.isNotEmpty() -> "There is no copy in your $place. Perhaps it lies at another place, or under another name."
    x.message == "nothing" -> "There is no copy in this Google Drive. Perhaps it is in another Google account."
    else -> explain(x)
}

/** Brings everything back on a new phone: the code, or the 30 letters for whoever forgot it. */
@Composable
internal fun CloudBack(attic: Attic, place: String, onClose: () -> Unit, onKey: () -> Unit, open: suspend (String) -> Unit) {
    val c = LocalContext.current
    val going by attic.now.collectAsState()
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Private()
    val at = going
    if (busy && at != null) {
        Column(Modifier.fillMaxWidth().padding(24.dp).safeBottom(), Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically), androidx.compose.ui.Alignment.CenterHorizontally) {
            TwinCloth(at.part(), moving = true, on = true, back = true)
            Say("Bringing your chats back", Type.headline, align = androidx.compose.ui.text.style.TextAlign.Center)
            Say(if (at.done < at.all) "${size(c, at.done)} of ${size(c, at.all)}. Keep the app open." else "Putting everything in its place. Keep the app open.", Type.body, color = Ui.c.text2, align = androidx.compose.ui.text.style.TextAlign.Center)
            Say("Photos and files follow by themselves afterwards.", Type.bodySmall, color = Ui.c.text3, align = androidx.compose.ui.text.style.TextAlign.Center)
        }
    } else PinPad("Your code of six digits", "You chose it when you connected ${if (place.isEmpty()) "Google Drive" else "your $place"}.", busy, { if (!busy) onClose() }, Attic.DIGITS, word = "code", dye = 4, note = null, max = Attic.DIGITS, help = "Use the recovery key" to onKey) { x, wrong ->
        busy = true
        scope.launch { try { open(x) } catch (y: CancellationException) { throw y } catch (y: Exception) { wrong(whyNot(y, place)) } finally { busy = false } }
    }
}

/** Where the thread has come off: at this phone, or at the cloud. */
internal enum class Loose { HERE, THERE }

/**
 * Two cloths of the same weave and a thread between them: this phone and the person's cloud. While a copy is made, the second one is
 * woven row by row and closed knots run along the thread. [back]: from the cloud to a new phone. [part]: how much of it is woven.
 * [loose]: on that side the thread has come off, and hangs down. [tied]: they are connected, whatever lies there. [said]: for a screen reader, in place of the words for a copy.
 */
@Composable
internal fun TwinCloth(part: Float, moving: Boolean, on: Boolean, modifier: Modifier = Modifier, back: Boolean = false, loose: Loose? = null, tied: Boolean = false, said: String? = null, side: Dp = 72.dp, high: Dp = 132.dp) {
    val c = Ui.c
    val own = Ui.dye.solid
    val second = c.dyes[(c.dyes.indexOfFirst { it.solid == own }.coerceAtLeast(0) + 3) % c.dyes.size].solid
    val still = Ui.still
    val run = if (moving && !still) rememberInfiniteTransition(label = "copy").animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart), label = "run") else null
    // The page opens, or the copy begins and ends: a breath of air, and before four seconds are over the thread hangs still. A page nobody touches draws nothing anew.
    val air = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(on, moving, still) { if (still) air.snapTo(1f) else { air.snapTo(0f); air.animateTo(1f, tween(3_600, easing = LinearEasing)) } }
    val words = said ?: when { loose != null -> "The thread between this phone and your cloud has come loose"; moving && back -> "Coming back from your cloud"; moving -> "Being copied into your cloud"; on && part >= 1f -> "This phone and your cloud hold the same"; on -> "Waiting for the first copy"; else -> "This phone, and an empty place in your cloud" }
    val line = Path(); val measure = PathMeasure(); val wide = side
    Canvas(modifier.fillMaxWidth().widthIn(max = 420.dp).height(high).clearAndSetSemantics { contentDescription = words }) {
        val side = wide.toPx(); val y = (size.height - side * (CLOUD_UP + CLOUD_DOWN)) / 2 + side * CLOUD_UP
        val w = minOf(size.width, 380.dp.toPx()); val x0 = (size.width - w) / 2; val rim = 4.dp.toPx()
        val swing = 2.4f * (1 - air.value) * (1 - air.value) * sin(air.value * 5 * PI).toFloat()
        val left = Offset(x0 + rim, y); val right = Offset(x0 + w - rim - side * (1 + CLOUD_OUT), y)
        // the thread between them hangs; the air of what has just happened moves it
        val from = Offset(left.x + side, y + side * 0.62f); val to = Offset(right.x, right.y + side * 0.5f)
        line.reset(); line.moveTo(from.x, from.y)
        val low = maxOf(from.y, to.y) + (18.dp.toPx() + 3.dp.toPx() * swing)
        line.cubicTo(from.x + (to.x - from.x) * 0.3f, low, from.x + (to.x - from.x) * 0.7f, low, to.x, to.y)
        measure.setPath(line, false)
        if (loose != null) { // one end still holds; the other one hangs down where it came off
            val l = measure.length; val here = loose == Loose.HERE; val w = 2.5.dp.toPx(); val way = if (here) -1f else 1f
            val held = Path(); val stump = Path(); val end = measure.getPosition(l * if (here) 0.32f else 0.68f); val low = end + Offset(way * 11.dp.toPx(), 17.dp.toPx())
            if (here) { measure.getSegment(l * 0.32f, l, held, true); measure.getSegment(0f, l * 0.08f, stump, true) } else { measure.getSegment(0f, l * 0.68f, held, true); measure.getSegment(l * 0.92f, l, stump, true) }
            for (p in listOf(held, stump, Path().apply { moveTo(end.x, end.y); quadraticTo(end.x + way * 10.dp.toPx(), end.y + 2.dp.toPx(), low.x, low.y) })) drawPath(p, own, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            fray(low, (PI / 2).toFloat(), own, 1.3.dp.toPx(), 8.dp.toPx())
            fray(measure.getPosition(l * if (here) 0.08f else 0.92f), if (here) 0.9f else PI.toFloat() - 0.9f, own, 1.3.dp.toPx(), 7.dp.toPx())
        } else drawPath(line, if (on || moving) own else c.lineStrong, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (on || moving) null else future()))
        cloud(right, side, c.lineStrong)
        cloth(left, side, if (back) part else 1f, own, second, c.line)
        cloth(right, side, if (back) 1f else part, own, second, c.line)
        if (moving) for (i in 0..2) { // what travels is closed: knots, not beads
            val u = (((run?.value ?: 0.5f) + i / 3f) % 1f).let { if (back) 1 - it else it }
            knot(measure.getPosition(measure.length * u), if (i == 1) second else own, c.bg, 4.dp.toPx())
        }
        if (moving) { // the shuttle weaves the row that is being made
            val at = if (back) left else right; val u = 0.5f - 0.5f * kotlin.math.cos((run?.value ?: 0.25f) * 4 * PI).toFloat()
            shuttle(Offset(at.x + side * u, at.y + side * (1 - part.coerceIn(0f, 0.98f))), own, c.text)
        } else if (loose != null && on) knot(measure.getPosition(measure.length / 2), c.danger, c.bg, 7.dp.toPx(), open = true)
        else if (loose == null && (tied || on && part >= 1f)) knot(measure.getPosition(measure.length / 2), own, c.bg, 7.dp.toPx())
    }
}

private const val ROWS = 7

/** Beads over and under, woven from below up to [part]; what is still missing are bare threads. */
private fun DrawScope.cloth(at: Offset, side: Float, part: Float, a: Color, b: Color, bare: Color) {
    val cell = side / ROWS; val r = cell * 0.36f
    for (i in 0 until ROWS) drawLine(bare, Offset(at.x + cell * (i + 0.5f), at.y), Offset(at.x + cell * (i + 0.5f), at.y + side), 1.2.dp.toPx())
    for (row in 0 until ROWS) {
        val grown = (part * ROWS - row).coerceIn(0f, 1f); if (grown <= 0f) break
        for (i in 0 until ROWS) {
            if ((i + 0.5f) / ROWS > grown) break
            val over = (row + i) % 2 == 0; val m = maxOf(kotlin.math.abs(row - ROWS / 2), kotlin.math.abs(i - ROWS / 2)) // rings, as in a drawing on a doorstep
            val color = if (m % 2 == 1) b else a
            val x = at.x + cell * (i + 0.5f); val y = at.y + side - cell * (row + 0.5f); val l = if (over) cell * 0.2f else 0f; val h = if (over) 0f else cell * 0.2f
            drawLine(color, Offset(x - l, y - h), Offset(x + l, y + h), r * 2, StrokeCap.Round)
        }
    }
}

/** How far the cloud reaches beyond the cloth in it: above, from its upper edge down, and to each side, in sides of the cloth. */
private const val CLOUD_UP = 0.36f
private const val CLOUD_DOWN = 1.14f
private const val CLOUD_OUT = 0.39f

/** The outline of a cloud, laid with one thread round the second cloth: the cloth lies in its middle, and no corner sticks out. */
private fun DrawScope.cloud(at: Offset, side: Float, color: Color) {
    val p = Path()
    fun x(v: Float) = at.x + side * v
    fun y(v: Float) = at.y + side * v
    fun bend(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = p.cubicTo(x(a), y(b), x(c), y(d), x(e), y(f))
    p.moveTo(x(0.02f), y(CLOUD_DOWN))
    bend(-0.46f, 1.14f, -0.5f, 0.44f, -0.2f, 0.34f)
    bend(-0.34f, -0.06f, 0.04f, -0.34f, 0.3f, -0.16f)
    bend(0.42f, -0.42f, 0.74f, -0.42f, 0.86f, -0.14f)
    bend(1.14f, -0.3f, 1.38f, 0.02f, 1.2f, 0.34f)
    bend(1.5f, 0.44f, 1.46f, 1.14f, 0.98f, 1.14f)
    p.close()
    drawPath(p, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = future()))
}

private fun DrawScope.shuttle(at: Offset, thread: Color, wood: Color) {
    val l = 11.dp.toPx(); val h = 3.6.dp.toPx()
    val p = Path().apply { moveTo(at.x - l, at.y); quadraticTo(at.x, at.y - h * 2, at.x + l, at.y); quadraticTo(at.x, at.y + h * 2, at.x - l, at.y); close() }
    drawPath(p, wood); drawLine(thread, Offset(at.x - l * 0.42f, at.y), Offset(at.x + l * 0.42f, at.y), h, StrokeCap.Round)
}
