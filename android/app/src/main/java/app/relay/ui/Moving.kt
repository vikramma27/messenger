package app.relay.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.airbnb.lottie.AsyncUpdates
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieFeatureFlag
import java.io.IOException
import java.io.InputStream

/** A moving emoji: lines like those of our own stickers, in the form that others draw them in (Lottie). Painted beside the screen, one moment after another. */
class Moving private constructor(whole: LottieComposition, /** Where it rests, from 0 to 1: many begin with a face that says nothing yet, or an empty sky. */ private val rest: Float) : Painted {
    private val film = LottieDrawable().apply {
        asyncUpdates = AsyncUpdates.DISABLED // whoever paints says when; it starts no work of its own
        enableFeatureFlag(LottieFeatureFlag.MergePathsApi19, true)
        setComposition(whole)
        (this as Drawable).setBounds(0, 0, SIDE, SIDE)
    }
    override val millis = whole.duration.toInt().coerceIn(200, 20_000)
    private fun raw(c: Canvas, side: Float, t: Float) = c.withSave { scale(side / SIDE, side / SIDE); film.progress = t; film.draw(this) }
    @Synchronized override fun paint(c: Canvas, side: Float, t: Float) = (rest + t).let { raw(c, side, if (it >= 1f) it - 1f else it) }

    companion object {
        private const val SIDE = 512
        /** Reads one of the app's own files, or one of a pack whose fingerprint was right. */
        fun read(from: InputStream, rest: Float = 0f): Moving = from.use { i -> LottieCompositionFactory.fromJsonInputStreamSync(i, null).let { r -> Moving(r.value ?: throw IOException("no moving picture", r.exception), rest.coerceIn(0f, 0.999f)) } }
    }
}

/** Two sheets to paint on in turns while something plays: one is seen, the other gets the next moment. Nothing new is made for each picture. */
internal class TwoSheets(private val side: Int) {
    private val all: Array<Bitmap> = Array(2) { createBitmap(side, side) }
    private val pens = Array(2) { Canvas(all[it]) }
    private var at = 0
    /** Which of the two now holds the moment [t] of [d]. */
    fun next(d: Painted, t: Float): Int { at = 1 - at; pens[at].drawColor(0, PorterDuff.Mode.CLEAR); d.paint(pens[at], side.toFloat(), t); return at }
    operator fun get(i: Int): Bitmap = all[i]
}
