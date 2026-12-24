package app.relay.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.relay.core.Secrets
import app.relay.core.json
import kotlinx.serialization.KSerializer
import java.io.File

/** One sealed file per name, outside backups: what a person was doing on a page or a sheet. */
internal class Desk(c: Context, private val secrets: Secrets, name: String) {
    private val f = File(File(c.noBackupFilesDir, "send-page"), java.security.MessageDigest.getInstance("SHA-256").digest("page:$name".toByteArray()).take(12).joinToString("") { "%02x".format(it) })

    /** A full phone: the page itself still works, only this copy is missing. */
    fun put(bytes: ByteArray) {
        runCatching {
            f.parentFile!!.mkdirs()
            val next = File(f.parentFile, f.name + ".new")
            next.writeBytes(secrets.seal(bytes))
            if (!next.renameTo(f)) { f.delete(); next.renameTo(f) }
        }
    }

    fun get(): ByteArray? = runCatching { if (f.exists()) secrets.open(f.readBytes()) else null }.getOrNull()

    fun drop() { f.delete() }
}

/**
 * What a page or a sheet holds while a person works on it. It outlives the lock, turning the phone and Android ending the app,
 * and goes when the person leaves it or it is [done]. Kept on ON_STOP and when the lock or turning takes the page away.
 */
class Kept<T> internal constructor(private val desk: Desk, private val serializer: KSerializer<T>, start: T) {
    var value by mutableStateOf(start)
    private var finished = false

    /** Sent or thrown away: nothing of it stays. */
    fun done() { finished = true; desk.drop() }

    internal fun keep() { if (!finished) desk.put(json.encodeToString(serializer, value).encodeToByteArray()) }
    internal fun drop() = desk.drop()
}

/** [name] tells pages apart, for example "poll/<chat>". [start] is used when nothing was kept. */
@Composable
fun <T> rememberKept(name: String, serializer: KSerializer<T>, start: () -> T): Kept<T> {
    val c = LocalContext.current
    val a = LocalActs.current
    val host = LocalHost.current
    val k = remember(name) {
        val d = Desk(c, a.graph.secrets, name)
        Kept(d, serializer, d.get()?.let { runCatching { json.decodeFromString(serializer, it.decodeToString()) }.getOrNull() } ?: start())
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { k.keep() }
    DisposableEffect(k) {
        onDispose {
            // Taken away by the lock or by turning the phone: it comes back. Left by the person: it goes.
            if (a.graph.lock.shown.value || host?.isChangingConfigurations == true) k.keep() else k.drop()
        }
    }
    return k
}
