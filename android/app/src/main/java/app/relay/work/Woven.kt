package app.relay.work

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import app.relay.R
import app.relay.ui.Day
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/** What stands for somebody in a notification, by day and by night. A photo is the same in both. */
class Face(val day: Bitmap, val night: Bitmap = day)

/** A button of the app in a notification. MAIN is the one thing to do there; YES and NO are for calls. */
class Press(val word: CharSequence, val go: PendingIntent?, val kind: Kind = Kind.QUIET, val icon: Int = 0) {
    enum class Kind(val layout: Int) { MAIN(R.layout.woven_main), QUIET(R.layout.woven_quiet), YES(R.layout.woven_yes), NO(R.layout.woven_no) }
}

/**
 * A notification in the app's own look. Whoever fills it says what every notification says (title, words, buttons, how far it is), and gets a
 * small, a large and a coming-down content drawn by the app: a sign on a piece of cloth, the title in the app's letters, messages as knots on a
 * thread, own buttons. Title and words stay in the notification's data as well, where Android, a watch, a car and a screen reader look for them.
 *
 * From Android 12 on Android draws a frame around every content (its sign, its arrow) and leaves 48 dp for a small one. Before that nothing is
 * drawn around it, and the paper is the app's own, except for messages: only Android's own button can open the field for an answer, so they
 * keep Android's row of buttons, which it draws in the frame of [Notification.DecoratedCustomViewStyle].
 */
class Woven(private val app: Context, channel: String) : NotificationCompat.Builder(app, channel) {
    private class Line(val who: CharSequence?, val words: CharSequence, val dye: Int)

    private var title: CharSequence = ""
    private var words: CharSequence? = null
    private var at = System.currentTimeMillis()
    private var timed = true
    private var dye = 0
    private var glyph = R.drawable.mark
    private var face: Face? = null
    private val lines = mutableListOf<Line>()
    private var count = 0
    private var picture: Bitmap? = null
    private val presses = mutableListOf<Press>()
    private val given = mutableListOf<NotificationCompat.Action>()
    private var most = 0
    private var done = 0
    private var way = false
    private var talk = false
    private var call: List<Press>? = null
    private var since = 0L

    override fun setContentTitle(title: CharSequence?): Woven { this.title = title ?: ""; super.setContentTitle(title); return this }
    override fun setContentText(text: CharSequence?): Woven { words = text; super.setContentText(text); return this }
    override fun setWhen(at: Long): Woven { this.at = at; super.setWhen(at); return this }
    override fun setShowWhen(show: Boolean): Woven { timed = show; super.setShowWhen(show); return this }

    /** Android would draw its own bar beside ours: how far it is goes into the content only. */
    override fun setProgress(max: Int, progress: Int, indeterminate: Boolean): Woven { most = max; done = progress; way = indeterminate; return this }

    /**
     * A button of the app. From Android 12 on Android would draw its own row for every button it knows of; it learns of these only for a watch and
     * a car. Before that it draws none beside an own content, and knows them as always.
     */
    override fun addAction(action: NotificationCompat.Action?): Woven {
        if (action != null) { given += action; presses += Press(action.title ?: "", action.actionIntent, if (presses.isEmpty()) Press.Kind.MAIN else Press.Kind.QUIET) }
        return this
    }
    override fun addAction(icon: Int, title: CharSequence?, intent: PendingIntent?): Woven = addAction(NotificationCompat.Action.Builder(icon, title, intent).build())

    /** The colour of a person or a chat, and their [face]. Never for somebody who must not be recognised. */
    fun of(dye: Int, face: Face? = null): Woven { this.dye = dye; this.face = face; setColor(Day.dyes[dye].solid.toArgb()); return this }

    /** The sign on the piece of cloth, where there is no face. */
    fun sign(glyph: Int): Woven { this.glyph = glyph; return this }

    /** Messages of a chat: they hang on a thread, and Android keeps its buttons (see above). [n]: how many are unread. */
    fun talk(n: Int): Woven { talk = true; count = n; return this }
    fun line(who: CharSequence?, words: CharSequence, dye: Int): Woven { lines += Line(who, words, dye); return this }
    fun picture(b: Bitmap?): Woven { picture = b; return this }

    /** A call with its own buttons; [since]: the time by the phone's running clock at which it was answered. */
    fun call(all: List<Press>, since: Long = 0): Woven { call = all; this.since = since; return this }

