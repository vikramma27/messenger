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
import app.relay.ui.clock
import app.relay.ui.worded
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

/** What stands for somebody in a notification, by day and by night. A photo is the same in both. */
class Face(val day: Bitmap, val night: Bitmap = day)

/** A button of the app in a notification. MAIN is the one thing to do there; YES and NO are for calls. */
class Press(val word: CharSequence, val go: PendingIntent?, val kind: Kind = Kind.QUIET, val icon: Int = 0) {
    enum class Kind(val layout: Int) { MAIN(R.layout.woven_main), QUIET(R.layout.woven_quiet), YES(R.layout.woven_yes), NO(R.layout.woven_no) }
}

/** The group of notes that stand singly, see [Woven]. */
private fun alone(channel: String) = "alone/$channel"

/**
 * A notification in the app's own look. Whoever fills it says what every notification says (title, words, buttons, how far it is), and gets a
 * small, a large and a coming-down content drawn by the app: a sign on a piece of cloth, the title in the app's letters, messages as knots on a
 * thread, own buttons. Title and words stay in the notification's data as well, where Android, a watch, a car and a screen reader look for them.
 *
 * From Android 12 on Android draws a frame around every content (its sign, its arrow) and leaves 48 dp for a small one. Before that nothing is
 * drawn around it, and the paper is the app's own, except for messages: only Android's own button can open the field for an answer, so they
 * keep Android's row of buttons, which it draws in the frame of [Notification.DecoratedCustomViewStyle]. From Android 12 on that frame would cost
 * a message its place among the conversations, and any other leaves the buttons out: there only the small content of a message is the app's.
 */
class Woven(private val app: Context, private val channel: String) : NotificationCompat.Builder(app, channel) {
    private class Line(val who: CharSequence?, val words: CharSequence, val dye: Int, val brief: CharSequence? = null)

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
    private var fixed = false
    private var long: CharSequence? = null
    private var brief: CharSequence? = null
    private var call: List<Press>? = null
    private var since: Long? = null

    /**
     * Every note names a group, by its channel; messages and calls name their own afterwards. Android 15 folds two notes of an app that name none:
     * beside "Ready to receive" a missed call was a grey line of Android's, with its button inside. A group without a head is not drawn as one.
     */
    init { setGroup(alone(channel)) }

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

    /**
     * Fixed words of the app: [short] stands there whole where the note is folded or comes down, and is what Android puts into its own lines;
     * [whole] says it at length where the note is large, and in the data for whoever reads that.
     */
    fun own(short: CharSequence, whole: CharSequence? = null): Woven { fixed = true; long = whole; if (whole != null) extras.putCharSequence(NotificationCompat.EXTRA_BIG_TEXT, whole); return setContentText(short) }

    /** The words of the app are said with these fewer ones where the note is folded and too narrow for all. The title keeps to one line: without the words it says nothing. */
    fun brief(words: CharSequence): Woven { fixed = true; brief = words; return this }

    /** Messages of a chat: they hang on a thread, and Android keeps its buttons (see above). [n]: how many are unread. */
    fun talk(n: Int): Woven { talk = true; count = n; return this }

    /** The time that the small content says, where it is not the one at which the note is made: a note that is made anew says nothing newer. */
    fun came(at: Long): Woven { this.at = at; return this }
    fun line(who: CharSequence?, words: CharSequence, dye: Int, brief: CharSequence? = null): Woven { lines += Line(who, words, dye, brief); return this }
    fun picture(b: Bitmap?): Woven { picture = b; return this }

