package app.relay.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.BroughtPack
import app.relay.core.StickerFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was found last, looked at before it is kept. It lies here and not in the page, so that the lock does not take it away. */
internal object Brought { var now by mutableStateOf<BroughtPack?>(null); var from by mutableStateOf(0) }

/** What was left out, and why, in one or two sentences; empty when all of it can be used. */
internal fun leftOut(p: BroughtPack): String = listOfNotNull(
    p.broken.takeIf { it > 0 }?.let { "${plural(it, "file")} could not be read." },
    p.heavy.takeIf { it > 0 }?.let { "${plural(it, "file")} ${if (it == 1) "is" else "are"} too large for a sticker." },
    p.strange.takeIf { it > 0 }?.let { "${plural(it, "sticker")} of a kind that this app cannot show ${if (it == 1) "was" else "were"} left out." },
    p.more.takeIf { it > 0 }?.let { "A pack holds ${StickerFile.MOST}; ${plural(it, "more was", "more were")} left out." },
).joinToString(" ")

/** Stickers from elsewhere: a sticker file, pictures, or a folder. First they are shown, then they are kept. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BringPage(id: Int) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val lock = a.graph.lock
    var busy by remember { mutableStateOf(false) }
    val found = Brought.now
    fun read(block: suspend () -> BroughtPack) {
        if (busy) return
        busy = true
        a.run {
            try {
                val p = block()
                if (p.stickers.isEmpty()) say(listOf("No sticker was found there.", leftOut(p)).filter { it.isNotEmpty() }.joinToString(" ")) else Brought.now = p
            } catch (x: StickerFile.Unreadable) { say(if (x.why == "large") "This file is too large for a pack of stickers." else "This is no sticker file, or it is damaged.") }
            catch (x: CancellationException) { throw x } catch (_: SecurityException) { say("The other app does not let this file be read. Save it on this phone first, then open it here.") }
            finally { busy = false }
        }
    }
    fun take(all: List<Uri>) = read { val packs = all.filter { BringIn.isPack(runCatching { withContext(Dispatchers.IO) { Attach.look(c, it).name } }.getOrDefault("")) }; if (packs.isNotEmpty()) BringIn.file(c, packs.first()) else BringIn.pictures(c, all) }
    LaunchedEffect(id) { if (id != 0 && Brought.from != id) { Brought.now = null; Outside[id]?.let { Brought.from = id; take(it.files) } ?: a.say("The app was closed meanwhile. Share it again from the other app.") } else if (id == 0 && Brought.from != 0) { Brought.from = 0; Brought.now = null } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { lock.returned(it != null); if (it != null) read { BringIn.file(c, it) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { lock.returned(it != null); if (it != null) read { BringIn.folder(c, it) } }
    val pictures = rememberGallery(20) { all -> read { BringIn.pictures(c, all) } }
    fun leave() { Brought.now = null; nav.back() }
    fun keep(p: BroughtPack) {
        if (busy) return
        busy = true
        a.run {
            try {
                val all = p.stickers.mapNotNull { BringIn.ready(it) }
                val k = engine.stickers.bring(p.title, p.author, all)
                Brought.now = null
                say(listOfNotNull(
                    if (k.kept > 0) "${plural(k.kept, "sticker")} ${if (k.kept == 1) "lies" else "lie"} beside the emoji now." else "Nothing new was kept.",
                    k.twice.takeIf { it > 0 }?.let { "$it ${if (it == 1) "was" else "were"} there already." }, k.left.takeIf { it > 0 }?.let { "$it found no room: the shelf holds ${app.relay.core.Stickers.MOST}." },
                    (p.stickers.size - all.size).takeIf { it > 0 }?.let { "$it could not be shown." }).joinToString(" "))
                nav.done(Page.Bring(id))
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Bring in stickers", { leave() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).oneColumn().padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            if (busy) Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(); Say(if (found == null) "Reading…" else "Keeping them…", Type.body) }
            if (found != null) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Say(found.title.ifEmpty { plural(found.stickers.size, "sticker") }, Type.headline, lines = 2)
                    val by = listOf(found.author, if (found.title.isEmpty()) "" else plural(found.stickers.size, "sticker")).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (by.isNotEmpty()) Say(by, Type.body, color = Ui.c.text2, lines = 2)
                    leftOut(found).takeIf { it.isNotEmpty() }?.let { Say(it, Type.bodySmall, Modifier.padding(top = 6.dp), Ui.c.text2) }
                }
                Box(Modifier.fillMaxWidth().cloth(linen()).padding(12.dp)) { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    found.stickers.take(24).forEachIndexed { i, x ->
                        val b by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, x) { value = withContext(Dispatchers.Default) { runCatching { decode({ x.bytes.inputStream() }, 160)?.asImageBitmap() }.getOrNull() } }
                        Box(Modifier.size(72.dp).semantics { contentDescription = "Sticker ${i + 1}" }) { b?.let { Image(it, null, Modifier.fillMaxSize()) } }
                    }
                } }
                if (found.stickers.size > 24) Say("and ${found.stickers.size - 24} more", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
                Button("Keep ${plural(found.stickers.size, "sticker")}", Modifier.fillMaxWidth().padding(horizontal = 20.dp), busy = busy) { keep(found) }
                Button("Not these", Modifier.fillMaxWidth().padding(horizontal = 20.dp), Btn.TEXT, enabled = !busy) { Brought.now = null; if (id != 0) leave() }
            } else if (!busy) {
                Say("Stickers you have already can come along. Nothing is read before you choose it, and nothing leaves this phone.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
                Card {
                    Item("A sticker file", "One whose name ends in .wastickers. You can also share it to this app from a file manager.", R.drawable.ic_description) { lock.trip(); file.launch(arrayOf("*/*")) }; Line()
                    Item("Pictures", "Up to 20 from your gallery. They become small, with round corners.", R.drawable.ic_photo_library) { pictures.open() }; Line()
                    Item("A folder", "Android shows its folders and you choose one. Some messengers keep the stickers you received inside Android, media, in a folder whose name ends in Stickers.", R.drawable.ic_folder) {
                        lock.trip(); folder.launch(runCatching { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Android/media") }.getOrNull())
                    }
                }
                Section("Also possible")
                Card {
                    Item("From a chat", "Hold a sticker somebody sent you, then Keep this sticker.", R.drawable.ic_sticker); Line()
                    Item("From your keyboard", "A sticker chosen on your keyboard goes out as a sticker.", R.drawable.ic_keyboard); Line()
                    Item("From another app", "Share pictures or a sticker file to this app, then Keep as stickers.", R.drawable.ic_share)
                }
            }
        }
    }
}
