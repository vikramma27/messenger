package app.relay.ui

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The folder of this app among the person's downloads. It needs no permission from Android 10 on, and no window of Android at all. */
internal object Downloads {
    val there get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** A new empty file; if the name is taken, Android puts a number behind it. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun make(c: Context, name: String, mime: String): Uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/${c.getString(R.string.app_name)}")
    }) ?: throw IOException("no place")
}

/** A file that did not become whole is removed again, wherever it was begun. */
internal fun unmake(c: Context, u: Uri) {
    runCatching { when { u.scheme == "file" -> File(u.path!!).delete(); u.authority == MediaStore.AUTHORITY -> c.contentResolver.delete(u, null, null); else -> DocumentsContract.deleteDocument(c.contentResolver, u) } }
}

internal const val NO_PLACE = "This phone has no app to choose a place for files."

/** Asks where a copy is to go. Another place than the downloads is shown by Android, because only Android can hand over a folder of another app. */
@Composable
internal fun WhereTo(onClose: () -> Unit, onOther: () -> Unit, onDownloads: () -> Unit) {
    val brand = LocalContext.current.getString(R.string.app_name)
    Sheet(onClose) {
        Say("Where should it be saved?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Item("In Downloads", "On this phone, in the folder $brand.", R.drawable.ic_download) { onClose(); onDownloads() }
        Item("Another place", "A folder or an app you choose. Android shows its own window for that.", R.drawable.ic_folder) { onClose(); onOther() }
    }
}

/**
 * One new file at a place of the person's choice. [onPlace] gets its address, and whether it lies in the downloads. [trip]: the lock does not
 * come between while Android's window is open; [away] and [back] frame that time. [asked]: the name of the file while the question stands.
 */
@Composable
internal fun rememberPlace(mime: String = "application/octet-stream", trip: Boolean = true, away: () -> Unit = {}, back: () -> Unit = {}, asked: MutableState<String?> = rememberSaveable { mutableStateOf(null) }, onPlace: (Uri, Boolean) -> Unit): (String) -> Unit {
    val a = LocalActs.current
    val c = LocalContext.current
    val other = rememberLauncherForActivityResult(CreateDocument(mime)) { u -> back(); if (trip) a.graph.lock.returned(u != null); if (u != null) onPlace(u, false) }
    fun elsewhere(name: String) {
        away(); if (trip) a.graph.lock.trip()
        try { other.launch(name) } catch (_: ActivityNotFoundException) { back(); if (trip) a.graph.lock.stayed(); a.say(NO_PLACE) }
    }
    asked.value?.let { name ->
        WhereTo({ asked.value = null }, { elsewhere(name) }) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) a.run { onPlace(withContext(Dispatchers.IO) { Downloads.make(c, name, mime) }, true) } }
    }
    return { if (Downloads.there) asked.value = it else elsewhere(it) }
}

/** "Saved", and where it lies if it was not the person who chose the folder. */
internal fun placed(text: String, downloads: Boolean) = if (downloads) "$text in Downloads" else text
