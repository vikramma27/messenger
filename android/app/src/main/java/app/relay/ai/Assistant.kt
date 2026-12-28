package app.relay.ai

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.relay.Graph
import app.relay.core.Bond
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Extra
import app.relay.core.FileRow
import app.relay.core.Hit
import app.relay.core.Message
import app.relay.core.MessageItem
import app.relay.core.MessageKind
import app.relay.core.Quote
import app.relay.core.Settings
import app.relay.core.SpokenRow
import app.relay.core.json
import app.relay.work.ModelWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ln

/** What the person sees about the assistant. */
sealed interface Mind {
    data object Off : Mind
    data object Looking : Mind
    /** No model yet: only the simple helpers work. [own] is a model that Android itself can fetch. */
    data class Simple(val own: String?) : Mind
    /** [waits]: there is no connection it may use now. It goes on by itself. */
    data class Loading(val id: String, val share: Float, val waits: Boolean = false) : Mind
    data class Ready(val name: String) : Mind
}

/** One version of the phone's own model and whether it can be used. */
class Nano(val id: String, val name: String, val status: Own.Status)

/** How long Android may take to say which models it has, in milliseconds. */
private const val LOOK = 6_000L

/**
 * The assistant. It runs on this phone and reads only what a tap hands to it. Nothing is sent
 * anywhere; the only connection it ever makes is the download of a model, when asked to.
 */
