package app.relay.ai

import android.app.ActivityManager
import android.content.Context
import app.relay.Graph
import app.relay.core.FileRow
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the person sees about the assistant. */
sealed interface Mind {
    data object Off : Mind
    data object Looking : Mind
    /** No model yet: only the simple helpers work. [phone] says that Android can fetch its own. */
    data class Simple(val phone: Boolean) : Mind
    data class Loading(val id: String, val share: Float) : Mind
    data class Ready(val name: String) : Mind
}

/**
 * The assistant. It runs on this phone and reads only what a tap hands to it. Nothing is sent
 * anywhere; the only connection it ever makes is the download of a model, when asked to.
 */
class Assistant(private val graph: Graph, private val phone: () -> PhoneBrain? = { runCatching { PhoneBrain() }.getOrNull() }) {
    val mind = MutableStateFlow<Mind>(Mind.Off)
    val failed = MutableStateFlow<Exception?>(null)
    val models by lazy { Models(graph.app) }
    /** The chat it was asked about, from the chat's own menu. */
    val scope = MutableStateFlow<Pair<String, String>?>(null)
    val ears by lazy { Ears(graph.app) }
    private var brain: Brain? = null
    private var own: PhoneBrain? = null
    private var load: Job? = null

    val memory: Int by lazy { ActivityManager.MemoryInfo().also { graph.app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem.let { ((it + 700_000_000) / 1_000_000_000).toInt() } }
    val canHear get() = ears.can

    fun about(chat: String, name: String) { scope.value = chat to name }

    /** Finds the best thing this phone has. Called when the assistant is on and its page or a chat needs it. */
    suspend fun wake() {
        val s = graph.engine.settings.value
        if (!s.ai) { sleep(); return }
        if (brain != null || mind.value is Mind.Loading) return
        mind.value = Mind.Looking
        val chosen = s.aiEngine
        val p = if (chosen.isEmpty() || chosen == PHONE) own ?: phone()?.also { own = it } else null
        val status = p?.status() ?: Own.NO
        val m = MODELS.filter { models.has(it) && (chosen.isEmpty() || chosen == it.id) }.maxByOrNull { it.size }
        brain = if (status == Own.YES) p else m?.let { FileBrain(graph.app, it, models.file(it)) }
        mind.value = brain?.let { Mind.Ready(it.name) } ?: Mind.Simple(status == Own.CAN)
    }

    fun sleep() { load?.cancel(); brain?.takeIf { it !== own }?.close(); brain = null; runCatching { own?.close() }; own = null; mind.value = Mind.Off }

    suspend fun choose(id: String) { graph.engine.save { it.copy(aiEngine = id) }; brain?.takeIf { it !== own }?.close(); brain = null; wake() }

    /** Loads a model from [MODELS], or the phone's own. */
    fun fetch(id: String) {
        if (load?.isActive == true) return
        failed.value = null
        mind.value = Mind.Loading(id, 0f)
        load = graph.scope.launch {
            try {
                if (id == PHONE) (own ?: phone().also { own = it })?.download()?.collect { }
                else { var last = 0f; models.fetch(MODELS.first { it.id == id }) { if (it - last > 0.004f || it == 1f) { last = it; mind.value = Mind.Loading(id, it) } } }
                graph.engine.save { it.copy(aiEngine = id) }
            } catch (x: CancellationException) { throw x } catch (x: Exception) { failed.value = x } finally { mind.value = Mind.Off; brain?.takeIf { it !== own }?.close(); brain = null; graph.scope.launch { load?.join(); wake() } }
        }
    }

    fun stopFetching() { load?.cancel() }
    suspend fun drop(m: Model) { brain?.takeIf { it !== own }?.close(); brain = null; withContext(Dispatchers.IO) { models.drop(m) }; if (graph.engine.settings.value.aiEngine == m.id) graph.engine.save { it.copy(aiEngine = "") }; wake() }

    // ---- asking

    enum class Task { ASK, SUM, TRANSLATE, REWRITE, REPLY, EXPLAIN }

    private fun rules(t: Task, language: String) = when (t) {
        Task.ASK -> "You help a person on their phone. Answer shortly and plainly. If you do not know, say so."
        Task.SUM -> "Summarise the chat messages for the person called Me. At most five short points: decisions, questions waiting for Me, dates and tasks. Use only what is written. Do not invent anything."
        Task.TRANSLATE -> "Translate the text. Give only the translation."
        Task.REWRITE -> "Rewrite the text so that it is clear, friendly and correct. Keep the meaning and the length. Give only the new text."
        Task.REPLY -> "Write one short, natural reply that Me could send to the last message. Give only the reply."
        Task.EXPLAIN -> "Explain in two or three short sentences what the message means."
    } + " " + when (language) { "ta" -> "Write in Tamil, in Tamil script."; "tl" -> "Write in Tanglish: spoken Tamil in Latin letters, mixed with English words, as people type it in chats."; else -> "Write in English." }

    /** Null when there is no model; the caller then says what is missing. */
    suspend fun ask(t: Task, text: String, language: String = graph.engine.settings.value.aiLanguage): Flow<String>? {
        wake()
        val b = brain ?: return null
        return b.ask(rules(t, language), text.takeLast(b.reach))
    }

    /** The end of a chat as plain lines, oldest first. */
    suspend fun lines(chat: String, most: Int = 50, unreadOnly: Boolean = false): List<Pair<String, String>> = graph.engine.tx {
        val n = if (unreadOnly) (chat(chat)?.unread ?: 0).coerceAtMost(most) else most
        if (n == 0) emptyList()
        else latest(chat, n).map { it.message }.filter { it.kind == MessageKind.TEXT && !it.deleted && it.body.isNotBlank() }.reversed().map { (if (it.mine) "Me" else contact(it.sender)?.shown ?: "Contact") to it.body.take(600) }
    }

    /** Points of a chat, by the model or, without one, by simple rules that only pick out sentences. */
    suspend fun summary(chat: String, unreadOnly: Boolean): Flow<String>? {
        val l = lines(chat, unreadOnly = unreadOnly)
        if (l.isEmpty()) return kotlinx.coroutines.flow.flowOf("There is nothing new to read here.")
        return ask(Task.SUM, l.joinToString("\n") { "${it.first}: ${it.second}" }) ?: kotlinx.coroutines.flow.flowOf(Simple.points(l))
    }

    private val known = object : LinkedHashMap<String, List<String>>(16, 0.75f, true) { override fun removeEldestEntry(x: MutableMap.MutableEntry<String, List<String>>) = size > 30 }

    /** Up to three short answers to the last message. */
    suspend fun replies(chat: String): List<String> {
        val s: Settings = graph.engine.settings.value
        if (!s.ai || !s.aiReplies) return emptyList()
        val last: Message = graph.engine.tx { latest(chat, 1).firstOrNull()?.message } ?: return emptyList()
        if (last.mine || last.kind != MessageKind.TEXT || last.body.isBlank()) return emptyList()
        known[last.guid]?.let { return it }
        val quick = Simple.replies(last.body)
        val l = lines(chat, 8)
        val made = withTimeoutOrNull(8_000) {
            ask(Task.REPLY, "Give three different short replies, one per line, no numbers.\n" + l.joinToString("\n") { "${it.first}: ${it.second}" }, Simple.language(last.body))?.last()?.lines()?.map { it.trim().trimStart('-', '*', '•', '1', '2', '3', '.', ')', ' ').trim('"') }?.filter { it.isNotBlank() && it.length <= 60 }?.distinct()?.take(3)
        }
        return (if (made.isNullOrEmpty()) quick else made).also { known[last.guid] = it }
    }

    /** Writes down a voice message, on this phone. Null when nothing was understood. */
    suspend fun transcribe(f: FileRow): String? = ears.write(graph.engine.media.open(f), if (graph.engine.settings.value.aiLanguage == "ta") "ta-IN" else "en-IN")

    companion object { const val PHONE = "phone" }
}
