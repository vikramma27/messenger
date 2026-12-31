package app.relay.worlds

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Away
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.Knot
import app.relay.core.KnotInside
import app.relay.core.KnotIs
import app.relay.core.Message
import app.relay.core.Said
import app.relay.core.ThreadBook
import app.relay.core.WorldCard
import app.relay.ui.Ask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Day
import app.relay.ui.Dye
import app.relay.ui.Dyed
import app.relay.ui.Film
import app.relay.ui.Glyph
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.Page
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Timed
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.asCard
import app.relay.ui.dayAndTime
import app.relay.ui.dyeOf
import app.relay.ui.oneColumn
import app.relay.ui.rememberNow
import app.relay.ui.safeBottom
import app.relay.ui.shown
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

/** What a countdown is for: its colour, its sign, a title to begin with and what one could tie in. */
internal class Look(val name: String, val title: String, @DrawableRes val icon: Int, private val dye: Int, val ideas: List<String>) { val color: Dye @Composable get() = Ui.c.dyes[dye]; val day get() = Day.dyes[dye] }
internal val LOOKS = listOf(
    Look("Birthday", "Until your birthday", R.drawable.ic_star, 7, listOf("What I like about you", "Do you remember this day?", "A wish for the new year of your life")),
    Look("Trip", "Until we leave", R.drawable.ic_map, 4, listOf("Pack this", "What do you look forward to most?", "A picture of where we are going")),
    Look("Exam", "Until the exam", R.drawable.ic_book, 2, listOf("Today only one chapter", "What do you know well already?", "You have done harder things")),
    Look("Launch", "Until it starts", R.drawable.ic_bolt, 1, listOf("What is ready already", "A look behind the scenes", "Who does what on the day?")),
    Look("Anniversary", "Until our day", R.drawable.ic_favorite, 0, listOf("How it began", "Which day with me would you live again?", "Our song, sung by me")),
    Look("Surprise", "Something is coming", R.drawable.ic_auto_stories, 6, listOf("The first clue", "It begins with this letter", "What do you think it is?")),
)
internal fun ThreadBook.looks() = LOOKS[look.coerceIn(LOOKS.indices)]

/** "3 days 4 h", "4 h 12 min", "12 min". */
internal fun leftWords(ms: Long): String {
    val m = (ms + 59_999) / 60_000; val d = m / 1440; val h = m % 1440 / 60
    return when { ms < 60_000 -> "less than a minute"; d > 0 -> "$d ${if (d == 1L) "day" else "days"}" + (if (h > 0) " $h h" else ""); h > 0 -> "$h h" + (if (m % 60 > 0) " ${m % 60} min" else ""); else -> "$m min" }
}

/** Days are still to come, and nothing comes with them: whoever filled those knots is gone. */
internal fun ThreadBook.shuts(now: Long) = !draft && stopped == 0L && now < times.last() && next(now) == null

/** There is something to look back at: opened, or tied in by [me] and its day has come. */
internal fun ThreadBook.kept(now: Long, me: String) = knots.any { (n, k) -> k.opened > 0 || k.by == me && chat != me && times[n] <= now }

/** Where a countdown stands, in one line. */
internal fun threadState(b: ThreadBook, now: Long, me: String): String {
    val ready = b.ready(now, me).size
    return when { b.draft -> "Not sent yet"; ready > 1 -> "$ready knots can be opened"; ready == 1 -> "A knot can be opened"; b.stopped > 0 -> "Ended early"; b.shuts(now) -> if (b.kept(now, me)) "Its other knots stay shut" else "Its knots stay shut"; b.over(now) -> "All days have come"; else -> b.next(now)?.let { "The next knot opens in ${leftWords(b.times[it] - now)}" } ?: "All days have come" }
}

/** The common time, new only when a knot of [b] comes to its hour: the page stands still in between. */
@Composable
internal fun rememberHour(b: ThreadBook?): Long {
    val e = LocalActs.current.engine; var now by remember(b) { mutableLongStateOf(e.now()) }
    LaunchedEffect(b) { if (b != null) while (true) { delay(1_000); val t = e.now(); if (b.times.any { it > now && it <= t }) now = t } }
    return now
}

/** The names of the people in it, "you" for oneself. */
@Composable
internal fun rememberNames(ids: Set<String>): Map<String, String> {
    val e = LocalActs.current.engine
    return produceState(emptyMap<String, String>(), ids) { val me = e.me.value?.id; value = e.tx { ids.associateWith { if (it == me) "you" else contact(it)?.shown ?: "somebody" } } }.value
}

@Composable
private fun rememberChat(chat: String): ChatItem? { val a = LocalActs.current; val x by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null); return x }

// ---- in the chat