class Assistant(
    private val graph: Graph, private val phone: () -> List<Own> = { phoneBrains(graph.app) },
    private val open: (Model, File) -> Brain = { m, f -> FileBrain(graph.app, m, f) }, private val patience: Long = 120_000,
    val catalogue: Catalogue = Catalogue(graph.app),
) {
    val mind = MutableStateFlow<Mind>(Mind.Off)
    val failed = MutableStateFlow<Exception?>(null)
    val models by lazy { Models(graph.app) }
    /** The chat it was asked about, from the chat's own menu. */
    val scope = MutableStateFlow<Pair<String, String>?>(null)
    val ears by lazy { Ears(graph.app) }
    private var brain: Brain? = null
    private var owns: List<Own>? = null
    /** What Android offers by itself, best first. Null while nobody has looked. */
    val nanos = MutableStateFlow<List<Nano>?>(null)
    private var asked = false
    private var load: Job? = null
    private var quiet: Job? = null
    private var waking: Job? = null
    /** How many new messages of the chat in [scope] should be summed up as soon as the page opens. */
    val fresh = MutableStateFlow(0)

    init {
        graph.app.registerComponentCallbacks(object : ComponentCallbacks2 {
            @Suppress("DEPRECATION") override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) { rest(); shared = null } } // also when the app is left
            override fun onConfigurationChanged(c: Configuration) = Unit
            @Deprecated("Android asks this way before 14") override fun onLowMemory() = rest()
        })
        graph.scope.launch { ModelWork.follow(graph.app).collect { w ->
            when {
                w == null -> Unit
                w.over -> { failed.value = w.why?.let(::IllegalStateException); if (mind.value is Mind.Loading) { mind.value = Mind.Off; letGo(); wake() } }
                graph.engine.settings.value.ai -> { failed.value = null; mind.value = Mind.Loading(w.id, w.share ?: models.find(w.id)?.let { models.started(it).toFloat() / it.size } ?: 0f, w.waits) }
            }
        } }
        graph.scope.launch { graph.calls.now.collect { if (it != null) rest() } }
    }

    /** A model takes hundreds of megabytes, or more. It leaves after two quiet minutes, when the app is left, when a call begins, and when Android asks. */
    fun rest() { quiet?.cancel(); brain?.let { b -> graph.scope.launch(Dispatchers.Default) { b.rest() } } }
    private fun restSoon() { quiet?.cancel(); quiet = graph.scope.launch { delay(patience); rest() } }
    private fun letGo() { brain?.takeIf { it !is Own }?.close(); brain = null }

    val memory: Int by lazy { ActivityManager.MemoryInfo().also { graph.app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem.let { ((it + 700_000_000) / 1_000_000_000).toInt() } }
    /** Android's own recogniser (Android 13 and later), or else a downloaded model that hears. */
    val canHear get() = ears.can || models.here().any { it.hears }

    fun about(chat: String, name: String, sum: Int = 0) { scope.value = chat to name; fresh.value = sum }

    /** Finds the best thing this phone has. Called when the assistant is on and its page or a chat needs it. */
    suspend fun wake() {
        val s = graph.engine.settings.value
        if (!s.ai) { sleep(); return }
        if (brain != null) return
        // While another model comes, one that is here already answers: the download may wait days for Wi-Fi.
        if (mind.value is Mind.Loading) { brain = models.here().sortedByDescending { it.id == s.aiEngine }.firstOrNull()?.let { open(it, models.file(it)) }; return }
        mind.value = Mind.Looking
        val chosen = s.aiEngine
        val all = look()
        val own = all.firstOrNull { (o, s) -> s == Own.Status.Ready && (chosen.isEmpty() || chosen == o.id) }?.first
        val m = models.here().filter { chosen.isEmpty() || chosen == it.id }.maxByOrNull { it.size }
        brain = own ?: m?.let { open(it, models.file(it)) }
        val can = all.firstOrNull { it.second == Own.Status.Can }?.first
        mind.value = brain?.let { Mind.Ready(it.name) } ?: Mind.Simple(can?.id)
        // The phone has a model of its own that only has to be fetched: on Wi-Fi that happens by itself, once the assistant is on.
        if (brain == null && can != null && !asked && !metered()) { asked = true; fetch(can.id) }
    }

    /** Asks Android for its own models. The answer can change: after an update, or some hours after a new phone was set up. */
    private suspend fun look(): List<Pair<Own, Own.Status>> {
        val all = owns ?: (try { phone() } catch (x: Exception) { emptyList<Own>().also { nanos.value = listOf(Nano(PHONE, "Gemini Nano", Own.Status.No(0))) } }).also { owns = it }
        // It may never answer, or fall over in ways Google's paper does not name: then there is no such model for now.
        val end = System.nanoTime() + LOOK * 1_000_000
        val told = all.map { o ->
            val said = try { withTimeoutOrNull(((end - System.nanoTime()) / 1_000_000).coerceAtLeast(200)) { o.status() } } catch (x: CancellationException) { throw x } catch (_: Exception) { null }
            o to (said ?: Own.Status.No(0))
        }
        if (told.isNotEmpty()) nanos.value = told.map { (o, s) -> Nano(o.id, o.name, s) }
        return told
    }

    /** Looks for a model, but keeps nobody waiting longer than [most]: the search goes on by itself, for the next time. */
    private suspend fun wakeWithin(most: Long) {
        val j = waking?.takeIf { it.isActive } ?: graph.scope.launch { wake() }.also { waking = it }
        withTimeoutOrNull(most) { j.join() }
    }

    /** Looks again, for the person who has just updated something. */
    suspend fun lookAgain() { if (mind.value !is Mind.Loading) { letGo(); owns?.forEach { runCatching { it.close() } }; owns = null; asked = false; wake() } }

    private fun metered() = graph.app.getSystemService(ConnectivityManager::class.java).let { n -> n.getNetworkCapabilities(n.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true }

    fun sleep() { forgetReplies(); stopFetching(); quiet?.cancel(); letGo(); owns?.forEach { runCatching { it.close() } }; owns = null; nanos.value = null; asked = false; mind.value = Mind.Off }

    suspend fun choose(id: String) { graph.engine.save { it.copy(aiEngine = id) }; letGo(); wake() }

    fun fetch(m: Model, anyNet: Boolean = false) {
        // A full phone cannot even keep the note about the model: it is said on the list, not ended by a crash.
        try { models.note(m) } catch (x: java.io.IOException) { failed.value = IllegalStateException("no_space"); return }
        fetch(m.id, anyNet)
    }

    /** Loads a model, or lets Android fetch its own. It goes on when the app is left or the phone restarts. [anyNet]: mobile data may be used too. */
    fun fetch(id: String, anyNet: Boolean = false) {
        if (load?.isActive == true) return
        failed.value = null
        if (!id.startsWith(PHONE)) return ModelWork.start(graph.app, id, anyNet)
        mind.value = Mind.Loading(id, 0f)
        load = graph.scope.launch {
            try {
                (look().firstOrNull { it.first.id == id }?.first ?: return@launch).download().collect { mind.value = Mind.Loading(id, it) }
                graph.engine.save { it.copy(aiEngine = id) }
            } catch (x: CancellationException) { throw x } catch (x: Exception) { failed.value = x } finally { mind.value = Mind.Off; letGo(); graph.scope.launch { load?.join(); wake() } }
        }
    }

    fun stopFetching() { load?.cancel(); ModelWork.stop(graph.app) }
    suspend fun drop(m: Model) { letGo(); withContext(Dispatchers.IO) { models.drop(m) }; if (graph.engine.settings.value.aiEngine == m.id) graph.engine.save { it.copy(aiEngine = "") }; wake() }

    // ---- asking

    enum class Task { ASK, CHATS, SUM, TRANSLATE, REWRITE, REPLY, EXPLAIN }

    private fun rules(t: Task, language: String) = Rules.of(t.name, language)

    /** Null when there is no model; the caller then says what is missing. */
    suspend fun ask(t: Task, text: String, language: String = graph.engine.settings.value.aiLanguage): Flow<String>? {
        wake()
        val b = brain ?: return null
        if (!b.writes(language)) return kotlinx.coroutines.flow.flowOf(cannot(b.name, language)) // a measured weak answer is worse than none
        quiet?.cancel()
        return b.ask(rules(t, language), text.takeLast(b.reach)).onCompletion { restSoon() }
    }

    /** A text to rewrite stays in its own language, whatever language is chosen for answers. */
    suspend fun rewrite(text: String): Flow<String>? = ask(Task.REWRITE, text, Simple.language(text))

    /** A question about one chat, or a reply to draft. A chat without a written message is not handed to the model, which would invent. */
    suspend fun aboutChat(chat: String, reply: Boolean, question: String = "", from: List<Hit> = emptyList()): Flow<String>? {
        val l = lines(chat)
        if (l.isEmpty()) return kotlinx.coroutines.flow.flowOf(NOTHING_WRITTEN)
        val end = l.joinToString("\n") { "${it.first}: ${it.second}" }
        // What was found further back stands before the end of the chat, with its days.
        val old = from.map { told(it).substringAfter("] ") }.filter { o -> l.none { o.endsWith(": " + it.second.take(400)) } }
        val text = if (old.isEmpty()) end else old.joinToString("\n") + "\n\nThe last messages:\n" + end.takeLast(((brain?.reach ?: 5_000) - question.length - 300 - old.sumOf { it.length + 1 }).coerceAtLeast(400))
        if (reply) return ask(Task.REPLY, text, Simple.language(l.takeLast(4).joinToString("\n") { it.second })) // a reply in the chat's own language
        return ask(Task.ASK, if (question.isEmpty()) text else "$text\n\nQuestion about these messages: $question")
    }

    /** The end of a chat as plain lines, oldest first. */
    suspend fun lines(chat: String, most: Int = 50): List<Pair<String, String>> = graph.engine.tx {
        latest(chat, most).map { it.message }.filter { it.kind == MessageKind.TEXT && !it.deleted && it.body.isNotBlank() }.reversed().map { (if (it.mine) "Me" else contact(it.sender)?.shown ?: "Contact") to it.body.take(600) }
    }

    /** Points of a chat, by the model or, without one, by simple rules that only pick out sentences. */
    suspend fun summary(chat: String, last: Int = 50): Flow<String>? {
        val l = lines(chat, last.coerceIn(1, 200))
        if (l.isEmpty()) return kotlinx.coroutines.flow.flowOf("There is nothing new to read here.")
        return ask(Task.SUM, l.joinToString("\n") { "${it.first}: ${it.second}" }) ?: kotlinx.coroutines.flow.flowOf(Simple.points(l))
    }

    /** The messages that fit a question best, oldest first. Chats behind the lock are never among them. */
    suspend fun find(question: String, most: Int = 20): List<Hit> {
        val words = Simple.words(question)
        if (words.isEmpty()) return emptyList()
        val score = HashMap<Long, Double>(); val hits = HashMap<Long, Hit>()
        for (w in words) {
            val found = graph.engine.chats.search(w)
            val worth = 1 / ln(2.0 + found.size) // a rare word says more than one that is everywhere
            found.forEach { h -> hits[h.message.id] = h; score.merge(h.message.id, worth, Double::plus) }
        }
        // "What did Contact say": a name in the question counts too, and alone it means the end of that chat.
        val named = hits.values.filter { h -> words.any { w -> h.title.contains(w, true) || h.senderName?.contains(w, true) == true } }
        named.forEach { score.merge(it.message.id, 0.5, Double::plus) }
        if (named.size < 5) graph.engine.tx {
            chats().filter { !it.locked }.mapNotNull { c -> (if (c.kind == ChatKind.DIRECT) contact(c.id)?.shown.orEmpty() else c.title).takeIf { n -> words.any { w -> n.split(' ').any { it.startsWith(w, true) } } }?.let { c to it } }.take(3)
                .forEach { (c, n) -> latest(c.id, 15).map { it.message }.filter { it.kind == MessageKind.TEXT && !it.deleted && it.body.isNotBlank() }.forEach { m -> hits.putIfAbsent(m.id, Hit(m, n, contact(m.sender)?.shown)); score.merge(m.id, 0.3, Double::plus) } }
        }
        return hits.values.sortedWith(compareByDescending<Hit> { score[it.message.id] }.thenByDescending { it.message.at }).take(most).sortedBy { it.message.at }
    }

    /** What was found for a question. [told] is the thing itself, or the sentence that was said, out of [source]; [also] is another answer that was written too. [all]: the messages it is about, the best first. */
    class Found(val told: Recall.Fit?, val source: Hit?, val also: String?, val all: List<Hit>)

    /**
     * Looks through all chats, or through one from its beginning, and lifts out what was asked for: the day, the place, the number.
     * No model is needed for it, and nothing is said that does not stand in a message. Hidden chats are never among all chats.
     */
    suspend fun recall(question: String, chat: String? = null, zone: ZoneId = ZoneId.systemDefault()): Found = withContext(Dispatchers.Default) {
        val e = graph.engine
        val rooms = e.tx { chats() }.associateBy { it.id }
        val persons = e.tx { everybody() }
        val inside = chat?.let { rooms[it] }?.takeIf { it.kind == ChatKind.DIRECT }?.let { c -> persons.find { it.id == c.id }?.shown }
        val q = Recall.ask(question, persons.flatMap { listOf(it.shown, it.name) }.filter { it.isNotBlank() }.distinct(), LocalDate.now(zone), inside)
        fun day(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val from = q.since?.let { day(it.start) } ?: 0L
        val until = q.since?.let { day(it.endInclusive.plusDays(1)) } ?: Long.MAX_VALUE
        // "What did we talk about yesterday?": there is no word to look for, the day itself is asked about.
        if (q.empty) return@withContext Found(null, null, null, if (q.since == null) emptyList() else e.tx { written(chat, from, until, 20) })
        if (q.onlyPersons && q.want in setOf(Recall.Want.SAID, Recall.Want.THING, Recall.Want.WHO)) {
            // Somebody's name alone means what they wrote last.
            val who = persons.filter { p -> !p.shown.isBlank() && q.about.any { t -> p.shown.split(' ').any { it.startsWith(t.word, true) } } }.map { it.id }.toSet()
            val said = if (chat != null) e.tx { written(chat, from, until, 300) }.filter { it.message.sender in who } else who.filter { rooms[it]?.locked == false }.take(3).flatMap { e.tx { written(it, from, until, 300) } }.filter { !it.message.mine }
            if (said.isNotEmpty() || q.since != null) return@withContext Found(null, null, null, said.sortedByDescending { it.message.at }.take(10))
        }
        val hits = LinkedHashMap<Long, Hit>()
        fun keep(l: List<Hit>) = l.forEach { if (it.message.at in from until until) hits.putIfAbsent(it.message.id, it) }
        for (t in q.about + q.persons) keep(e.chats.searchAny(t.same, chat))
        keep(e.chats.searchAny(q.called, chat, 500))
        // A number or an address is often sent without a word: there every message of that chat is looked at that could hold one.
        // So is an amount between two people: "I gave you 500".
        val amount = q.want == Recall.Want.MONEY && q.about.any { it.person } && q.about.all { it.person || it.light }
        if (amount || q.personal && q.want != Recall.Want.BIRTHDAY) (if (chat != null) listOf(chat) else persons.filter { p -> (q.persons + q.about.filter { it.person }).any { t -> p.shown.split(' ').any { it.startsWith(t.word, true) } } }.map { it.id }.filter { rooms[it]?.locked == false }.take(3))
            .forEach { c -> keep(e.tx { written(c, from, until, 3_000) }.filter { h -> h.message.body.any(Char::isDigit) || '@' in h.message.body }) }
        fun line(m: Message, title: String, sender: String?) = Recall.Line(m.id, m.body, if (m.mine) "" else sender ?: title, title, m.mine, m.at, rooms[m.chat]?.kind != ChatKind.DIRECT)
        val lines = hits.values.filter { it.message.body.isNotBlank() }.map { line(it.message, it.title, it.senderName) }
        val fits = lines.map { Recall.weigh(q, it, zone) }
        // Asked in the chat, answered in the next message.
        val asked = fits.filter { f -> f.said == null || f.whole || '?' in f.line.text }.sortedByDescending { it.line.at }.take(60).mapNotNull { f ->
            val h = hits.getValue(f.line.key)
            val next = e.tx { behind(h.message.chat, h.message.guid, h.message.at, h.message.id, h.message.at + 86_400_000L, 6).map { m -> Hit(m, h.title, if (m.mine) null else contact(m.sender)?.shown) } }
            Recall.reply(q, f.line, next.map { line(it.message, it.title, it.senderName) }, zone)?.also { r -> next.first { it.message.id == r.line.key }.let { hits.putIfAbsent(it.message.id, it) } }
        }
        val good = (asked + fits).filter { it.sure }.sortedWith(Recall.BEST)
        val best = Recall.best(good, zone)
        val also = if (best == null || best.whole || q.want == Recall.Want.WHO) null else good.firstOrNull { !it.whole && it.means != Recall.WISHED && it.score > best.score - 0.35 && !Recall.same(it, best, zone) }?.said
        val rest = (asked + fits).filter { it.met >= (if (best == null) 0.3 else Recall.SURE) }.sortedWith(Recall.BEST)
        Found(best, best?.let { hits[it.line.key] }, also, (listOfNotNull(best) + rest).mapNotNull { hits[it.line.key] }.distinctBy { it.message.id }.take(20))
    }

    /** Whether a model is here that may answer in the chosen language. */
    suspend fun speaks(): Boolean { wake(); return brain?.writes(graph.engine.settings.value.aiLanguage) == true }

    private fun told(h: Hit) = "[${h.title}] ${if (h.message.mine) "Me" else h.senderName ?: "Contact"}, ${DAY.format(Instant.ofEpochMilli(h.message.at).atZone(ZoneId.systemDefault()))}: ${h.message.body.take(400)}"

    /** An answer from the person's own chats, made only of [from]. */
    suspend fun answer(question: String, from: List<Hit>): Flow<String>? {
        val l = from.map(::told)
        val room = (brain?.reach ?: 5_000) - question.length - 200
        var used = 0
        val fits = l.asReversed().takeWhile { used += it.length + 1; used < room }.asReversed()
        return ask(Task.CHATS, "${fits.joinToString("\n")}\n\nQuestion: $question")
    }

    // ---- suggested replies, see [Habits]: worked out from the messages each time, nothing of it is stored

    private val habits = Habits()
    private val thinking = Mutex()
    /** The everyday phrases of all open chats. They are read once when the first chat needs them, and again after a while. */
    @Volatile private var shared: Habits.Shared? = null
    @Volatile private var sharedAt = 0L
    private var sharing: Job? = null

    fun forgetReplies() { sharing?.cancel(); sharing = null; shared = null; graph.scope.launch(Dispatchers.Default) { thinking.withLock { habits.forget() } } }

    private fun strangers(people: List<Contact>, but: String?): Set<String> = people.filter { it.id != but }.flatMapTo(HashSet()) { p -> NAME.findAll("${p.alias.orEmpty()} ${p.name} ${p.handle}".lowercase()).map { it.value }.filter { it.length > 2 && !Sayings.known(it) } } -
        people.find { it.id == but }?.let { p -> NAME.findAll("${p.alias.orEmpty()} ${p.name}".lowercase()).map { it.value }.toSet() }.orEmpty()
    private fun labels(p: Contact?) = p?.labels.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    private fun line(r: SpokenRow) = Habits.Line(r.id, r.guid, r.sender, r.mine, r.at, r.body, if (r.reply.isEmpty()) "" else QUOTED.find(r.reply)?.groupValues?.get(1).orEmpty())

    private suspend fun gather() {
        val e = graph.engine
        val people = e.tx { everybody() }; val who = people.associateBy { it.id }
        val open = e.tx { chats() }.filter { c -> c.kind == ChatKind.DIRECT && !c.locked && c.timer == 0 && who[c.id]?.bond == Bond.FRIEND }.sortedByDescending { it.lastAt }.take(40)
        // One chat at a time, so that nothing else has to wait for all of them.
        val lines = open.associate { c -> c.id to e.tx { spoken(c.id, 160) }.asReversed().map(::line) }
        thinking.withLock { shared = habits.share(lines, open.associate { it.id to labels(who[it.id]) }, strangers(people, null), e.now()); sharedAt = e.now() }
    }
    private fun share(): Job = sharing?.takeIf { it.isActive } ?: graph.scope.launch(Dispatchers.Default) { gather() }.also { sharing = it }

    /**
     * Up to three short answers to the last message, in this person's own words where they are known. No model is asked: the row is there at once
     * on every phone. A chat that is hidden, or whose messages disappear, teaches nothing, not even itself.
     */
    suspend fun replies(id: String): List<String> {
        val e = graph.engine
        val s: Settings = e.settings.value
        if (!s.ai || !s.aiReplies) { if (shared != null) forgetReplies(); return emptyList() }
        class Sight(val chat: Chat, val rows: List<SpokenRow>, val last: MessageItem, val people: List<Contact>)
        val x = e.tx {
            val c = chat(id) ?: return@tx null
            val last = latest(id, 1).firstOrNull() ?: return@tx null
            val m = last.message
            if (m.mine || m.deleted || m.kind != MessageKind.TEXT || m.body.isBlank() || last.files.any { it.once }) return@tx null
            Sight(c, if (c.locked || c.timer > 0) emptyList() else spoken(id, REMEMBERED), last, everybody())
        } ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val m = x.last.message; val group = x.chat.kind == ChatKind.GROUP; val writer = x.people.find { it.id == m.sender }
            if (writer?.bond == Bond.BLOCKED) return@withContext emptyList()
            val blocked = if (group) x.people.filter { it.bond == Bond.BLOCKED }.map { it.id }.toSet() else emptySet()
            val lines = x.rows.filter { it.sender !in blocked || it.mine }.map(::line).asReversed()
            // Several short messages in a row are one thing said.
            val before = lines.dropLastWhile { it.guid != m.guid }.dropLast(1).takeLastWhile { !it.mine && it.who == m.sender && m.at - it.at < 30 * 60_000L }.takeLast(3).map { it.text }
            val scene = Habits.Scene(id, lines, before.filter { it.isNotEmpty() } + m.body, m.guid, m.sender, m.at, group, !group || meant(m), strangers(x.people, if (group) null else id), labels(writer))
            if (shared == null) withTimeoutOrNull(1_000) { share().join() } else if (e.now() - sharedAt > 10 * 60_000L) share()
            var picks: List<Habits.Pick>
            while (true) {
                picks = thinking.withLock { habits.suggest(scene, shared) }
                // A phrase from other chats is shown only while three of them still hold it: deleted, hidden, blocked or changed since, it is forgotten.
                val far = picks.filter { it.uses.isNotEmpty() }; if (far.isEmpty()) break
                val there = e.tx { standing(far.flatMap { p -> p.uses.map { it.id } }.distinct().take(900)) }.associate { it.id to it.body }
                val gone = far.filter { p -> p.uses.filter { there[it.id] == it.text }.distinctBy { it.chat }.size < Habits.PEOPLE }; if (gone.isEmpty()) break
                thinking.withLock { shared?.let { all -> gone.forEach { all.drop(it) } } }
                sharedAt = 0
            }
            thinking.withLock { habits.offered(m.guid, picks) }
            picks.map { it.text }
        }
    }

    /** In a group: whether a message answers this person or names them. */
    private fun meant(m: Message): Boolean {
        val me = graph.engine.me.value?.id ?: return false
        return runCatching { m.reply.isNotEmpty() && json.decodeFromString(Quote.serializer(), m.reply).who == me || m.extra.isNotEmpty() && json.decodeFromString(Extra.serializer(), m.extra).mentions.any { it.who == me } }.getOrDefault(false)
    }

    /** The language somebody speaks in voice messages: as chosen once for them, or else as they write. */
    suspend fun tongue(f: FileRow): String {
        val m = graph.engine.tx { message(f.message) } ?: return "en"
        val who = if (m.mine) "me" else m.sender
        val s = graph.engine.settings.value
        return s.tongues[who] ?: Simple.speech(graph.engine.tx { latest(m.chat, 60).map { it.message }.filter { it.mine == m.mine && it.sender == m.sender && it.kind == MessageKind.TEXT && !it.deleted }.map { it.body } }, s.aiLanguage)
    }

    /** Writes down a voice message, on this phone. Null when nothing was understood. A [language] given here is kept for this person. */
    suspend fun transcribe(f: FileRow, language: String? = null): String? {
        if (language != null) graph.engine.tx { message(f.message) }?.let { m -> graph.engine.save { it.copy(tongues = it.tongues + ((if (m.mine) "me" else m.sender) to language)) } }
        val tongue = language ?: tongue(f)
        if (ears.can) return ears.write(graph.engine.media.open(f), if (tongue == "ta") "ta-IN" else "en-IN")
        // Below Android 13: the model hears it, if it is one that can. One that is not in use is opened for this and closed again.
        wake()
        val m = models.here().firstOrNull { it.hears } ?: return null
        val b = brain?.takeIf { it.name == m.name }
        val wav = ears.wav(graph.engine.media.open(f))
        val ear = b ?: open(m, models.file(m))
        return try { ear.hear(wav, if (tongue == "ta") "ta" else "en")?.last()?.trim()?.takeIf { it.isNotEmpty() } } finally { if (b == null) ear.close() }
    }

    companion object {
        /** The ids of all of Android's own models begin so. */ const val PHONE = "phone"
        /** So many of a chat's newest messages are looked at, however long it is. */ private const val REMEMBERED = 1_000
        private val NAME = Regex("[\\p{L}\\p{M}]+")
        private val QUOTED = Regex("\"id\":\"([^\"]+)\"")
        private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    }
}

/** Said instead of an answer in a language the model writes badly. */
fun cannot(model: String, language: String) =
    if (language == "ta") "$model does not write Tamil well enough, so it does not try. Gemma 4 E2B does: choose it in the assistant's settings, or choose English above."
    else "$model does not write Tanglish well enough, so it does not try. Gemma 4 E4B does better: choose it in the assistant's settings if your phone has the memory, or choose another language above."

/** The reason given by a model that thought on and on without an answer. */
const val LOST = "lost"

const val NOTHING_WRITTEN = "There is no written message in this chat to read."
