package app.relay.core

import kotlinx.serialization.Serializable

/** Everything a person can choose. Defaults are the private choice wherever the two differ, except what notifications show: as people know it from other messengers. */
@Serializable
data class Settings(
    // privacy
    val readReceipts: Boolean = true,
    val typing: Boolean = true,
    val presence: Boolean = true, // the contacts see online and last seen; off: nobody does, except whom [presenceOf] names
    val presenceOf: Map<String, Boolean> = emptyMap(), // single persons for whom something else holds: true they see it, false they do not
    val inCall: Boolean = false, // contacts see "On another call"; only with [presence], and only after the person said yes
    val linkPreviews: Boolean = false, // fetching a page shows its owner this phone's address
    val maps: Boolean = true, // map pictures come from OpenStreetMap, only on pages with a map
    val relayCalls: Boolean = false, // hides the phone's address from the other person
    val hideScreen: Boolean = false,
    val privateKeyboard: Boolean = true,
    val timer: Int = 0, // disappearing messages in new chats, seconds
    // lock
    val lock: Boolean = false,
    val lockAfter: Int = 60, // seconds in the background
    // notifications
    val notify: Boolean = true,
    val preview: Int = Preview.ALL, // a locked chat shows nothing whatever this says, and the lock screen follows the phone's own setting
    val groupMentionsOnly: Boolean = false,
    val reactionsNotify: Boolean = true,
    val messageTone: String = "loom", // a voice of the app, "phone", "silent", or the address of a sound on this phone
    val groupTone: String = "loom",
    val ringTone: String = "loom",
    val messageRound: Int = 0, // goes up with every new sound: Android wants a new channel for it
    val groupRound: Int = 0,
    // how loud: 0 to 100, a part of the phone's own volume
    val messageLoud: Int = 100, // every notification
    val ringLoud: Int = 100,
    val voiceLoud: Int = 100, // the others in a call
    val effectLoud: Int = 100, // small sounds in chats and games
    val loudRound: Int = 0, // goes up with every new loudness of notifications: Android wants new channels for it
    val stayConnected: Boolean = true, // the app's own line, when Google does not wake this phone
    val withoutGoogle: Boolean = false, // the person does not want Google's wake-up signal: the own line, with its quiet notification
    val sounds: Boolean = false, // in an open chat
    val missedLocked: Boolean = false, // a call came while the phone was not allowed to show it
    val wakeBySpeech: Boolean = false, // a wake-up may be answered by speaking: the microphone listens for a moment after "I am coming"
    val wakeTongue: String = "", // the language of that answer, "ta" or "en"; empty: the one of the phone
    val wakeSpeaks: Boolean = true, // in the morning the phone says who wakes, the words for it, and what it understood
    val lockShown: Boolean = false, // Android allowed calls over the locked screen once: if it says no later, somebody or something took it away
    val lockClosed: Boolean = false, // the note about it was closed: quiet until it was allowed once more
    val callSaver: Int = 0, // calls use less data: 0 never, 1 on mobile data, 2 always
    val callWifi: Boolean = false, // video in calls only on Wi-Fi
    val callTongue: String = "", // the language of captions in calls, "ta" or "en"; empty: the one of the phone
    val groupRing: Int = 0, // who rings this phone in groups: 0 everybody in the group, 1 only contacts
    // recording calls, on this phone only
    val recordVoice: Int = Recorded.NEVER,
    val recordVideo: Int = Recorded.NEVER,
    val recordVoiceOf: Map<String, Boolean> = emptyMap(), // by chat: true always, false never, not there: as above
    val recordVideoOf: Map<String, Boolean> = emptyMap(),
    val recordTold: Boolean = false, // the card about the law was read
    val recordKeep: Int = 0, // days; 0 for ever. Those with a star always stay
    val recordFolder: String = "", // on a new installation: the folder of the old recordings, as Android gave it
    // look
    val theme: Int = Theme.SYSTEM,
    val textScale: Float = 1f,
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
    val enterSends: Boolean = false,
    val swipeReply: Boolean = true,
    val showStatus: Boolean = true,
    val lessNoise: Boolean = false, // voice messages go through the phone's own filter while they are recorded
    val transcripts: Boolean = false, // show the text of voice messages at once
    val vaultHidden: Boolean = false, // the vault also opens from the app's name
    val stickerHints: Boolean = true, // a short word such as "ok" in the field: a row of fitting stickers above it
    val gameHints: Boolean = false, // helpers in games, for this person on this phone only
    val shadesKnown: Boolean = false, // the three pictures of a first game of Shades were seen, or put away
    // media
    val autoWifi: Set<Int> = setOf(FileKind.IMAGE, FileKind.VOICE, FileKind.STICKER, FileKind.VIDEO, FileKind.AUDIO, FileKind.FILE),
    val autoMobile: Set<Int> = setOf(FileKind.IMAGE, FileKind.VOICE, FileKind.STICKER),
    val bestQuality: Boolean = false,
    val saveMedia: Long = 0, // what arrives after this time is also laid into the phone's gallery; 0: nothing
    val saveChats: Map<String, Long> = emptyMap(), // the same as chosen for one chat; 0: nothing of it
    // assistant on the phone
    val ai: Boolean = false,
    val aiEngine: String = "", // empty: the best one available
    val aiReplies: Boolean = true,
    val askedBefore: Boolean = true, // while a question is written: that much the same was asked in this chat already
    val aiLanguage: String = "en",
    val aiLock: Boolean = false, // what was talked about opens only with the finger, the face or the code
    val aiLockAsked: Boolean = false, // the card that offers it was answered
    // new versions of the app, from its own releases
    val updateCheck: Boolean = true,
    val updateLoad: Boolean = true,
    val updateMobile: Boolean = false, // also over mobile data
    val updateInstall: Boolean = true, // while nobody uses the app; Android must have allowed it once
    val updateSeen: Long = 0, // the version whose card in the list of chats was put away
    // backup
    val backupFolder: String = "",
    val backupMedia: Boolean = true,
    val backupLast: Long = 0,
    val backupError: String = "",
    val backupNoted: Boolean = false,
    // the copy in the person's own cloud, see Attic
    val attic: Boolean = false,
    val atticMedia: Boolean = true,
    val atticMobile: Boolean = false, // also over mobile data
    val atticLast: Long = 0,
    val atticMail: String = "", // whose cloud it is, as the person sees it at Google
    val atticPlace: String = "", // where the copy lies: empty for Google Drive, or what the person calls the place. How to get in there is no setting: see work/Ways.kt
    val atticError: String = "",
    val atticKeep: Int = Keep.ALL, // which photos and files lie there
    val atticFull: Boolean = false, // the person was told that the cloud is nearly full
    val atticBeside: Boolean = false, // the chats go to the person's Google Drive, too, while the copy lies at another place
    val atticBesideAsked: Boolean = false, // the person has said whether they want that
    val atticBesideLast: Long = 0,
    val atticBesideError: String = "",
    val atticBefore: String = "", // on a new phone: the place where the copy lay, when the chats came back from another one
    val atticSeen: Long = 0, // when the person last signed in at a place that closes accounts nobody signs in to
    val atticNudged: Long = 0, // when they were last reminded of that
    val atticComing: Long = 0, // when the person went to open an account at Blomp; 0: none is on its way
    val atticComingSeen: Boolean = false, // the list of chats has said that it is nearly done
    val atticOffered: Boolean = false, // whoever has a copy in Google Drive was told of the larger place
    // room on this phone, see Space
    val clearAfter: Int = 0, // days after which videos and files leave this phone, once they lie whole in the person's own cloud; 0: never
    val clearPhotos: Boolean = false, // photos, too
    val tongues: Map<String, String> = emptyMap(), // the language somebody speaks in voice messages, by contact; "me" is this person
    /** When the person was last told that backups do not run; see `Backups.warn` in the app. */
    val backupWarned: Long = 0,
    // first steps
    val introDone: Boolean = false,
    val newsSeen: String = "", // the version whose news this person was shown
)

/**
 * Who sees when this person is online and was last here: the contacts, or nobody, and for single persons something else. The phone says it
 * itself, and names to the service who may know: whoever may not is told by neither. It counts both ways: from whom one hides it, one does not see theirs.
 */
fun Settings.shows(who: String, friend: Boolean): Boolean = presenceOf[who] ?: (presence && friend)
/** Whether anybody at all may see it. */
val Settings.showsAny: Boolean get() = presence || presenceOf.any { it.value }
internal fun Settings.sameSight(o: Settings) = presence == o.presence && presenceOf == o.presenceOf

/** Which calls are recorded by themselves. */
object Recorded { const val NEVER = 0; const val EVERY = 1; const val CHOSEN = 2 }
/** Which photos and files go into the person's own cloud. */
object Keep { const val ALL = 0; const val MINE = 1 }
object Preview { const val ALL = 0; const val NAME = 1; const val NOTHING = 2 }
object Theme { const val SYSTEM = 0; const val LIGHT = 1; const val DARK = 2; const val BLACK = 3 }