/** The countdown as it stands in its chat: its cord, and when the next knot opens. */
@Composable
internal fun ThreadPiece(m: Message, w: WorldCard, quiet: Color, time: @Composable () -> Unit) {
    val e = LocalActs.current.engine; val nav = LocalNav.current; val me = e.me.collectAsStateWithLifecycle().value?.id.orEmpty()
    val b by remember(w.seed) { e.threads.bookFlow(m.chat, w.seed) }.collectAsStateWithLifecycle(null); val now = rememberHour(b); val x = b; val ink = LocalContentColor.current
    Column(Modifier.asCard().clickable(onClickLabel = "Open the countdown") { nav.go(Page.Thread(m.chat, w.seed)) }.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(x?.looks()?.icon ?: R.drawable.ic_schedule, size = 20.dp); Say(w.title, Type.titleSmall, Modifier.weight(1f)) }
        if (x != null) LyingCord(x.times.indices.map { x.state(it, now, me) }, ink, ink.copy(alpha = 0.5f), if (m.mine) Ui.c.bubbleOut else Ui.dye.tint, Modifier.fillMaxWidth().height(40.dp))
        Timed(time) { if (x == null) Say("Tap to open", Type.caption, color = quiet) else Standing(x, me, quiet, hour = now) }
    }
}
/** One line that goes on with the time; nothing else is drawn again for it. */
@Composable
private fun Standing(b: ThreadBook, me: String, color: Color, style: TextStyle = Type.caption, hour: Long = 0) { val now = maxOf(rememberNow(5_000), hour); Say(threadState(b, now, me), style, color = color) }

// ---- the page

