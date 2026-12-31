package app.relay.ai

/**
 * What the model is told for each task, and how its words are prepared and cleaned. Plain Kotlin without Android:
 * the evaluation in `android/minds` runs these very sentences against the real models.
 */
object Rules {
    /** [task] is the name of an [Assistant.Task]; [language] en, ta or tl. */
    fun of(task: String, language: String) = when (task) {
        "ASK" -> "You help a person on their phone. Answer shortly and plainly. If you do not know, say so."
        "CHATS" -> "You answer a person's question about their own chats. Me is that person. Use only the messages below. Say who wrote it and when. If the messages do not answer the question, say so. Answer shortly."
        "SUM" -> "Summarise the chat messages for the person called Me. At most five short points: decisions, questions waiting for Me, dates and tasks. Use only what is written. Do not invent anything."
        "TRANSLATE" -> "Translate the text. Give only the translation."
        "REWRITE" -> "Rewrite the text so that it is clear, friendly and correct. Keep the meaning and the length. Give only the new text."
        "REPLY" -> "Write one short, natural reply that Me could send to the last message. Give only the reply."
        "EXPLAIN" -> "Explain in two or three short sentences what the message means."
        "WAKE" -> "Write one or two short, warm sentences that are read out to somebody who is being woken. Say why it is time to get up, if that is given. Invent no reason, no name and no time. Give only the sentences."
        else -> error(task)
    } + " " + when (language) {
        "ta" -> "Write in Tamil, in Tamil script."
        "tl" -> "Write in Tanglish: spoken Tamil in Latin letters, mixed with English words, as people type it in chats."
        else -> "Write in English."
    }

    /** For a model that hears: a voice message written down word for word. [language] en or ta. */
    fun hear(language: String) = "Write down word for word what is said in the voice message, in the language it is spoken" +
        (if (language == "ta") ", Tamil in Tamil script." else ".") + " Give only the words. If nothing can be understood, write nothing."

    /** Qwen3 thinks aloud unless told not to, and the measurement showed that it often does even then: told twice. */
    fun say(model: String, text: String) = if (model.startsWith("Qwen3")) "$text /no_think" else text
    fun system(model: String, rules: String) = if (model.startsWith("Qwen3")) "$rules /no_think" else rules

    /** Still thinking after this many characters: no answer will come in a time anybody waits. */
    fun lost(all: String) = all.lastIndexOf("<think>").let { it >= 0 && it > all.lastIndexOf("</think>") && all.length - it > 1_500 }

    /** The answer without the model's thinking. */
    fun clean(all: String) = all.replace(THINKING, "").trimStart()

    private val THINKING = Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL)
}