    override fun build(): Notification {
        // The look must never cost the message: whatever fails here, Android's own look says the same.
        val dressed = try { dress(); true } catch (x: Exception) { x.printStackTrace(); setCustomContentView(null); setCustomBigContentView(null); setCustomHeadsUpContentView(null); false }
        val own = dressed && !talk && call == null && Build.VERSION.SDK_INT >= 31
        if (given.isNotEmpty()) {
            if (own) { given.forEach { addInvisibleAction(it) }; extend(NotificationCompat.WearableExtender().addActions(given)) } else given.forEach { super.addAction(it) }
            given.clear()
        }
        val n = super.build()
        return if (dressed && talk && Build.VERSION.SDK_INT < 31) framed(n) else n
    }

    // ---- the content

    private enum class Size { SMALL, LARGE, DOWN }

    private val scale get() = app.resources.configuration.fontScale
    private fun views(layout: Int) = RemoteViews(app.packageName, layout)
    private fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)

    private fun dress() {
        val keys = call
        if (keys != null) {
            if (Build.VERSION.SDK_INT >= 31) return // there Android draws calls itself and takes no other content
            setCustomContentView(ring(keys, R.layout.woven_call_small)); setCustomBigContentView(ring(keys, R.layout.woven_call)); setCustomHeadsUpContentView(ring(keys, R.layout.woven_call))
            return
        }
        setCustomContentView(paper(content(Size.SMALL))); setCustomBigContentView(paper(content(Size.LARGE))); setCustomHeadsUpContentView(paper(content(Size.DOWN)))
    }

    private fun content(size: Size) = views(R.layout.woven).apply {
        val tight = scale > 1.35f && size != Size.LARGE // two lines of large letters are higher than what Android leaves
        val last = lines.lastOrNull()
        val say = when { last == null || !talk && size != Size.LARGE -> words; size == Size.LARGE -> if (talk && count > 1) "$count new messages" else null; else -> last.said() }
        head(this, if (!tight || say.isNullOrEmpty()) null else if (talk && last?.who != null) say else Line(title, say, 0).said(), count > 1 && size != Size.LARGE)
        show(R.id.woven_words, !tight && !say.isNullOrEmpty())
        setTextViewText(R.id.woven_words, say ?: "")
        setInt(R.id.woven_words, "setMaxLines", if (size == Size.LARGE) (if (scale > 1.35f) 4 else 7) else if (size == Size.DOWN && !talk && presses.isEmpty()) 2 else 1)
        show(R.id.woven_count, count > 1 && size != Size.LARGE)
        setTextViewText(R.id.woven_count, if (count > 99) "99+" else "$count")
        removeAllViews(R.id.woven_lines)
        show(R.id.woven_lines, size == Size.LARGE && lines.isNotEmpty())
        if (size == Size.LARGE) {
            val shown = lines.takeLast(if (scale > 1.35f) 3 else if (picture != null) 2 else 5)
            val each = when (shown.size) { 1 -> if (picture != null) 2 else if (scale > 1.35f) 4 else 7; 2 -> if (picture != null) 1 else 3; 3 -> 2; else -> 1 }
            for (l in shown) addView(R.id.woven_lines, views(R.layout.woven_line).apply {
                setTextViewText(R.id.woven_said, l.said()); setInt(R.id.woven_said, "setMaxLines", each)
                setInt(R.id.woven_thread, "setImageLevel", dye); setInt(R.id.woven_knot, "setImageLevel", l.dye)
            })
        }
        show(R.id.woven_picture, size == Size.LARGE && picture != null)
        if (size == Size.LARGE) picture?.let { setImageViewBitmap(R.id.woven_picture, it) }
        show(R.id.woven_bar, most > 0 && !way)
        if (most > 0 && !way) setProgressBar(R.id.woven_bar, most, done, false)
        show(R.id.woven_way, way)
        keys(this, if (talk || size == Size.SMALL) emptyList() else presses)
    }

    private fun Line.said(): CharSequence = if (who == null) words else SpannableStringBuilder(who).apply { setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); append("  ").append(words) }

    /** Face or sign, and the title: drawn in the app's letters, or [plain] when it must share its line. */
    private fun head(v: RemoteViews, plain: CharSequence?, counted: Boolean, on: Int = 192) {
        val c = app.resources.configuration
        val room = (minOf(c.screenWidthDp, c.screenHeightDp, 560) - on - if (counted) 34 else 0).coerceAtLeast(96)
        val name = if (plain == null) Drawn.name(app, title, room) else null
        v.show(R.id.woven_name, name != null); v.show(R.id.woven_title, name == null)
        if (name != null) { v.setImageViewBitmap(R.id.woven_name, name); v.setContentDescription(R.id.woven_name, title) } else v.setTextViewText(R.id.woven_title, plain ?: title)
        v.setInt(R.id.woven_disc, "setImageLevel", dye)
        val f = face
        v.show(R.id.woven_glyph, f == null); v.show(R.id.woven_face, f != null)
        if (f == null) v.setImageViewResource(R.id.woven_glyph, glyph)
        else if (Build.VERSION.SDK_INT >= 31) v.setIcon(R.id.woven_face, "setImageIcon", Icon.createWithBitmap(f.day), Icon.createWithBitmap(f.night))
        else v.setImageViewBitmap(R.id.woven_face, f.day)
    }

    private fun keys(v: RemoteViews, all: List<Press>) {
        v.removeAllViews(R.id.woven_presses); v.show(R.id.woven_presses, all.isNotEmpty())
        for (x in all) v.addView(R.id.woven_presses, views(x.kind.layout).apply {
            setTextViewText(R.id.woven_press, x.word); setTextViewCompoundDrawablesRelative(R.id.woven_press, x.icon, 0, 0, 0); setOnClickPendingIntent(R.id.woven_press, x.go)
        })
        if (all.size == 1) v.addView(R.id.woven_presses, views(R.layout.woven_gap))
    }

    /** The player of voice messages up to Android 10; it lies in a notification that Android builds, because Android's own controls read that one. */
    internal fun player(all: List<Press>): RemoteViews = views(R.layout.woven_player).apply {
        head(this, null, false, 88 + 48 * all.size)
        show(R.id.woven_words, scale <= 1.35f); setTextViewText(R.id.woven_words, words ?: "")
        removeAllViews(R.id.woven_presses)
        for (x in all) addView(R.id.woven_presses, views(R.layout.woven_key).apply { setImageViewResource(R.id.woven_press, x.icon); setContentDescription(R.id.woven_press, x.word); setOnClickPendingIntent(R.id.woven_press, x.go) })
    }

    private fun ring(all: List<Press>, layout: Int) = views(layout).apply {
        val small = layout == R.layout.woven_call_small
        head(this, null, false, 84)
        setInt(R.id.woven_cloth, "setImageLevel", dye)
        val room = !(small && scale > 1.35f)
        show(R.id.woven_words, room && since == 0L && !words.isNullOrEmpty()); setTextViewText(R.id.woven_words, words ?: "")
        show(R.id.woven_clock, room && since > 0)
        setChronometer(R.id.woven_clock, if (since > 0) since else SystemClock.elapsedRealtime(), words?.let { it.toString().replace("%", "%%") + " · %s" }, since > 0)
        keys(this, all)
    }

    /** Up to Android 11 the whole surface is the app's: its paper, with its name and the time. */
    private fun paper(v: RemoteViews): RemoteViews = if (talk || Build.VERSION.SDK_INT >= 31) v else views(R.layout.woven_paper).apply {
        setTextViewText(R.id.woven_app, app.getString(R.string.app_name))
        show(R.id.woven_time, timed); setLong(R.id.woven_time, "setTime", at)
        removeAllViews(R.id.woven_inside); addView(R.id.woven_inside, v)
    }

    /** Android 8 to 11: Android's frame with its row of buttons around the own content; the messages stay a conversation. */
    @Suppress("DEPRECATION")
    private fun framed(n: Notification): Notification = try {
        val b = Notification.Builder.recoverBuilder(app, n.clone()).setStyle(Notification.DecoratedCustomViewStyle())
        val small = b.createContentView(); val large = b.createBigContentView(); val down = b.createHeadsUpContentView()
        n.contentView = small; n.bigContentView = large; n.headsUpContentView = down
        n
    } catch (x: Exception) { x.printStackTrace(); n.contentView = null; n.bigContentView = null; n.headsUpContentView = null; n }
}