@Composable
fun ThreadPage(chat: String, id: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine; val me = e.me.collectAsStateWithLifecycle().value?.id.orEmpty()
    val b by remember(id) { e.threads.bookFlow(chat, id).map { it to true } }.collectAsStateWithLifecycle(null to false); val m by remember(id) { a.dao.messageFlow(id) }.collectAsStateWithLifecycle(null)
    val item = rememberChat(chat); var edits by rememberSaveable { mutableStateOf(false) }; var keeps by rememberSaveable { mutableStateOf(false) }; val x = b.first
    LaunchedEffect(id, m?.message?.guid) { a.run { e.threads.heal(chat, id, m?.message?.takeIf { !it.mine }?.sender) } }
    if (x == null) return Dyed(chat) { Hall("Countdown", R.drawable.ic_schedule, dyeOf(chat), { nav.back() }) { if (b.second) Say(if (m?.message?.deleted == false) "This countdown has not come yet. It is asked for, and appears by itself." else "This countdown is no longer on this phone.", Type.body, Modifier.padding(20.dp).padding(top = HEM_ROOM), Ui.c.text2) } }
    if (edits && x.draft) { BackHandler { edits = false }; return ThreadForm(chat, x, { edits = false }) { edits = false } }
    if (keeps) { BackHandler { keeps = false }; return KeepPage(x, item) { keeps = false } }
    val look = x.looks(); val now = rememberHour(x); val rows by remember(id) { e.threads.rowsFlow(chat, id) }.collectAsStateWithLifecycle(emptyMap()); val said by remember(id) { e.threads.saidFlow(chat, id) }.collectAsStateWithLifecycle(emptyMap())
    val leaving by remember(id) { e.threads.leavingFlow(chat, id) }.collectAsStateWithLifecycle(emptySet()); var fill by rememberSaveable { mutableIntStateOf(-1) }; var asks by rememberSaveable { mutableStateOf("") }; var fresh by remember { mutableIntStateOf(-1) }; var busy by remember { mutableStateOf(false) }
    val names = rememberNames(remember(x.knots, said) { x.knots.values.map { it.by }.toSet() + said.values.flatten().map { it.who } + x.maker }); val self = item?.chat?.kind == ChatKind.SELF; val mine = x.maker == me; val list = rememberLazyListState(); val tight = rememberTight()
    // It opens where something is to be done: at the first knot that can be opened, else at the next one.
    LaunchedEffect(id) { val t = x.ready(now, me).firstOrNull() ?: x.next(now) ?: 0; if (t > 2) list.scrollToItem(t) }
    Dyed(look.color) { Hall("Countdown", look.icon, look.color, { nav.back() }, note = item?.let { if (self) "For yourself" else "With ${it.shown}" }, actions = {
        Menu(buildList {
            if (x.draft) { add(MenuItem("Change the days", R.drawable.ic_event) { edits = true }); add(MenuItem("Throw it away", R.drawable.ic_delete, danger = true) { asks = "discard" }) }
            else { if (x.knots.values.any { it.opened > 0 } || mine) add(MenuItem("Look back", R.drawable.ic_history) { keeps = true })
                if (mine && !x.over(now)) add(MenuItem("End it early", R.drawable.ic_stop, danger = true) { asks = "stop" }); add(MenuItem("Take it off this phone", R.drawable.ic_delete, danger = true) { asks = "forget" }) }
        })
    }) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().oneColumn(), list, PaddingValues(top = HEM_ROOM, bottom = 24.dp)) {
            item("head") { Head(x, me, self, names[x.maker].orEmpty(), now) }
            itemsIndexed(x.times, { n, _ -> n }) { n, t ->
                val k = x.knots[n]; val s = x.state(n, now, me); val can = (x.draft || x.stopped == 0L && t > now && !x.cut) && (mine || x.fill) && (k == null || k.by == me)
                KnotLine(x, n, s, k, rows[n]?.inside, said[n].orEmpty(), now, me, self, names, n in leaving, n == fresh, { fresh = -1 }, if (can) ({ fill = n }) else if (k != null && mine && t > now && x.stopped == 0L) ({ asks = "empty/$n" }) else null) { e.threads.open(chat, id, n); fresh = n }
            }
            if (x.draft && tight) item("bare") { Bare(x, Modifier.padding(horizontal = 16.dp)) }
            if (!x.draft && x.over(now)) item("end") { Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) { Say(if (x.stopped > 0) "This countdown was ended early. What was opened stays." else if (x.shuts(now)) "Nothing more comes here." + (if (x.kept(now, me)) " What was opened stays." else "") else "All days have come.", Type.body, color = Ui.c.text2); if (x.kept(now, me)) Button("Look back at all of it", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_history) { keeps = true } } }
        }
        if (x.draft) Column(Modifier.oneColumn().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom(), Arrangement.spacedBy(6.dp)) {
            if (!tight) Bare(x)
            Button(if (self) "Start it" else "Start it and send it", Modifier.fillMaxWidth(), enabled = x.knots.isNotEmpty() || x.fill, busy = busy) { if (!busy) { busy = true; a.run { try { engine.threads.start(chat, id) } finally { busy = false } } } }
        }
    }
        if (fill in x.times.indices) KnotSheet(x, fill, rows[fill]?.inside) { fill = -1 }
        when {
            asks == "discard" -> Ask("Throw it away?", "What you have tied in is deleted. Nobody has got it yet.", "Throw away", onNo = { asks = "" }) { asks = ""; a.run({ nav.back() }) { engine.threads.discard(chat, id) } }
            asks == "stop" -> Ask("End it early?", "Knots that nobody has opened yet disappear" + (if (self) "." else ", for everybody.") + " What was opened stays.", "End it", onNo = { asks = "" }) { asks = ""; a.run { engine.threads.stop(chat, id) } }
            asks == "forget" -> Ask("Take it off this phone?", if (mine && !x.over(now) && !self) "You made it, so it also ends for the others: they keep only what they have opened." else "All its knots go from this phone. The others keep theirs.", "Take it off", onNo = { asks = "" }) { asks = ""; a.run({ nav.back() }) { val c = m?.message; if (c != null && !c.deleted) chats.delete(listOf(c), false) else engine.threads.forget(chat, id) } }
            asks.startsWith("empty/") -> { val n = asks.substringAfter('/').toInt(); Ask("Take it out?", "${names[x.knots[n]?.by].orEmpty().replaceFirstChar(Char::uppercase)} tied this in. The knot is empty again, for everybody.", "Take it out", onNo = { asks = "" }) { asks = ""; a.run { engine.threads.empty(chat, id, n) } } }
        }
    }
}
/** How many knots of a draft are empty still. */
@Composable
private fun Bare(x: ThreadBook, modifier: Modifier = Modifier) { val bare = x.times.size - x.knots.size; if (bare > 0) Say(if (x.fill) "${count(bare, "knot is", "knots are")} empty. Everybody in the group can fill them later." else "${count(bare, "knot is", "knots are")} still empty. You can fill them later, until their day.", Type.caption, modifier, Ui.c.text2) }
/** So little height, or letters so large, that what stands below a list goes with the list. */
@Composable
internal fun rememberTight(): Boolean { val near = LocalDensity.current; return with(near) { LocalWindowInfo.current.containerSize.height.toDp() } / near.fontScale < 420.dp }
private fun count(n: Int, one: String, more: String) = "$n ${if (n == 1) one else more}"

