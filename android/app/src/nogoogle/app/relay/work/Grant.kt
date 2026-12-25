package app.relay.work

import android.content.Context

/** A build without Google (-Pgoogle=false): the copy in the person's own cloud is not offered. */
@Suppress("UNUSED_PARAMETER")
fun googleGrant(c: Context): Grant = NoGrant
