package app.relay.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R
import app.relay.core.Mark

/** Where the story is. One scene runs through all of them; only the paper panel changes its words. */
internal enum class Chapter { BEGIN, INVITE, PASTE, MARK, RESTORE, LINK, REACH, LAND }

/** Everything the scene and the panel show, as plain values: the onboarding fills it, the picture test writes it by hand. */
@Immutable
internal data class Story(
    val chapter: Chapter,
    /** REACH: 0 notifications, 1 calls on the lock screen, 2 reliable delivery, 3 exact times, 4 the ones asked later. */
    val station: Int = 0,
    /** The person whose invitation was read. */
    val who: String? = null,
    val name: String = "", val handle: String = "", val dye: Int = 0, val drawn: String = "",
    /** MARK: the tag lies large and alone, to be drawn on. Where there is little height it is too small for a finger beside the fields. */
    val drawing: Boolean = false,
    val busy: Boolean = false,
    /** The sign-up puzzle takes longer than a few seconds. */
    val slow: Boolean = false,
    /** What went wrong, in words. */
    val problem: String? = null,
    val taken: Boolean = false,
    val typed: String = "",
    val chosen: Boolean = false, val key: String = "",
    /** The six digits to compare with the other phone. */
    val check: String? = null,
    val allowed: List<Boolean> = listOf(false, false, false, false),
    /** Notifications were asked once and refused: the next way is the settings page. */
    val refused: Boolean = false,
    /** The account's id once it exists: its sign is drawn for you when you drew none. */
    val me: String? = null,
    /** This phone can open a person's Google Drive; and the recovery key being typed is for the copy there. */
    val cloud: Boolean = false, val fromCloud: Boolean = false,
    /** What the place of that copy is called; empty for Google Drive. */
    val place: String = "",
) {
    /** Groups of five letters of the recovery key typed so far, up to six. */
    val groups get() = (key.count { it.isLetterOrDigit() } / 5).coerceAtMost(6)
    val keyWhole get() = key.count { it.isLetterOrDigit() } == 30
}

/** What the person can do. Every one has a harmless default, so a picture needs none of them. */
internal class Turns(
    val go: (Chapter) -> Unit = {},
    val back: () -> Unit = {},
    val name: (String) -> Unit = {},
    val handle: (String) -> Unit = {},
    val dye: (Int) -> Unit = {},
    val drawn: (String) -> Unit = {},
    val draw: (Boolean) -> Unit = {},
    val join: () -> Unit = {},
    val typed: (String) -> Unit = {},
    val paste: () -> Unit = {},
    val readCode: (String) -> Unit = {},
    val choose: () -> Unit = {},
    val key: (String) -> Unit = {},
    val restore: () -> Unit = {},
    val blomp: () -> Unit = {},
    val drive: () -> Unit = {},
    val otherCloud: () -> Unit = {},
    val linkCode: (String) -> Unit = {},
    val allow: (Int) -> Unit = {},
    val next: () -> Unit = {},
    val start: () -> Unit = {},
    val landed: () -> Unit = {},
)

internal val REASONS = listOf(
    "Notifications" to "So messages and calls reach you. No message text on the lock screen unless you choose.",
    "Calls on the lock screen" to "Shows an incoming call full screen, like a phone call.",
    "Reliable delivery" to "Keeps the app's own line open, without Google, so Android does not pause it.",
    "Exact times" to "Sends scheduled messages and reminders to the minute.",
)

/**
 * The whole onboarding as one scene: woven cloth with one thread on it, and a paper panel for the words and buttons.
 * The thread is the story. It comes loose from the knot of the splash and wags, takes your colour and your mark,
 * runs down into the phone to show what each permission does, and at the end curls up in the list of chats.
 */