@Composable
private fun Head(b: ThreadBook, me: String, self: Boolean, maker: String, hour: Long) = Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp), Arrangement.spacedBy(6.dp)) {
    Say(b.title, Type.headline, Modifier.semantics { heading() }); if (!b.draft) Standing(b, me, Ui.dye.solid, Type.titleSmall, hour)
    Say(when {
        b.draft -> "Touch a knot and tie something in. Nobody sees it before you start."
        self -> "Only on your own phones."
        b.stopped > 0 || b.shuts(hour) -> ""
        !b.sealed -> "Every knot opens on time, also when the phone of whoever filled it is off. A skilled person could look early."
        b.maker == me -> "Each key leaves your phone on its day. If your phone is off then, the knot opens when it is back."
        else -> "Each key comes from the phone of whoever filled the knot, on its day. If that phone is off, the knot opens when it is back."
    }.let { if (b.maker != me && !b.draft && maker.isNotEmpty()) "From $maker. $it" else it }, Type.bodySmall, color = Ui.c.text2)
}

/** One knot: its day, what is known of it, and what was in it once it is open. */
@Composable
private fun KnotLine(b: ThreadBook, n: Int, s: KnotIs, k: Knot?, inside: KnotInside?, said: List<Said>, now: Long, me: String, self: Boolean, names: Map<String, String>, leaving: Boolean, fresh: Boolean, onSeen: () -> Unit, onFill: (() -> Unit)?, onOpen: suspend () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val own = k?.by == me && !self; val passed = !b.draft && b.times[n] <= now; val shows = k != null && (s == KnotIs.OPEN || own && passed); val pull = s == KnotIs.READY && !own
    val from = k?.let { names[it.by] }.orEmpty(); val still = Ui.still; val roll = remember(fresh) { Animatable(if (fresh && !still) 0f else 1f) }
    LaunchedEffect(fresh) { if (fresh) { roll.animateTo(1f, tween(if (still) 0 else 900, easing = Film.glide)); onSeen() } }
    val who = from.replaceFirstChar(Char::uppercase)
    val note = when {
        k == null -> if (onFill != null) "Empty. Touch to tie something in" else if (passed) "Nothing was in it" else if (b.dead(n)) "Nothing is in it, and nothing comes" else "Nothing is in it yet"
        shows || pull -> if (self) "" else if (own) "From you" else "From $from"
        s == KnotIs.NEVER && k.by == me -> kindOf(inside) + ". It reaches nobody here any more"
        s == KnotIs.NEVER -> when (b.away[k.by]) { Away.LEFT -> "You are no longer in this group"; Away.BLOCKED -> "You have blocked $from"; Away.DELETED -> "$who has deleted the account"; Away.PARTED -> "You are no longer connected with $from"; else -> "$who is no longer in this group" } + ", so this knot stays shut"
        s == KnotIs.WAITS -> "Its day has come. It waits for the phone of $from, and opens when that phone is online"
        s == KnotIs.LOCKED -> "Answer the question before it first"
        k.by == me -> kindOf(inside) + (inside?.text?.takeIf { it.isNotEmpty() }?.let { ": $it" } ?: "") + (if (leaving) ". Still on its way" else "")
        else -> "Shut. From $from"
    }
    Box(Modifier.fillMaxWidth().onCord(n, n == b.times.lastIndex, if (own && s == KnotIs.READY) KnotIs.OPEN else s, Ui.dye.solid, Ui.dye.solid.copy(alpha = 0.45f).compositeOver(Ui.c.bg), Ui.c.bg, n < b.times.lastIndex && b.times[n + 1] <= now && !b.draft)) {
        Column(Modifier.fillMaxWidth().padding(start = KNOT_ROOM, end = 16.dp, bottom = 10.dp).then(if (shows || pull) Modifier.clip(Shape.l).background(Ui.c.surface).border(1.dp, Ui.c.line, Shape.l).padding(14.dp) else Modifier.clip(Shape.m).then(if (onFill != null) Modifier.clickable(onClickLabel = if (k == null) "Tie something in" else "Change it", onClick = onFill) else Modifier).heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 6.dp)), Arrangement.spacedBy(if (shows) 8.dp else 0.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Say(dayAndTime(c, a.wall(b.times[n])), Type.titleSmall, Modifier.weight(1f)); if (k?.lock == true && !shows) Glyph(R.drawable.ic_key, size = 18.dp, tint = Ui.c.text2, label = "The next knot waits for an answer to this one") }
            if (note.isNotEmpty()) Say(note, Type.bodySmall, color = Ui.c.text2, lines = 3)
            if (pull) PullKnot(onOpen)
            if (shows) Column(Modifier.unrolls({ roll.value }, Ui.dye.tint, Ui.dye.solid)) { if (inside == null) Say("This knot cannot be read on this phone.", Type.body, color = Ui.c.text2) else InsideView(b, n, k, inside, said, me, names, answers = !own && b.stopped == 0L || self) }
        }
    }
}
