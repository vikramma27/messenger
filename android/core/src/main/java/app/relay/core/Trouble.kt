package app.relay.core

import java.io.IOException

/** What kind of trouble an error is, so that a full phone is never called a bad network. */
enum class Trouble {
    FULL, UNREADABLE, PHONE, NETWORK;

    companion object {
        /**
         * The phone itself cannot keep anything at the moment: it is full, or its storage or the database does not answer. What came must
         * wait then. An error that belongs to one message (it breaks a rule of the database) is none of these, or that one would block all.
         */
        fun storage(x: Throwable): Boolean = of(x) == FULL || generateSequence(x) { it.cause }.take(8).any { c -> generateSequence<Class<*>>(c.javaClass) { it.superclass }.any { it.simpleName in DEAF } }
        private val DEAF = setOf("SQLiteDiskIOException", "SQLiteReadOnlyDatabaseException", "SQLiteCantOpenDatabaseException", "SQLiteDatabaseCorruptException", "SQLiteNotADatabaseException",
            "SQLiteAccessPermException", "SQLiteDatabaseLockedException", "SQLiteTableLockedException", "SQLiteOutOfMemoryException")

        /** Null: none of these, the error speaks for itself. */
        fun of(x: Throwable): Trouble? {
            val all = generateSequence(x) { it.cause }.take(8).toList()
            fun said(vararg words: String) = all.any { c -> words.any { w -> c.message?.contains(w, ignoreCase = true) == true } }
            fun named(vararg simple: String) = all.any { c -> generateSequence<Class<*>>(c.javaClass) { it.superclass }.any { it.simpleName in simple } }
            return when {
                x is Refused -> null
                named("SQLiteFullException") || said("ENOSPC", "No space left", "disk is full", "not enough space", "no_space", "EDQUOT") -> FULL
                all.any { it is java.io.FileNotFoundException } || said("EACCES", "ENOENT") -> UNREADABLE
                all.any { it is java.net.SocketException || it is java.net.UnknownHostException || it is java.io.InterruptedIOException || it is java.net.ProtocolException } -> NETWORK
                named("SQLiteException", "SQLException") || said("EROFS") -> PHONE // SQLCipher brings its own classes of the same names
                x is IOException -> NETWORK // what the network library throws has no kind of its own
                else -> null
            }
        }
    }
}

/** Why a photo, video or file did not load. Stored per file, so that the screen can say it and a tap tries again. */
object LoadTrouble {
    internal const val KEY = "fwhy/"
    const val FULL = "full"
    const val OFFLINE = "offline"
    const val GONE = "gone"
    const val DAMAGED = "damaged"
    const val PHONE = "phone"
    const val OTHER = "other"
    /** It lies in the person's own cloud, and they have to allow this app its folder there again. */
    const val CLOUD = "cloud"
    /** The same at the second place, where files go on when the first is full. */
    const val BEYOND = "beyond"

    fun of(x: Throwable) = if (x is ShelfTrouble) { if (x.why == ShelfTrouble.Why.ASK) { if (x.detail == Attic.BEYOND) BEYOND else CLOUD } else OTHER } else when (Trouble.of(x)) {
        Trouble.FULL -> FULL
        Trouble.NETWORK -> OFFLINE
        Trouble.PHONE, Trouble.UNREADABLE -> PHONE
        null -> OTHER
    }
}