@Composable
internal fun OnboardingView(s: Story, t: Turns, sound: Chime? = null) {
    val c = Ui.c
    val d = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        val sw = constraints.maxWidth.toFloat(); val sh = constraints.maxHeight.toFloat()
        val top = WindowInsets.statusBars.getTop(d).toFloat()
        var panel by remember { mutableIntStateOf(0) }
        val fw = if (wide) sw / 2 else sw
        val fh = if (wide) sh else (sh - panel + with(d) { 32.dp.toPx() }).coerceAtLeast(sh * 0.22f)
        val pose = remember(s.chapter, s.station, s.drawing, s.who != null, s.check != null, fw, fh, top, sw, sh, d.fontScale) { poseOf(s, fw, fh, top, sw, sh, d.density, d.fontScale) }
        val l = rememberLive(s, pose, wide || panel > 0, sound, t)
        val still = Ui.still
        // The clock and the battery stand on dyed cloth here: light signs, also at the end, where the cloth of the list takes its place.
        if (!wide) LightBars(bottom = false)
        Scene(s, l, Modifier.fillMaxSize())
        Words(s, l, (if (wide) maxWidth / 2 else maxWidth) - 48.dp)
        val focus = LocalFocusManager.current
        Tag(s, l, { focus.clearFocus(true); t.draw(true) }, t.drawn) // the keyboard gives its room to the tag
        if (s.chapter == Chapter.LAND) Landing(l, wide)
        val sheet = if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(maxWidth / 2).background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)
        else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight - 96.dp).onSizeChanged { panel = it.height }.clip(Shape.sheet).background(c.bg).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
        val least = 250.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f) // for the field of the camera with its words and its button; the panel can be moved
        val room = (maxHeight * 0.44f).coerceIn(least, maxOf(least, 420.dp))
        val few = maxHeight / d.fontScale.coerceIn(1f, 1.6f) < 720.dp // little height for its letters: fewer words, so that a step stands there whole
        Box(
            Modifier.matchParentSize().layout { m, k -> val p = m.measure(k); layout(p.width, p.height) { p.placeWithLayer(0, 0) { val rise = l.rise.value; val land = l.land.value; translationY = (1 - rise) * 120.dp.toPx(); alpha = (rise * (1 - land * 2.2f)).coerceIn(0f, 1f) } } },
        ) {
            Box(sheet, Alignment.Center) {
                AnimatedContent(s, Modifier.fillMaxWidth(), {
                    if (still) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                    else (fadeIn(Motion.page()) + slideInVertically(Motion.page()) { it / 10 }) togetherWith fadeOut(Motion.exit())
                }, Alignment.TopCenter, "panel", contentKey = { panelKey(it) }) { now ->
                    // The step's main action stays pinned under the words, so it is never scrolled out of sight.
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 14.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) { Panel(now, t, room, few) }
                        }
                        if (pinned(now)) Column(Modifier.widthIn(max = 568.dp).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 10.dp, top = 4.dp)) { Foot(now, t) }
                    }
                }
            }
        }
    }
}

private fun pinned(s: Story) = s.chapter == Chapter.MARK || s.chapter == Chapter.REACH || (s.chapter == Chapter.RESTORE && s.chosen)

@Composable
private fun Foot(s: Story, t: Turns) = when (s.chapter) {
    Chapter.MARK -> Dyed(Ui.c.dyes[s.dye]) { if (s.drawing) Button("Done") { t.draw(false) } else Button(if (s.busy) "Making your account" else "Continue", enabled = s.name.isNotBlank() && HANDLE.matches(s.handle), busy = s.busy, onClick = t.join) }
    Chapter.REACH -> Dyed(Ui.c.dyes[s.dye]) {
        val i = s.station; val d = LocalDensity.current
        val beside = with(d) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp && d.fontScale < 1.25f // lying down the words need the height
        val allow: @Composable (Modifier) -> Unit = { m -> Button(if (i == 0 && s.refused) "Open settings" else "Allow", m) { t.allow(i) } }
        val later: @Composable (Modifier) -> Unit = { m -> Button("Not now", m, kind = Btn.OUTLINE, onClick = t.next) }
        when {
            i > 3 -> Button("Start", onClick = t.start)
            s.allowed[i] -> Button("Next", onClick = t.next)
            beside -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { later(Modifier.weight(1f)); allow(Modifier.weight(1f)) }
            else -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { allow(Modifier); later(Modifier) }
        }
    }
    else -> Button("Restore", enabled = s.keyWhole, busy = s.busy, onClick = t.restore)
}

private fun panelKey(s: Story) = when (s.chapter) { Chapter.MARK -> if (s.drawing) 30 else 31; Chapter.REACH -> 100 + s.station; Chapter.LINK -> if (s.check != null) 51 else 50; else -> s.chapter.ordinal }

