package app.relay.work

import android.app.Application
import app.relay.BuildConfig
import app.relay.graph
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Google's wake-up signal, set up in code from the values the build took out of google-services.json: no Google build
 * plugin, no analytics, no advertising id. Without those values (a build without the owner's Firebase project) it is never ready.
 */
fun googlePush(app: Application): Pusher = GooglePush(app)

private class GooglePush(private val app: Application) : Pusher {
    private val options: FirebaseOptions? = if (listOf(BuildConfig.FCM_APP, BuildConfig.FCM_PROJECT, BuildConfig.FCM_KEY, BuildConfig.FCM_SENDER).any { it.isEmpty() }) null else
        FirebaseOptions.Builder().setApplicationId(BuildConfig.FCM_APP).setProjectId(BuildConfig.FCM_PROJECT)
            .setApiKey(BuildConfig.FCM_KEY).setGcmSenderId(BuildConfig.FCM_SENDER).build()

    override val ready: Boolean by lazy {
        options != null && runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS }.getOrDefault(false)
    }

    private fun messaging(): FirebaseMessaging {
        synchronized(this) { if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app, options!!) }
        return FirebaseMessaging.getInstance()
    }

    override suspend fun address(): String? = if (!ready) null else withTimeoutOrNull(30_000) { runCatching { messaging().token.await() }.getOrNull() }

    override suspend fun renew() { if (ready) withTimeoutOrNull(30_000) { runCatching { messaging().deleteToken().await() } } }
}

private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c -> addOnCompleteListener { t -> c.resume(if (t.isSuccessful) t.result else null) } }

/** Where Google's wake-up arrives. It says nothing; the app opens its own line and fetches. */
class WakeService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) = woken(applicationContext)
    /** Too many waited at Google while this phone was off, and it threw them away: something waits all the same. */
    override fun onDeletedMessages() = woken(applicationContext)
    override fun onNewToken(token: String) = applicationContext.graph.delivery.newAddress()
}
