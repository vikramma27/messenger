package app.relay.work

import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.IBinder

/** A build without Google (-Pgoogle=false): the app's own line, always. */
@Suppress("UNUSED_PARAMETER")
fun googlePush(app: Application): Pusher = NoPush

/** Named in the manifest for builds with Google; here nothing ever calls it. */
class WakeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