/** The name on the cloth: the app's at first, then yours as you type it. */
@Composable
private fun Words(s: Story, l: Live, width: Dp) {
    val dye = Ui.c.dyes[l.clothDye]
    val on = dye.onCloth
    Box(Modifier.fillMaxSize().hang({ l.nx.value }, { l.ny.value }, { l.nk.value }, { l.appA.value * l.rise.value * (1 - l.land.value) })) {
        Column(Modifier.width(width)) {
            if (s.who != null && s.chapter == Chapter.BEGIN) Say("${s.who} invited you", Type.label, Modifier.padding(bottom = 2.dp), on)
            BasicText(stringResource(R.string.app_name), if (s.chapter == Chapter.BEGIN) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics { }, Type.welcome.copy(color = on), maxLines = 1, autoSize = TextAutoSize.StepBased(24.sp, Type.welcome.fontSize, 1.sp))
        }
    }
    Box(Modifier.fillMaxSize().hang({ l.nx.value }, { l.ny.value }, { l.nk.value }, { l.nameA.value * (1 - l.land.value) })) {
        Column(Modifier.width(width).clearAndSetSemantics { }) {
            BasicText(s.name.ifBlank { "Your name" }, Modifier, Type.display.copy(color = on.copy(alpha = if (s.name.isBlank()) 0.55f else 1f)), maxLines = 1, autoSize = TextAutoSize.StepBased(20.sp, Type.display.fontSize, 1.sp))
            if (s.handle.isNotEmpty()) Say(if (s.taken) "@${s.handle} is taken" else "@${s.handle}", Type.title.copy(textDecoration = if (s.taken) TextDecoration.LineThrough else null), Modifier.graphicsLayer { translationX = l.shake.value * 10.dp.toPx(); alpha = handleShows(l.nk.value) }, on.copy(alpha = 0.86f), lines = 1)
        }
    }
}

/** Places a child anywhere without new layout: position, size and fading are read while drawing. [y] is where its bottom edge goes. */
internal fun Modifier.hang(x: () -> Float, y: () -> Float, k: () -> Float, a: () -> Float) = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
    layout(c.maxWidth, c.maxHeight) { p.placeWithLayer(0, 0) { val s = k(); translationX = x(); translationY = y() - p.height * s; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0f); alpha = a().coerceIn(0f, 1f) } }
}

/** The last picture before the list of chats: its title on paper, and the bar of places rising with its thread sagging at Chats. */
@Composable
private fun Landing(l: Live, wide: Boolean) = Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
    val c = Ui.c
    val shown = { ((l.land.value - 0.45f) / 0.55f).coerceIn(0f, 1f) }
    if (wide) Say(stringResource(R.string.app_name), Type.tab, Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 30.dp).heightIn(min = 64.dp).graphicsLayer { alpha = shown() }.padding(top = 15.dp), lines = 1)
    if (!wide) {
        // The list of chats as it will be, laid out the same way and faded in: the thread lands exactly where the list's loose loop
        // lies, and the first real frame looks like the last frame of the start.
        PlaceStage(stringResource(R.string.app_name), placeDye(Spot.CHATS), Figure.Icon(R.drawable.mark), Modifier.graphicsLayer { alpha = shown() }, actions = {
            Box(Modifier.size(48.dp), Alignment.Center) { Glyph(R.drawable.ic_search) }
            Spacer(Modifier.size(48.dp)) // the picture: the tag shrinks into it
        }) {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = HEM_ROOM), userScrollEnabled = false) {
                item { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) { Chip("All", true) { }; Chip("Unread") { }; Chip("Groups") { }; Chip("Folder", icon = R.drawable.ic_add) { } } }
                item { Empty("No threads yet", "Every person you add gets a thread here, in a colour of their own. Send somebody your invitation, or scan theirs.", Modifier.heightIn(max = placeHigh(560.dp)), "Invite someone", "Scan their invitation", cord = false, onCord = { top, high -> l.loopTop = top; l.loopHigh = high }) }
            }
        }
        val places = listOf(R.drawable.ic_chat_bubble_fill to "Chats", R.drawable.ic_status to "Status", R.drawable.ic_call to "Calls", R.drawable.ic_casino to "Play", R.drawable.ic_assist to "Assistant")
        val px = with(LocalDensity.current) { minOf(13.sp.toPx(), 17.dp.toPx()).toSp() }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { val k = shown(); alpha = k; translationY = (1 - k) * 24.dp.toPx() }.background(c.bg).drawBehind {
            val x = size.width / (2 * places.size); val w = minOf(58.dp.toPx(), size.width / places.size * 0.78f); val y0 = 1.dp.toPx(); val y1 = 9.dp.toPx()
            drawPath(Path().apply { moveTo(0f, y0); lineTo(x - w, y0); cubicTo(x - w * 0.52f, y0, x - w * 0.45f, y1, x, y1); cubicTo(x + w * 0.45f, y1, x + w * 0.52f, y0, x + w, y0); lineTo(size.width, y0) }, c.ink, style = Stroke(1.5f.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(c.ink, 3.5f.dp.toPx(), Offset(x, 9.5f.dp.toPx()))
        }.navigationBarsPadding().height(80.dp), verticalAlignment = Alignment.CenterVertically) {
            places.forEachIndexed { i, (icon, label) ->
                Column(Modifier.weight(1f).fillMaxHeight().padding(top = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Box(Modifier.size(56.dp, 30.dp), Alignment.Center) { Glyph(icon, tint = if (i == 0) c.text else c.text2) }
                    BasicText(label, style = Type.labelSmall.copy(fontSize = px, lineHeight = px * 1.35f, color = if (i == 0) c.text else c.text2, fontWeight = FontWeight(if (i == 0) 680 else 500), textAlign = TextAlign.Center), maxLines = 1)
                }
            }
        }
    }
}

