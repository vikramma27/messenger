package app.relay.work

import app.relay.core.Secrets
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.json
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

/** How this phone gets into a cloud that is not Google's. [place]: what the person calls it. [word]: the password they typed. */
@Serializable
data class Way(val place: String, val address: String, val user: String, val word: String) {
    /** Never the name or the password: this can end up in a report about a fault. */
    override fun toString() = "way to $place"
    companion object {
        /** Known by [Blomp]: the address is always the same, [word] is the password of the account itself. */
        const val BLOMP = "Blomp"
        const val KOOFR = "Koofr"
        const val INFINI = "InfiniCLOUD"
        /** Any other address; the app says "your cloud". */
        const val OTHER = "cloud"
    }
}

/**
 * One small thing in a file, sealed with a key that never leaves the phone's security chip. The file lies where no backup of Android
 * reaches it.
 */
internal class Sealed<T : Any>(private val file: File, private val secrets: Secrets, private val form: KSerializer<T>) {
    private var read = false
    private var it: T? = null

    /** Null: none was kept, or this phone cannot open it any more. Then the person is asked again. */
    val now: T? @Synchronized get() {
        if (!read) { read = true; it = if (file.exists()) runCatching { json.decodeFromString(form, secrets.open(file.readBytes()).decodeToString()) }.getOrNull() else null }
        return it
    }

    @Synchronized fun keep(x: T) {
        val aside = File(file.path + ".new")
        aside.writeBytes(secrets.seal(json.encodeToString(form, x).encodeToByteArray()))
        if (!aside.renameTo(file)) { aside.delete(); throw IOException("cannot be kept") }
        it = x; read = true
    }

    @Synchronized fun forget() { file.delete(); it = null; read = true }
}

/** Keeps the [Way] this phone uses, [Sealed]. It is no setting of the app and in no backup of the app either: on a new phone the person types it once more. */
class Ways(file: File, secrets: Secrets) {
    private val kept = Sealed(file, secrets, Way.serializer())
    val now: Way? get() = kept.now
    fun keep(w: Way) = kept.keep(w)
    fun forget() = kept.forget()
}

/** Stands where the copy lies, on a phone that does not know (any more) how to get in there: every question says that the person is needed. */
internal class Shut(override val place: String) : Shelf {
    private fun no(): Nothing = throw ShelfTrouble(ShelfTrouble.Why.ASK, "no way", place)
    override suspend fun list(): List<Shelf.Item> = no()
    override suspend fun put(name: String, file: File, going: (Long) -> Unit): Shelf.Item = no()
    override suspend fun get(item: Shelf.Item, to: File, coming: (Long) -> Unit): Unit = no()
    override suspend fun drop(id: String): Unit = no()
    override suspend fun pin(id: String): Shelf.Item? = no()
    override suspend fun room(): Shelf.Room? = no()
}