    /** A call with its own buttons; [since]: the time by the phone's running clock at which it was answered, if its clock runs. */
    fun call(all: List<Press>, since: Long? = null): Woven { call = all; this.since = since; return this }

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
            setCustomContentView(ring(keys, R.layout.woven_call_small)); setCustomBigContentView(ring(keys, R.layout.woven_call, true)); setCustomHeadsUpContentView(ring(keys, R.layout.woven_call))
            return
        }
        setCustomContentView(paper(content(Size.SMALL)))
        if (talk && Build.VERSION.SDK_INT >= 31) return // Android draws the other two, with "Reply"
        setCustomBigContentView(paper(content(Size.LARGE))); setCustomHeadsUpContentView(paper(content(Size.DOWN)))
    }

    private fun content(size: Size) = views(R.layout.woven).apply {
        val pressed = !talk && size != Size.SMALL && presses.isNotEmpty()
        val bar = (way || most > 0) && !(pressed && size == Size.DOWN) // while it comes down there is no room for both, and the words say how far it is
        // How far the letters may grow: two lines have to fit into what Android leaves, 48 dp, and 40 dp with a bar or buttons under them. The large content grows as it likes.
        val grow = if (size == Size.LARGE) Drawn.MOST else if (bar || pressed) 1.1f else 1.3f
        val last = lines.lastOrNull()
        val full = when { size == Size.LARGE && long != null -> long; last == null || !talk && size != Size.LARGE -> words; size == Size.LARGE -> if (talk && count > 1) "$count new messages" else null; else -> last.said() }
        val counted = count > 1 && size != Size.LARGE
        val fewer = if (size == Size.LARGE) null else if (talk) last?.brief?.let { Line(last.who, it, 0).said() } else brief
        // What the app itself says is never cut ("... was not sent"): it takes a second line, in the small content instead of the words. A name may end in dots.
        // From Android 12 on Android says the time around a large content and one that comes down, and up to Android 11 the paper says it.
        val time = if (Build.VERSION.SDK_INT >= 31 && size == Size.SMALL && timed && !bar && channel != Notifier.ONGOING) moment() else null
        show(R.id.woven_at, false)
        val on = if (Build.VERSION.SDK_INT < 31) 116 else if (size == Size.LARGE) 152 else 192
        val least = if (talk) Drawn.fitted(app, "", 14f, grow, 0) else 0.82f * 14f * app.resources.displayMetrics.density // as small as the words may become to be whole
        val say = if (fewer != null && full != null && Drawn.wide(full, least) > room(on, counted) * app.resources.displayMetrics.density) fewer else full
        val two = head(this, counted, on, if (brief != null && size != Size.LARGE) 1 else if (size == Size.LARGE || !talk && (presses.isEmpty() || bar || fixed && size == Size.SMALL)) 2 else 1, grow, time)
        show(R.id.woven_words, !say.isNullOrEmpty() && !(two && (size == Size.SMALL || size == Size.DOWN && pressed)))
        setTextViewText(R.id.woven_words, say ?: "")
        if (size != Size.LARGE) {
            setTextViewTextSize(R.id.woven_words, TypedValue.COMPLEX_UNIT_PX, Drawn.fitted(app, say ?: "", 14f, grow, if (talk) 0 else room(on, counted), fixed))
            setTextViewTextSize(R.id.woven_count, TypedValue.COMPLEX_UNIT_PX, Drawn.fitted(app, "", 12f, grow, 0))
        }
        setInt(R.id.woven_words, "setMaxLines", if (size == Size.LARGE) (if (scale > 1.35f) 4 else 7) else if (size == Size.DOWN && !talk && presses.isEmpty() && !two) 2 else 1)
        show(R.id.woven_count, count > 1 && size != Size.LARGE)
        setTextViewText(R.id.woven_count, if (count > 99) "99+" else "$count")
        removeAllViews(R.id.woven_lines)
        show(R.id.woven_lines, size == Size.LARGE && lines.isNotEmpty())
        if (size == Size.LARGE) {
            val shown = lines.takeLast(if (picture != null) (if (scale > 1.35f) 1 else 2) else if (scale > 1.35f) 3 else 5)
            val each = when (shown.size) { 1 -> if (picture != null) 2 else if (scale > 1.35f) 4 else 7; 2 -> if (picture != null) 1 else if (scale > 1.35f) 2 else 3; 3 -> if (scale > 1.35f) 1 else 2; else -> 1 }
            for (l in shown) addView(R.id.woven_lines, views(R.layout.woven_line).apply {
                setTextViewText(R.id.woven_said, l.said()); setInt(R.id.woven_said, "setMaxLines", if (l === last && shown.size == 3) 2 else each)
                setInt(R.id.woven_thread, "setImageLevel", dye); setInt(R.id.woven_knot, "setImageLevel", l.dye)
            })
        }
        show(R.id.woven_picture, size == Size.LARGE && picture != null)
        if (size == Size.LARGE) picture?.let { setImageViewBitmap(R.id.woven_picture, it) }
        show(R.id.woven_air, bar && size == Size.LARGE)
        show(R.id.woven_bar, bar && !way)
        if (bar && !way) setProgressBar(R.id.woven_bar, most, done, false)
        show(R.id.woven_way, bar && way)
        show(R.id.woven_room, pressed && size == Size.LARGE)
        keys(this, if (pressed) presses else emptyList())
    }

    /** When it came, as the phone writes a time. It stands still ("now" would have to be counted up); longer than a day ago it is the date. */
    private fun moment() = if (System.currentTimeMillis() - at > 86_400_000L) worded(at, "dMMM") else clock(app, at)

    private fun Line.said(): CharSequence = if (who == null) words else SpannableStringBuilder(who).apply { setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); append("  ").append(words) }

    /** How wide a line beside the face can be, in dp; [on]: what stands beside it. */
    private fun room(on: Int, counted: Boolean): Int { val c = app.resources.configuration; return (minOf(c.screenWidthDp, c.screenHeightDp, 560) - on - if (counted) 34 else 0).coerceAtLeast(96) }

    /** Face or sign, and the title in the app's letters, at most [grow] times as large as usual, and behind it the [time]. Says whether it took two lines. */
    private fun head(v: RemoteViews, counted: Boolean, on: Int, lines: Int = 1, grow: Float = Drawn.MOST, time: String? = null): Boolean {
        var room = room(on, counted)
        var name = Drawn.name(app, title, room, lines, grow)
        if (time != null) {
            // As small as Android's own "now". On a narrow phone it does not grow with the letters, so that something is left of the name.
            val usual = Drawn.fitted(app, "", 12f, minOf(grow, 1.3f), 0); val d = app.resources.displayMetrics.density
            val size = if (room - Drawn.wide(time, usual) / d < 90) 11 * d else usual
            val less = (room - Drawn.wide(time, size) / d - 8).toInt().coerceAtLeast(36); val short = Drawn.name(app, title, less, 1, grow)
            // The name of a chat gives way with dots. Any other title stands whole, and then rather without the time.
            if (talk || short?.whole ?: (Drawn.wide(title, Drawn.fitted(app, title, 16f, grow, less)) <= less * d)) {
                room = less; name = short
                v.show(R.id.woven_at, true); v.setTextViewText(R.id.woven_at, time); v.setTextViewTextSize(R.id.woven_at, TypedValue.COMPLEX_UNIT_PX, size)
                // both stand on one line, however large the name is (0.244: what the letters of Android have below theirs)
                val low = name?.low?.toFloat() ?: (0.244f * Drawn.fitted(app, title, 16f, grow, less))
                v.setViewPadding(R.id.woven_at, 0, 0, 0, (low - 0.244f * size).roundToInt().coerceAtLeast(0))
            }
        }
        v.show(R.id.woven_name, name != null); v.show(R.id.woven_title, name == null)
        if (name != null) { v.setImageViewBitmap(R.id.woven_name, name.picture); v.setContentDescription(R.id.woven_name, title) } else { v.setTextViewText(R.id.woven_title, title); v.setTextViewTextSize(R.id.woven_title, TypedValue.COMPLEX_UNIT_PX, Drawn.fitted(app, title, 16f, grow, room)) }
        v.setInt(R.id.woven_disc, "setImageLevel", dye)
        val f = face
        v.show(R.id.woven_disc, f == null); v.show(R.id.woven_glyph, f == null); v.show(R.id.woven_face, f != null) // no cloth behind a face: it would fill the gap round the mark at its corner
        if (f == null) v.setImageViewResource(R.id.woven_glyph, glyph)
        else if (Build.VERSION.SDK_INT >= 31) v.setIcon(R.id.woven_face, "setImageIcon", Icon.createWithBitmap(f.day), Icon.createWithBitmap(if (talk) f.day else f.night)) // a message opens into the large one of Android, which has one picture for day and night
        else v.setImageViewBitmap(R.id.woven_face, f.day)
        return name != null && name.lines > 1
    }

    private fun keys(v: RemoteViews, all: List<Press>) {
        v.removeAllViews(R.id.woven_presses); v.show(R.id.woven_presses, all.isNotEmpty())
        for (x in all) v.addView(R.id.woven_presses, views(x.kind.layout).apply {
            setTextViewText(R.id.woven_press, x.word); setTextViewCompoundDrawablesRelative(R.id.woven_press, x.icon, 0, 0, 0); setOnClickPendingIntent(R.id.woven_press, x.go)
        })
        if (all.size == 1) v.addView(R.id.woven_presses, views(R.layout.woven_gap))
    }

    /**
     * What plays a voice message or a recorded call, as a notification that Android builds, because Android's own controls read that one. From
     * Android 11 on the phone's own player shows what plays, for every app, and takes our picture and its colours. Below that a picture would lie
     * over the whole locked screen; there the content is the app's own.
     */
    internal fun plays(all: List<Press>): Notification.Builder {
        val own = if (Build.VERSION.SDK_INT >= 31) null else runCatching { player(all) }.getOrNull()
        return Notification.Builder(app, channel).setSmallIcon(R.drawable.mark).setColor(Day.dyes[dye].solid.toArgb()).setContentTitle(title).setContentText(words).setGroup(alone(channel))
            .setLargeIcon(if (Build.VERSION.SDK_INT < 30) null else Drawn.art(dye)).setCustomContentView(own).setCustomBigContentView(own)
            .apply { for (x in all) addAction(Notification.Action.Builder(Icon.createWithResource(app, x.icon), x.word, x.go).build()) }
    }

    internal fun player(all: List<Press>): RemoteViews = views(R.layout.woven_player).apply {
        head(this, false, 88 + 48 * all.size, grow = 1.3f)
        setTextViewText(R.id.woven_words, words ?: ""); setTextViewTextSize(R.id.woven_words, TypedValue.COMPLEX_UNIT_PX, Drawn.fitted(app, words ?: "", 14f, 1.3f, room(88 + 48 * all.size, false), true)); show(R.id.woven_words, true)
        removeAllViews(R.id.woven_presses)
        for (x in all) addView(R.id.woven_presses, views(R.layout.woven_key).apply { setImageViewResource(R.id.woven_press, x.icon); setContentDescription(R.id.woven_press, x.word); setOnClickPendingIntent(R.id.woven_press, x.go) })
    }

    private fun ring(all: List<Press>, layout: Int, tall: Boolean = false) = views(layout).apply {
        val small = layout == R.layout.woven_call_small
        head(this, false, 100, grow = if (small) 1f else Drawn.MOST)
        setInt(R.id.woven_cloth, "setImageLevel", dye)
        val from = since
        // Letters larger than those of the name would leave no room for what the call is; in the small content there is room for both lines at their usual size only.
        for (id in listOf(R.id.woven_words, R.id.woven_clock)) setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, Drawn.fitted(app, "${words ?: ""}${if (from != null) " · 0:00:00" else ""}", 14f, if (small) 1f else 1.4f, room(100, false)))
        setInt(R.id.woven_words, "setMaxLines", if (tall && scale > 1.35f) 2 else 1)
        show(R.id.woven_words, from == null && !words.isNullOrEmpty()); setTextViewText(R.id.woven_words, words ?: "")
        show(R.id.woven_clock, from != null)
        setChronometer(R.id.woven_clock, from ?: SystemClock.elapsedRealtime(), words?.let { it.toString().replace("%", "%%") + " · %s" }, from != null)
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
    const val MOST = 1.5f

    /** The size of [usual] sp in pixels: as large as the person wants letters, but at most [grow] times, and a little smaller where that lets [words] fit into [room] dp (0: they may end in dots). Words of the app itself, [fixed], give up all that they have grown before they are cut. */
    fun fitted(app: Context, words: CharSequence, usual: Float, grow: Float, room: Int, fixed: Boolean = false): Float {
        val m = app.resources.displayMetrics
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, usual, m).coerceAtMost(usual * grow * m.density)
        val broad = if (room == 0) 0f else wide(words, size)
        val share = if (broad <= room * m.density) 1f else room * m.density / broad * 0.98f
        return if (share >= 0.8f || fixed && size * share >= 0.8f * usual * m.density) size * share else size
    }

    /** How wide [words] are in letters of [size] pixels, in pixels. */
    fun wide(words: CharSequence, size: Float) = TextPaint().apply { textSize = size; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }.measureText(words.toString())

    /** A drawn title; [whole]: nothing of it had to go; [low]: how many pixels are under the line it stands on. */
    class Name(val picture: Bitmap, val lines: Int, val whole: Boolean, val low: Int)

    /**
     * A title in the app's typeface, in white: Android gives it its colour by day and by night. Null when the words hold a picture (it would lose
     * its colours) or the typeface cannot be had: then it is written by Android. [room]: how wide it may be, in dp. What is too long gets narrower
     * letters, then a little smaller ones, then a second line where there is one, and only then ends in dots.
     */
    fun name(app: Context, words: CharSequence, room: Int, most: Int = 1, grow: Float = MOST): Name? {
        val s = words.toString().replace('\n', ' ').trim()
        if (s.isEmpty() || pictured(s)) return null
        val face = runCatching { ResourcesCompat.getFont(app, R.font.anek_tamil) }.getOrNull() ?: return null
        val m = app.resources.displayMetrics
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face; color = Color.WHITE
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LETTERS, m).coerceAtMost(LETTERS * grow * m.density)
        }
        fun wide(share: Int) { p.fontVariationSettings = "'wght' 640, 'wdth' $share" }
        wide(if (app.resources.configuration.fontScale > 1.15f) 100 else 110)
        val broad = room * m.density
        if (p.measureText(s) > broad) wide(88)
        p.measureText(s).let {
            // Letters that the person has made larger may give that up again when the title then stands there whole.
            val fits = broad / it * 0.995f; val least = 0.85f * minOf(1f, LETTERS * m.density / p.textSize)
            if (it > broad && fits < least) p.textSize *= 0.85f
            else if (it > broad) { p.textSize *= fits; repeat(5) { if (p.measureText(s) > broad) p.textSize *= 0.985f } } // small letters are a little wider than their size says, so it is measured again
        }
        val lines = if (p.measureText(s) <= broad) 1 else most
        val cut = if (lines > 1) s else TextUtils.ellipsize(s, p, broad, TextUtils.TruncateAt.END)
        val wide = if (lines == 1) ceil(p.measureText(cut, 0, cut.length)).toInt() + 2 else broad.toInt()
        fun lay() = StaticLayout.Builder.obtain(cut, 0, cut.length, p, wide).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false)
            .apply { if (lines > 1) p.fontMetrics.let { setLineSpacing(0f, 1.15f * p.textSize / (it.descent - it.ascent)) } else if (Build.VERSION.SDK_INT >= 28) setUseLineSpacingFromFallbacks(true) }.build()
        fun StaticLayout.whole() = cut.toString() == s && getEllipsisCount(lineCount - 1) == 0
        var l = lay()
        repeat(2) { if (lines > 1 && !l.whole()) { p.textSize *= 0.9f; l = lay() } }
        val last = l.lineCount - 1
        // The typeface leaves room above and below for the tallest letters it has. A line gets only what its own letters need, and never less than plain ones.
        val seen = Rect(); p.getTextBounds(cut.toString(), 0, cut.length, seen)
        val base = l.getLineBaseline(0); val top = minOf(base + seen.top - 1, (base - 0.92f * p.textSize).toInt())
        val high = l.getLineBaseline(last) + maxOf(seen.bottom + 1, (0.28f * p.textSize).toInt()) - top
        if (high <= 0) return null
        val b = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888); b.density = m.densityDpi
        l.draw(Canvas(b).apply { translate(0f, -top.toFloat()) })
        return Name(b, l.lineCount, l.whole(), high + top - l.getLineBaseline(last))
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

    private var art: Pair<Int, Icon>? = null
    fun art(dye: Int): Icon = (art?.takeIf { it.first == dye } ?: (dye to Icon.createWithBitmap(string(dye))).also { art = it }).second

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
