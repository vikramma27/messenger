package app.relay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Ear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** The real sound part of WebRTC, asked the way its native half asks: a microphone that another app holds must not end the app. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MicrophoneTest {
    private val said = CopyOnWriteArrayList<Boolean>()
    private val ear = Ear({ said += it }, {})
    private val module = JavaAudioDeviceModule.builder(ApplicationProvider.getApplicationContext()).setAudioRecordErrorCallback(ear).setAudioRecordStateCallback(ear).createAudioDeviceModule().also { ear.module = it }
    private val input: Any = JavaAudioDeviceModule::class.java.getField("audioInput").get(module)!!

    private fun ask(name: String) = input.javaClass.getDeclaredMethod(name).apply { isAccessible = true }.invoke(input) as Boolean
    private fun mark(name: String) = input.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(input) as AtomicBoolean

    @Test fun aRefusedMicrophoneIsAskedForAgainAndRunsWhenItIsFree() {
        repeat(3) { assertFalse(ask("startRecording")) } // the second one used to throw "startRecording called twice", and the app was gone
        assertEquals(listOf(true, true, true), said)
        module.setAudioRecordEnabled(false) // from here on it starts, without a real microphone
        assertTrue(input.javaClass.getMethod("initRecordingIfNeeded").apply { isAccessible = true }.invoke(input) as Boolean)
        assertTrue(ask("startRecording"))
        val end = System.currentTimeMillis() + 10_000
        while (said.last() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue(ask("stopRecording"))
        assertFalse("it is said that the microphone runs", said.last())
    }

    @Test fun aMicrophoneThatCannotBeOpenedIsOpenedAnewNextTime() {
        mark("nativeCalledInitRecording").set(true) // what the native half leaves behind
        ear.onWebRtcAudioRecordInitError("no input")
        assertFalse(mark("nativeCalledInitRecording").get())
        assertEquals(listOf(true), said)
    }
}
