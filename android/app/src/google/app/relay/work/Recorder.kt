package app.relay.work

import android.app.Application
import app.relay.core.Paced
import app.relay.core.Walk
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.data.LocalField
import com.google.android.gms.fitness.request.LocalDataReadRequest
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The Recording API on mobile: the way Google has meant for step counters since Google Fit's own ended. */
fun googleRecorder(app: Application): StepRecorder? = GoogleRecorder(app)

private class GoogleRecorder(private val app: Application) : StepRecorder {
    private val steps = LocalDataType.TYPE_STEP_COUNT_DELTA
    private val client by lazy { FitnessLocal.getLocalRecordingClient(app) }
    private fun there() = runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(app, LocalRecordingClient.LOCAL_RECORDING_CLIENT_STEPS_MIN_VERSION_CODE) == ConnectionResult.SUCCESS }.getOrDefault(false)

    override suspend fun read(from: Long, to: Long): List<Paced>? {
        if (!there() || to <= from) return null
        // Said every time: it ends when Android takes the permission back, and once it is there this does nothing.
        val writes = try { client.subscribe(steps).done() } catch (_: SecurityException) { false } // taken back between the look at it and this
        if (!writes) return null
        val ask = LocalDataReadRequest.Builder().aggregate(steps).bucketByTime((Walk.QUARTER / 60_000).toInt(), TimeUnit.MINUTES).setTimeRange(from, to, TimeUnit.MILLISECONDS).build()
        val said = try { client.readData(ask).answer() } catch (_: SecurityException) { null } ?: return null
        return runCatching {
            said.buckets.flatMap { it.dataSets }.flatMap { it.dataPoints }.map { Paced(it.getStartTime(TimeUnit.MILLISECONDS), it.getEndTime(TimeUnit.MILLISECONDS), it.getValue(LocalField.FIELD_STEPS).asInt()) }
        }.getOrNull()
    }
    override suspend fun end() { if (there()) try { client.unsubscribe(steps).done() } catch (_: SecurityException) { } }
}

private suspend fun Task<*>.done(): Boolean = suspendCancellableCoroutine { c -> addOnCompleteListener { c.resume(it.isSuccessful) } }
private suspend fun <T> Task<T>.answer(): T? = suspendCancellableCoroutine { c -> addOnCompleteListener { c.resume(if (it.isSuccessful) it.result else null) } }
