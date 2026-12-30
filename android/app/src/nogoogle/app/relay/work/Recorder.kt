package app.relay.work

import android.app.Application

/** A build without Google (-Pgoogle=false): the phone's own counter, alone. */
@Suppress("UNUSED_PARAMETER")
fun googleRecorder(app: Application): StepRecorder? = null