// ---- the paper panel

private const val FULL = "Your mark has all the lines it can hold. Clear it to begin again."

/** How much of the handle is seen under a name of the size [k]: all of it beside the tag on a phone (0.6), nothing in the small line of the later pages (0.42). */
internal fun handleShows(k: Float) = ((k - 0.44f) / 0.12f).coerceIn(0f, 1f)

/** Wider than its place by [out] to each side: what has air around it for the finger then begins where the text begins. */
private fun Modifier.hemmed(out: Dp) = layout { m, c ->
    val e = out.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * e, maxWidth = c.maxWidth + 2 * e))
    layout(c.maxWidth, p.height) { p.place(-e, 0) }
}

@Composable
private fun Head(onBack: (() -> Unit)?, end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    if (onBack != null) IconBtn(R.drawable.ic_arrow_back, "Back", Modifier.padding(start = 0.dp), onClick = onBack) else Spacer(Modifier.size(1.dp))
    end()
}

@Composable
private fun Title(text: String) = Say(text, Type.headline, Modifier.padding(bottom = 8.dp).semantics { heading() })

@Composable
private fun Panel(s: Story, t: Turns, room: Dp, few: Boolean) {
    val c = Ui.c
    when (s.chapter) {
        Chapter.BEGIN -> {
            Say("Conversations tied only to the people in them. No phone number, no email, no password.", Type.body, Modifier.padding(top = 8.dp, bottom = 20.dp), c.text2)
            Button("Begin") { t.go(Chapter.MARK) }
            Spacer(Modifier.height(10.dp))
            Button("I have an invitation", kind = Btn.OUTLINE) { t.go(Chapter.INVITE) }
            FlowRow(Modifier.hemmed(14.dp).fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) { // the words, not their touch places, stand in line with the text
                Button("Restore from a backup", kind = Btn.TEXT, small = true) { t.go(Chapter.RESTORE) }
                Button("Link to my other phone", kind = Btn.TEXT, small = true) { t.go(Chapter.LINK) }
            }
            Say("Your account is made on this phone and stays on it.", Type.caption, Modifier.fillMaxWidth().padding(vertical = 8.dp), c.text2, align = TextAlign.Center)
        }
        Chapter.INVITE -> {
            Head(t.back)
            Title("Your invitation")
            CodeScanner("To read the invitation code. The camera is used only while this screen is open.", Modifier.height(room), active = true, note = s.problem, onText = t.readCode)
            Row(Modifier.fillMaxWidth(), Arrangement.Center) { Button("Paste the link", kind = Btn.TEXT) { t.go(Chapter.PASTE) } }
        }
        Chapter.PASTE -> {
            Head(t.back)
            Title("Paste the invitation")
            Say("The link somebody sent you. It starts with ${BuildConfig.SCHEME}:// or https://", Type.body, Modifier.padding(bottom = 16.dp), c.text2)
            Field(s.typed, t.typed, "Invitation link", note = s.problem, bad = s.problem != null, single = false, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            Spacer(Modifier.height(16.dp))
            Button("Continue", enabled = s.typed.isNotBlank(), onClick = t.paste)
        }
        Chapter.MARK -> Dyed(c.dyes[s.dye]) {
            val full = markFull(Mark.lines("0|${s.drawn}"))
            if (s.drawing) {
                Head({ t.draw(false) }) { if (s.drawn.isNotEmpty()) Button("Clear the drawing", kind = Btn.TEXT, small = true) { t.drawn("") } }
                Title("Draw your mark")
                Say(if (full) FULL else "It is your picture until you choose a photo. Leave it empty and one is drawn for you.", Type.bodySmall, Modifier.padding(bottom = 4.dp), c.text2)
                Swatches(s.dye, onPick = t.dye)
                return@Dyed
            }
            if (few) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!s.busy) IconBtn(R.drawable.ic_arrow_back, "Back", Modifier.offset(x = (-12).dp), onClick = t.back)
                Whole("Make your mark", Type.headline, Modifier.weight(1f).semantics { heading() })
                if (s.drawn.isNotEmpty()) Button("Clear", kind = Btn.TEXT, small = true) { t.drawn("") }
            } else {
                Head(if (s.busy) null else t.back) { if (s.drawn.isNotEmpty()) Button("Clear the drawing", kind = Btn.TEXT, small = true) { t.drawn("") } }
                Title("Make your mark")
            }
            if (s.who != null) Say("${s.who} will be your first contact.", Type.label, Modifier.padding(bottom = 6.dp), Ui.dye.solid)
            Say(if (full) FULL else if (few) "Draw your picture on the tag, or leave it empty: then one is drawn for you." else "Draw on the tag. It is your picture until you choose a photo. Leave it empty and one is drawn for you.", Type.bodySmall, Modifier.padding(bottom = 4.dp), c.text2)
            Swatches(s.dye, tight = few, onPick = t.dye)
            Field(s.name, { t.name(it.take(40)) }, "Your name", keyboard = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            Spacer(Modifier.height(if (few) 10.dp else 14.dp))
            Field(s.handle, { t.handle(it.lowercase().filter { ch -> ch in 'a'..'z' || ch in '0'..'9' || ch == '_' }.take(24)) }, "Handle", start = { Say("@", color = c.text2) }, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii),
                bad = s.taken, note = if (s.taken) "That handle is taken. Try another." else if (few) "3 to 24 letters, digits or underscores." else "Friends can find you by it. 3 to 24 letters, digits or underscores.")
            if (s.problem != null) Say(s.problem, Type.bodySmall, Modifier.padding(top = 10.dp), c.danger)
            if (s.busy && s.slow) Say("This phone is solving a small puzzle that the service asks of every new account, so that nobody can open thousands of them. It can take up to a minute.", Type.bodySmall, Modifier.padding(top = 10.dp), c.text2)
        }
        Chapter.RESTORE -> {
            Head(if (s.busy) null else t.back)
            Title("Restore from a backup")
            Say(if (s.fromCloud) "The recovery key opens the copy in your ${cloudName(s.place)} without the code. Your account moves to this phone, and other phones are signed out." else if (!s.chosen) "Everything comes back: from ${if (s.cloud) "Blomp, your Google Drive or another cloud" else "Blomp or another cloud"} with your code of six digits, or from a backup file with the recovery key. Your account moves to this phone, and other phones are signed out." else "You need two things: the encrypted file, and the recovery key you wrote down when you turned backups on. Your account moves to this phone, and other phones are signed out.", Type.body, Modifier.padding(bottom = 18.dp), c.text2)
            if (s.chosen) {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_check_circle, tint = c.success); Say(if (s.fromCloud) "The copy in your ${cloudName(s.place)}" else "Backup file chosen", Type.titleSmall, Modifier.weight(1f)); if (!s.busy && !s.fromCloud) Button("Change", kind = Btn.TEXT, small = true, onClick = t.choose) }
                Field(s.key, t.key, "Recovery key", hint = "XXXXX-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX", single = false, bad = s.problem != null,
                    note = s.problem ?: "Six groups of five letters and digits, as you wrote them down. Spaces and dashes do not matter. ${s.groups} of 6 so far.",
                    keyboard = KeyboardOptions(KeyboardCapitalization.Characters, false, KeyboardType.Password))
                if (s.busy) Say("Restoring. Large backups can take a few minutes; keep the app open.", Type.bodySmall, Modifier.padding(top = 14.dp), c.text2)
            } else {
                if (s.problem != null) Say(s.problem, Type.bodySmall, Modifier.padding(bottom = 10.dp), c.danger)
                Button("From Blomp", busy = s.busy, onClick = t.blomp)
                Spacer(Modifier.height(10.dp))
                if (s.cloud) { Button("From my Google Drive", kind = Btn.OUTLINE, enabled = !s.busy, onClick = t.drive); Spacer(Modifier.height(10.dp)) }
                Button("Choose the backup file", kind = Btn.OUTLINE, icon = R.drawable.ic_folder, enabled = !s.busy, onClick = t.choose)
                Spacer(Modifier.height(10.dp))
                Button("From another cloud", kind = Btn.OUTLINE, icon = R.drawable.ic_backup, enabled = !s.busy, onClick = t.otherCloud)
                if (s.cloud) Say("If you kept the chats at two places, either of them will do, and the code is the same.", Type.bodySmall, Modifier.padding(top = 14.dp), c.text2)
            }
        }
        Chapter.LINK -> if (s.check != null) {
            Title("Do both phones show this?")
            Say("If the other phone shows the same six digits, tap \u201cThey match\u201d there. If not, tap \u201cStop\u201d.", Type.body, color = c.text2)
            Say(s.check.chunked(3).joinToString(" "), Type.number, Modifier.fillMaxWidth().padding(vertical = 28.dp), align = TextAlign.Center)
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Spinner(); Say("Then your chats are copied here.", color = c.text2) }
        } else {
            Head(t.back)
            Title("Link to my other phone")
            Say("On your other phone, open Settings, then Devices, then Link a device. Point this camera at the code.", Type.bodySmall, Modifier.padding(bottom = 4.dp), c.text2)
            CodeScanner("To read the code on your other phone. The camera is used only while this screen is open.", Modifier.height(room), active = true, note = s.problem, onText = t.linkCode)
        }
        Chapter.REACH -> Dyed(c.dyes[s.dye]) { Reach(s, t) }
        Chapter.LAND -> Spacer(Modifier.height(1.dp))
    }
}

