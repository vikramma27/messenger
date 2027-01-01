package app.relay.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.relay.R

/** One thing that can be found from the settings. [title]: as it stands on its page; [also]: what people may call it. */
internal class SettingAt(val title: String, val where: String, val icon: Int, val page: Page, val also: String = "")

internal object SettingsIndex {
    /** What the games are called elsewhere. */
    private val GAMES_SAID = mapOf("ludo" to "ludo board dice", "words" to "word guess letters", "beads" to "connect", "pairs" to "memory", "boxes" to "squares", "vannam" to "cards", "carrom" to "board coins")
    private fun part(name: String, where: String, icon: Int, vararg all: Pair<String, String>) = all.map { (t, also) -> SettingAt(t, where, icon, Page.Settings(name), also) }
    val all: List<SettingAt> = part("privacy", "Privacy", R.drawable.ic_shield_person,
        "On another call" to "busy occupied hold", "Read receipts" to "seen blue ticks double", "Typing" to "writing live letters", "Hide from screenshots" to "screen capture recent apps", "Private keyboard" to "learn words incognito",
        "Maps" to "location place", "Link previews" to "website picture", "Blocked" to "block person ban", "Delete my account" to "remove leave erase close", "Lock after" to "app lock fingerprint face pin password", "People in a call can record it" to "recording") +
        part("chats", "Chats", R.drawable.ic_chat_bubble, "Status" to "online last seen stories", "Show voice messages as text" to "transcript write down read", "Suggested words" to "replies predictions learn", "Disappearing messages" to "timer vanish delete", "Enter sends" to "return key keyboard", "Swipe messages" to "reply gesture", "Suggest stickers" to "emoji", "Hints" to "games help") +
        part("notifications", "Notifications and sounds", R.drawable.ic_notifications, "Notifications" to "alert mute silent popup", "Reactions" to "emoji", "In groups only when I am named" to "mention mute", "On the lock screen" to "preview hide", "Sounds in an open chat" to "tone noise") +
        part("calls", "Calls", R.drawable.ic_call, "Hide my internet address" to "ip relay", "Calls on the lock screen" to "full screen incoming ring", "Ringtone" to "ring sound music", "Recording calls" to "record") +
        part("volume", "Volume", R.drawable.ic_volume_up, "Volume" to "loud quiet sound ring") +
        part("look", "Text size and look", R.drawable.ic_access, "Text size in this app" to "font letters big small", "Wallpaper" to "background picture theme", "Colours" to "dark night black theme light", "Less movement" to "animation motion", "Feel taps" to "vibration haptic") +
        part("storage", "Storage and data", R.drawable.ic_storage, "On Wi-Fi" to "automatic download media", "On mobile data" to "automatic download media", "Always send in HD" to "quality photo video", "Save to the phone's gallery" to "photos album") +
        part("assistant", "Assistant", R.drawable.ic_assist, "Assistant" to "ai help words suggestions replies") +
        part("delivery", "Connection", R.drawable.ic_sync, "Stay connected" to "late messages battery", "Without Google" to "push", "Battery saving" to "late messages sleep", "Test the connection" to "speed slow internet") +
        part("update", "New versions", R.drawable.ic_download, "New versions" to "update upgrade install apk") +
        part("about", "About", R.drawable.ic_info, "What is new" to "features changes", "Encryption" to "safe secure keys", "Open-source parts" to "licence", "What went wrong" to "error log bug report") +
        listOf(
            SettingAt("Your profile", "Your name, picture and words", R.drawable.ic_person, Page.Profile, "photo avatar name handle about"),
            SettingAt("Backup and recovery", "", R.drawable.ic_backup, Page.Backup, "restore new phone drive lost key copy"),
            SettingAt("Devices", "", R.drawable.ic_devices, Page.Devices, "tablet second phone link"),
            SettingAt("Silent SOS", "", R.drawable.ic_error, Page.Sos(), "emergency help danger safety"),
            SettingAt("Scheduled messages", "", R.drawable.ic_later, Page.Waiting(null), "later send time"),
            SettingAt("Reminders", "", R.drawable.ic_alarm, Page.Reminders, "remember alarm"),
            SettingAt("Starred messages", "", R.drawable.ic_star, Page.Starred, "saved favourite bookmark"),
            SettingAt("Lists", "", R.drawable.ic_checklist, Page.Lists, "todo shopping bucket tasks"),
            SettingAt("Stickers", "", R.drawable.ic_sticker, Page.Packs(), "emoji pack"),
            SettingAt("Your walk", "", R.drawable.ic_steps, Page.Walk, "steps walking health calories"),
            SettingAt("Recorded calls", "", R.drawable.ic_record, Page.Recordings(), "recording"),
            SettingAt("Atlas of history", "Worlds", R.drawable.ic_map, Page.Atlas(), "map globe earth time past world country king"),
            SettingAt("Gravity", "Worlds", R.drawable.ic_blur_on, Page.Gravity(), "planets sun space stars solar"),
            SettingAt("Small garden", "Worlds", R.drawable.ic_mood, Page.Garden(), "plant tree flowers zen calm"),
            SettingAt("Shapes of sound", "Worlds", R.drawable.ic_music_note, Page.Shapes(), "music visual song")
        ) + app.relay.games.gameKinds.map { SettingAt(gameName(it), "Games", R.drawable.ic_game, Page.NewGame(it), app.relay.games.inShort(it) + " " + (GAMES_SAID[it] ?: "") + " play") }
    /** Nothing tells that there is a hidden vault. */
    private val vault = SettingAt("Vault", "", R.drawable.ic_key, Page.Vault, "private hidden safe pin photos documents")

    /** For the search above the chats, where people look for people: only from three letters on, and only what is called so. */
    fun among(said: String, hidden: Boolean): List<SettingAt> = if (said.trim().length < 3) emptyList() else find(said, hidden).take(3)

    fun find(said: String, hidden: Boolean): List<SettingAt> {
        val q = said.trim().lowercase().split(' ').filter { it.isNotEmpty() }; if (q.isEmpty()) return emptyList()
        return (if (hidden) all else all + vault).filter { x -> val w = "${x.title} ${x.where} ${x.also}".lowercase().split(' ', '-', ','); q.all { p -> w.any { it.startsWith(p) } } }
            .sortedBy { x -> if (x.title.lowercase().split(' ').any { it.startsWith(q[0]) }) 0 else 1 }
    }
}

/** The field above the settings. While something is written, what was found stands in place of the pages. */
@Composable
internal fun SettingsSearch(q: String, hidden: Boolean, onChange: (String) -> Unit) {
    val nav = LocalNav.current; val found = remember(q, hidden) { SettingsIndex.find(q, hidden) }
    Column(Modifier.padding(horizontal = 16.dp)) { Field(q, { onChange(it.take(40)) }, "Search the settings", hint = "For example: lock, ringtone, atlas", start = { Glyph(R.drawable.ic_search, tint = Ui.c.text2) }, end = { if (q.isNotEmpty()) IconBtn(R.drawable.ic_close, "Clear the search") { onChange("") } }) }
    if (q.isBlank()) return
    if (found.isEmpty()) Say("Nothing in the settings is called so. Try another word.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
    else Card { found.forEachIndexed { i, x -> if (i > 0) Line(); Item(x.title, x.where.ifEmpty { null }, x.icon) { nav.go(x.page) } } }
}
