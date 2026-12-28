package app.relay.work

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import app.relay.MainActivity
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does this phone's Android set the sign of the app beside the face of a call? From Android 12 on it draws every call itself, and each maker draws it a
 * little differently. So the phone is asked once: it builds a sample, which nobody sees, and the sign is looked for in it.
 */
internal object CallSign {
    @Volatile private var known: Boolean? = null

    suspend fun shown(app: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        return known ?: withContext(Dispatchers.Main) { known ?: runCatching { look(app) }.getOrDefault(false).also { known = it } }
    }

    private fun look(app: Context): Boolean {
        val go = PendingIntent.getActivity(app, 7, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val face = Icon.createWithBitmap(Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) })
        val who = Person.Builder().setName("Contact").setIcon(face).setImportant(true).build()
        val b = Notification.Builder(app, Notifier.CALLS).setSmallIcon(R.drawable.mark).setStyle(Notification.CallStyle.forIncomingCall(who, go, go)).setFullScreenIntent(go, true)
        val again = Notification.Builder.recoverBuilder(app, b.build())
        return listOf(again.createContentView(), again.createBigContentView(), again.createHeadsUpContentView()).filterNotNull().let { all -> all.isNotEmpty() && all.all { signed(app, it) } }
    }

    /** The place of the small sign is there, has a size, and nothing around it is hidden. */
    internal fun signed(app: Context, v: RemoteViews): Boolean {
        val frame = FrameLayout(app); val d = app.resources.displayMetrics.density
        val page = v.apply(app, frame); frame.addView(page)
        frame.measure(View.MeasureSpec.makeMeasureSpec((360 * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((400 * d).toInt(), View.MeasureSpec.AT_MOST))
        val sign = page.findViewById<View>(android.R.id.icon) as? ImageView ?: return false
        return sign.drawable != null && sign.measuredWidth > 0 && sign.measuredHeight > 0 && generateSequence(sign as View) { it.parent as? View }.takeWhile { it !== frame }.all { it.visibility == View.VISIBLE && it.alpha > 0f }
    }
}