@Composable
private fun Reach(s: Story, t: Turns) {
    val c = Ui.c
    val i = s.station
    Head(if (i > 0) t.back else null) { if (i < 4) Button("Start now", kind = Btn.TEXT, small = true, onClick = t.start) }
    Say(if (i < 4) "Let it reach you \u00b7 ${i + 1} of 4" else "Let it reach you", Type.labelSmall.copy(letterSpacing = 0.4.sp), Modifier.padding(bottom = 4.dp), c.text2)
    if (i < 4) {
        val (title, why) = REASONS[i]
        Title(title)
        Say(why, Type.body, Modifier.padding(bottom = 12.dp), c.text2)
        if (s.allowed[i]) {
            Row(Modifier.padding(bottom = 12.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_check, size = 20.dp, tint = c.success); Say("Allowed", Type.label, color = c.success) }
        }
    } else {
        Title("The rest, when you first need them")
        Say("Each is asked at that moment, with its reason. You can change all of them later in Settings.", Type.body, Modifier.padding(bottom = 6.dp), c.text2)
        Later("Microphone and camera", "For a voice message, a photo or a call.", "Later")
        Later("Location", "Only when you choose to share where you are.", "Later")
        Later("Nearby devices", "For a Bluetooth headset during calls.", "Later")
        Later("Photos and contacts", "Shown in the app while you choose. Only what you choose is sent.", "Later")
        val yes = REASONS.indices.filter { s.allowed[it] }.map { REASONS[it].first }
        val no = REASONS.indices.filter { !s.allowed[it] }.map { REASONS[it].first }
        if (no.isNotEmpty()) Say("Not allowed yet: ${no.joinToString(", ")}. Messages still arrive while the app is open.", Type.bodySmall, Modifier.padding(top = 8.dp), c.text2)
        else if (yes.isNotEmpty()) Say("Allowed: ${yes.joinToString(", ")}.", Type.bodySmall, Modifier.padding(top = 8.dp), c.text2)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Later(title: String, note: String, word: String) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val color = Ui.dye.solid; val bg = Ui.c.bg
    Canvas(Modifier.size(16.dp)) { knot(Offset(size.width / 2, size.height / 2), color, bg, 5.dp.toPx(), open = true, ring = 2.dp.toPx()) }
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
    Say(word, Type.label.copy(fontWeight = FontWeight(560)), color = Ui.c.text2)
}
