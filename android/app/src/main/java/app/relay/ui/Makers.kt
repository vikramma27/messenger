package app.relay.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp

// Some makers stop apps by rules of their own, beside those of Android. Where these stand on this phone, step by step, with a button to each page that exists.

/** A page of the phone. LIST: the apps Android saves battery with. BATTERY: the battery page of the phone. APP: this app's own page in the settings, which every Android has. */
internal sealed interface Door {
    data object List : Door
    data object Battery : Door
    data object App : Door
    data class Own(val pkg: String, val page: String) : Door
    data class Asked(val pkg: String, val action: String, val extra: Pair<String, Int>? = null) : Door

    fun intent(c: Context): Intent = when (this) {
        List -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        Battery -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
        App -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
        is Own -> Intent().setComponent(ComponentName(pkg, page))
        is Asked -> Intent(action).setPackage(pkg).apply { extra?.let { putExtra(it.first, it.second) } }
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** [doors]: tried in this order; none: there is no page for it, only the hand can do it. */
internal class HelpStep(val title: String, val how: String, vararg val doors: Door)

internal enum class Maker(val shown: String, private vararg val names: String) {
    XIAOMI("Xiaomi, Redmi and Poco", "xiaomi", "redmi", "poco"), SAMSUNG("Samsung", "samsung"), ONEPLUS("OnePlus", "oneplus"), OPPO("Oppo and Realme", "oppo", "realme"),
    VIVO("Vivo and iQOO", "vivo", "iqoo"), MOTOROLA("Motorola", "motorola"), NOKIA("Nokia", "hmd", "nokia"), TECNO("Tecno, Infinix and Itel", "tecno", "infinix", "itel");

    companion object {
        /** The brand first: a phone of one maker can carry the name of another. */
        fun of(brand: String?, maker: String?): Maker? = listOfNotNull(brand, maker).firstNotNullOfOrNull { said -> val word = said.trim().lowercase().substringBefore(' '); entries.find { word in it.names } }
        fun here() = of(Build.BRAND, Build.MANUFACTURER)
    }
}

private const val OPEN = "Open the page"
private const val LOCK = "Keep it among the recent apps"
private val FREE = HelpStep("Let it use the battery", if (Build.VERSION.SDK_INT >= 31) "On the app's page: App battery usage, then Unrestricted. Where there is a switch “Allow background usage”, turn it on and touch the words beside it." else "On the app's page: Battery, then Background restriction. It should not be restricted.", Door.App)

/** The names on the phone differ a little between versions: each step says what to look for. */
internal fun stepsOf(m: Maker): List<HelpStep> = when (m) {
    Maker.XIAOMI -> listOf(
        HelpStep("Allow autostart", "Find this app in the list and turn it on. By hand: Settings, Apps, Permissions, Background autostart; on older phones the app Security, Permissions, Autostart.",
            Door.Own("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"), Door.App),
        HelpStep("No battery restrictions", "On the app's page: Battery saver, then No restrictions.", Door.App),
        HelpStep(LOCK, "Open the recent apps, hold the card of this app and touch the lock."))
    Maker.SAMSUNG -> listOf(
        HelpStep("Never let it sleep", "Touch the plus and add this app. By hand: Settings, Battery, Background usage limits, Never sleeping apps. On older phones Battery stands under Device care.",
            Door.Asked("com.samsung.android.lool", "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY", "activity_type" to 2), Door.Own("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"), Door.Own("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"), Door.App),
        HelpStep("Let it use the battery", "On the app's page: Battery, then Unrestricted.", Door.App),
        HelpStep(LOCK, "Open the recent apps, touch the sign of this app above its card, then Keep open."))
    Maker.OPPO -> listOf(
        HelpStep("Allow it in the background", "On the app's page: Battery usage. Turn on Allow background activity and Allow auto launch.", Door.App),
        HelpStep("Allow auto launch in the list", "Only where the step before did not show it. By hand: Settings, Apps, Auto launch.",
            Door.Own("com.oplus.safecenter", "com.oplus.safecenter.startupapp.view.StartupAppListActivity"), Door.Own("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"), Door.Own("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"), Door.App),
        HelpStep(LOCK, "Open the recent apps, touch the menu at the card of this app, then Lock."))
    Maker.ONEPLUS -> listOf(
        HelpStep("Allow it in the background", "On the app's page: Battery usage. Turn on Allow background activity and Allow auto launch, where they are there.", Door.App),
        HelpStep("Do not optimise it", "Choose All apps, then this app, then Don't optimise. The phone may turn it back after an update: then do it once more.", Door.List, Door.App),
        HelpStep(LOCK, "Open the recent apps, hold the card of this app and touch Lock."))
    Maker.VIVO -> listOf(
        HelpStep("Allow autostart", "Find this app in the list and turn it on. By hand: Settings, Apps, Autostart; on older phones the app iManager, App manager, Autostart manager.",
            Door.Own("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"), Door.Own("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"), Door.App),
        HelpStep("Let it use the battery", "Settings, Battery, Background power consumption management, this app: do not restrict it. Older phones call it High background power consumption.", Door.Battery, Door.App),
        HelpStep(LOCK, "Open the recent apps, open the menu at the card of this app and lock it."))
    Maker.MOTOROLA -> listOf(FREE,
        HelpStep("Adaptive battery off", "Only if messages still come late. Settings, Battery, Adaptive battery.", Door.Battery, Door.App))
    Maker.NOKIA -> listOf(FREE,
        HelpStep("Background activity manager", "Only where the battery page has it: let this app run in the background.", Door.Battery, Door.App))
    Maker.TECNO -> listOf(
        HelpStep("Allow auto-start", "Find this app in the list and turn it on. By hand: the app Phone Master, Toolbox, Auto-start management.", Door.Own("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"), Door.App),
        HelpStep("No power saving for it", "Settings, Battery Lab, Battery saving settings: turn off Power saving management for apps.", Door.Battery, Door.App),
        HelpStep(LOCK, "Open the recent apps and touch the lock at the card of this app."))
}

/** Opens the first page that exists. Null: none; else whether it was the one that was meant, not only the page of the app in its place. */
internal fun HelpStep.open(c: Context): Boolean? {
    for (d in doors) if (runCatching { c.startActivity(d.intent(c)) }.isSuccess) return d == doors.first() || d != Door.App // a page that is locked for other apps counts as not there
    return null
}

@Composable
internal fun MakerHelp() {
    val m = remember { Maker.here() } ?: return
    val c = LocalContext.current; val a = LocalActs.current
    Section("On phones of ${m.shown}")
    Say("These phones stop apps by rules of their own. If messages come late or calls do not ring, set this once.", Type.bodySmall, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), Ui.c.text2)
    Column(Modifier.padding(horizontal = 16.dp)) {
        val steps = remember(m) { stepsOf(m) }
        steps.forEachIndexed { i, s ->
            ThreadStep(s.title, done = false, before = false, first = i == 0, last = i == steps.lastIndex) {
                Say(s.how, Type.bodySmall, color = Ui.c.text2)
                fun go() { when (s.open(c)) { true -> Unit; false -> a.say("This phone has no page of its own for it. Look on the app's page, or go the way by hand."); null -> a.say("Android did not open the page. Go the way by hand.") } }
                // Read out with the step it belongs to: three buttons with the same words would say nothing.
                if (s.doors.isNotEmpty()) Button(OPEN, Modifier.padding(top = 6.dp).clearAndSetSemantics { contentDescription = "$OPEN: ${s.title}"; role = Role.Button; onClick { go(); true } }, Btn.TONAL, small = true) { go() }
            }
        }
    }
    Say("The app cannot see whether these are set, so it does not remind you of them.", Type.bodySmall, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), Ui.c.text2)
}
