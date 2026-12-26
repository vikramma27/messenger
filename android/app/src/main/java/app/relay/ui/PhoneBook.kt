package app.relay.ui

import android.Manifest
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transform

// ---- the phone's own address book, to give one number of it to somebody. It is read while the list is open, and kept nowhere.

@Immutable
internal class BookPerson(val key: String, val name: String, val numbers: List<String>)

internal object PhoneBook {
    fun allowed(c: Context) = Access(c).has(Manifest.permission.READ_CONTACTS)

    fun watch(c: Context): Flow<List<BookPerson>> = callbackFlow {
        val eye = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { trySend(Unit) } }
        c.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, eye)
        awaitClose { c.contentResolver.unregisterContentObserver(eye) }
    }.onStart { emit(Unit) }.conflate().transform { emit(read(c)); delay(500) }.flowOn(Dispatchers.IO)

    /** Everybody with a number, in the order of the phone. The same number from two accounts stands there once. */
    fun read(c: Context): List<BookPerson> {
        val all = LinkedHashMap<String, Pair<String, LinkedHashMap<String, String>>>()
        try {
            val p = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            c.contentResolver.query(p, arrayOf(ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, ContactsContract.Contacts.SORT_KEY_PRIMARY)?.use { q ->
                while (q.moveToNext()) {
                    val number = q.getString(2)?.trim()?.take(40).orEmpty(); if (number.isEmpty()) continue
                    all.getOrPut(q.getString(0).orEmpty().ifEmpty { "new ${q.getString(1)}" }) { q.getString(1).orEmpty().ifBlank { number }.take(80) to LinkedHashMap() }.second.putIfAbsent(plain(number), number)
                }
            }
        } catch (_: Exception) { } // the right was taken away meanwhile
        return all.map { (key, x) -> BookPerson(key, x.first, x.second.values.toList()) }
    }
    /** Only what is dialled: "+91 80 1234" and "+9180-1234" are the same. */
    fun plain(number: String) = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.ifEmpty { number }

    fun find(all: List<BookPerson>, words: String): List<BookPerson> {
        val w = words.trim(); if (w.isEmpty()) return all
        val digits = w.filter(Char::isDigit).takeIf { d -> d.length > 1 && w.none(Char::isLetter) }
        return all.filter { p -> p.name.contains(w, ignoreCase = true) || digits != null && p.numbers.any { n -> n.filter(Char::isDigit).contains(digits) } }
    }
}

/** What the page of the address book asks for: [open] is our own list, [other] Android's window. */
@Composable
internal fun rememberBook(onOpen: () -> Unit, other: () -> Unit): () -> Unit {
    val c = LocalContext.current
    val lock = LocalActs.current.graph.lock
    var asks by rememberSaveable { mutableStateOf(false) }
    val right = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { lock.returned(true); if (PhoneBook.allowed(c)) onOpen() else { Ways.refuse(c, Ways.PEOPLE, true); other() } }
    if (asks) AskSight(Bare.MEET, "Show your address book here?", "Then you choose in this app. Names and numbers are read only while the list is open. They are not kept, not compared with anybody and not sent: only the one you choose goes, when you tap Send. Android asks you next.",
        "Show my address book", { asks = false }, { asks = false; Ways.refuse(c, Ways.PEOPLE, true); other() }) { asks = false; lock.trip(); right.launch(Manifest.permission.READ_CONTACTS) }
    return { if (Ways.refused(c, Ways.PEOPLE)) other() else if (PhoneBook.allowed(c)) onOpen() else asks = true }
}

@Composable
internal fun BookList(modifier: Modifier, onPicked: (String, String) -> Unit) {
    val c = LocalContext.current
    val all by produceState<List<BookPerson>?>(null) { PhoneBook.watch(c).collect { value = it } }
    var words by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") } // whose numbers are shown, where there are several
    val people = all ?: return Skeleton()
    val shown = remember(people, words) { PhoneBook.find(people, words) }
    if (people.isEmpty()) return Empty("Nobody here yet", "People with a phone number in your phone's address book appear here.", modifier, scene = Bare.MEET)
    Column(modifier) {
        Field(words, { words = it.take(80) }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Name or number", start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) })
        if (shown.isEmpty()) Say("Nobody is called that.", Type.body, Modifier.padding(24.dp), Ui.c.text2)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(shown, { it.key }) { p -> Column(Modifier.fillMaxWidth()) {
                val several = p.numbers.size > 1; val wide = several && open == p.key
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (several) (if (wide) "Hide the numbers" else "Show the numbers") else "Choose") { if (several) open = if (wide) "" else p.key else onPicked(p.name, p.numbers[0]) }.padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Avatar(p.key, p.name, null, 44.dp)
                    Column(Modifier.weight(1f)) { Say(p.name, Type.titleSmall, lines = 2); Say(if (several) "${p.numbers.size} numbers" else p.numbers[0], Type.bodySmall, color = Ui.c.text2, lines = 1) }
                }
                if (wide) p.numbers.forEach { n -> Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Choose") { onPicked(p.name, n) }.padding(start = 74.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_call, size = 18.dp, tint = Ui.c.text2); Say(n, Type.body, lines = 1) } }
            } }
        }
    }
}

/** Settings: choosing in the app itself, or in Android's windows. */
@Composable
internal fun OwnWindows() {
    val c = LocalContext.current; val acts = LocalActs.current
    val (access, version) = rememberAccess()
    var photos by remember(version) { mutableStateOf(!Ways.refused(c, Ways.PHOTOS) && Ways.sight(c) != PhotoSight.NONE) }
    var people by remember(version) { mutableStateOf(!Ways.refused(c, Ways.PEOPLE) && PhoneBook.allowed(c)) }
    fun told(ok: Boolean, what: String) { acts.graph.lock.returned(true); Ways.refuse(c, what, !ok); if (!ok) acts.say("Android does not allow it. You can change that in the app's settings.", "Open settings") { access.openDetails() } }
    val askPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { photos = Ways.sight(c) != PhotoSight.NONE; told(photos, Ways.PHOTOS) }
    val askPeople = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { people = PhoneBook.allowed(c); told(people, Ways.PEOPLE) }
    Card {
        Toggle("Photos in the app's own gallery", "Off: Android's window opens, and the app sees only what you pick there.", photos, icon = R.drawable.ic_photo_library) { on ->
            if (!on) { Ways.refuse(c, Ways.PHOTOS, true); photos = false } else if (Ways.sight(c) != PhotoSight.NONE) { Ways.refuse(c, Ways.PHOTOS, false); photos = true } else { acts.graph.lock.trip(); askPhotos.launch(Ways.photoRights) }
        }
        Line()
        Toggle("Address book in the app", "Read only while the list is open. Off: Android's window opens, and the app sees only the number you pick.", people, icon = R.drawable.ic_contact) { on ->
            if (!on) { Ways.refuse(c, Ways.PEOPLE, true); people = false } else if (PhoneBook.allowed(c)) { Ways.refuse(c, Ways.PEOPLE, false); people = true } else { acts.graph.lock.trip(); askPeople.launch(Manifest.permission.READ_CONTACTS) }
        }
    }
}