/** What a notification cannot draw itself, drawn before. */
object Drawn {
    /** The letters of a title. No larger than one and a half times: beside it stand a face and a second line. */
    private const val LETTERS = 16f

    /**
     * One line in the app's typeface, in white: Android gives it its colour by day and by night. Null when the words hold a picture (it would lose
     * its colours) or the typeface cannot be had: then the line is written by Android. [room]: how wide it may be, in dp.
     */
    fun name(app: Context, words: CharSequence, room: Int): Bitmap? {
        val s = words.toString().replace('\n', ' ').trim()
        if (s.isEmpty() || pictured(s)) return null
        val face = runCatching { ResourcesCompat.getFont(app, R.font.anek_tamil) }.getOrNull() ?: return null
        val m = app.resources.displayMetrics
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face; color = Color.WHITE
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LETTERS, m).coerceAtMost(LETTERS * 1.5f * m.density)
            fontVariationSettings = "'wght' 640, 'wdth' ${if (app.resources.configuration.fontScale > 1.15f) 100 else 110}"
        }
        val cut = TextUtils.ellipsize(s, p, room * m.density, TextUtils.TruncateAt.END)
        val wide = ceil(p.measureText(cut, 0, cut.length)).toInt() + 2
        val l = StaticLayout.Builder.obtain(cut, 0, cut.length, p, wide).setMaxLines(1).setIncludePad(false).apply { if (Build.VERSION.SDK_INT >= 28) setUseLineSpacingFromFallbacks(true) }.build()
        // The typeface leaves room above and below for the tallest letters it has. A line gets only what its own letters need, and never less than plain ones.
        val seen = Rect(); p.getTextBounds(cut.toString(), 0, cut.length, seen)
        val base = l.getLineBaseline(0); val top = minOf(base + seen.top - 1, (base - 0.92f * p.textSize).toInt()).coerceAtLeast(0)
        val high = (maxOf(base + seen.bottom + 1, (base + 0.28f * p.textSize).toInt()).coerceAtMost(l.height) - top)
        if (high <= 0) return null
        return Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888).also { it.density = m.densityDpi; l.draw(Canvas(it).apply { translate(0f, -top.toFloat()) }) }
    }

    /** Emoji and their like, which have colours of their own. */
    fun pictured(s: String): Boolean = s.codePoints().anyMatch { it >= 0x1F000 || it in 0x2300..0x27BF || it in 0x2B00..0x2BFF || it == 0xFE0F || it == 0x20E3 || it == 0x200D }

    /** A photo in the large form of a notification: at most 180 x 112 dp, with the corners of a message. */
    fun photo(app: Context, b: Bitmap): Bitmap {
        val d = app.resources.displayMetrics.density.coerceAtMost(3f)
        val high = 112 * d; val wide = (high * b.width / b.height).coerceIn(high * 0.6f, 180 * d)
        val k = maxOf(wide / b.width, high / b.height)
        val out = Bitmap.createBitmap(wide.toInt(), high.toInt(), Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((wide - b.width * k) / 2, (high - b.height * k) / 2) }) }
        val r = 18 * d; val tie = 6 * d
        Canvas(out).drawPath(Path().apply { addRoundRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), floatArrayOf(tie, tie, r, r, r, r, r, r), Path.Direction.CW) }, p)
        out.density = (160 * d).toInt()
        return out
    }

    /** The picture of a voice message for the phone's own player: cloth in the dye, and on it the string that was plucked. */
    fun string(dye: Int): Bitmap {
        val side = 240; val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        c.drawColor(Day.dyes[dye].cloth.toArgb())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        p.color = 0x14000000; p.strokeWidth = 1.5f
        for (i in 0..side / 6) { val v = i * 6f; c.drawLine(v, 0f, v, side.toFloat(), p); c.drawLine(0f, v, side.toFloat(), v, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFFF8F6F1.toInt()
        fun swing(u: Float) = side / 2f + (37 * sin(PI * u) * sin(2 * PI * 4.5 * u)).toFloat()
        c.drawPath(Path().apply { moveTo(-5f, side / 2f); for (x in 0..side step 2) lineTo(x.toFloat(), swing(x / side.toFloat())) }, p)
        p.style = Paint.Style.FILL; c.drawCircle(side * 0.86f, swing(0.86f), 11f, p)
        return out
    }
}
