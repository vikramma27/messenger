package app.relay.calls

import androidx.compose.runtime.Composable
import app.relay.R
import app.relay.core.Settings
import app.relay.ui.Card
import app.relay.ui.Choice
import app.relay.ui.Item
import app.relay.ui.Toggle

/** The choices about calls on the settings page: whether a relay is there, less data, video only on Wi-Fi, and who may ring in groups. */
@Composable
fun CallChoices(s: Settings, set: ((Settings) -> Settings) -> Unit, relay: Boolean?) {
    Card {
        Item("Relay for difficult networks", relayLine(relay), R.drawable.ic_dns)
    }
    Card {
        Toggle("Use less data for calls", "Smaller picture and lighter sound. Good on a slow or costly connection.", s.callSaver != Saver.OFF, icon = R.drawable.ic_call) { on -> set { it.copy(callSaver = if (on) Saver.MOBILE else Saver.OFF) } }
        if (s.callSaver != Saver.OFF) {
            Choice("Only on mobile data", "On Wi-Fi calls keep their full quality", s.callSaver == Saver.MOBILE) { set { it.copy(callSaver = Saver.MOBILE) } }
            Choice("Always", null, s.callSaver == Saver.ALWAYS) { set { it.copy(callSaver = Saver.ALWAYS) } }
        }
    }
    Card {
        Toggle("Video only on Wi-Fi", "On mobile data a call goes on with the voices. Your camera comes back on Wi-Fi.", s.callWifi, icon = R.drawable.ic_videocam) { on -> set { it.copy(callWifi = on) } }
    }
    Card {
        Item("Who may ring you in groups", "Everybody can still see a group call in the chat and join it.", R.drawable.ic_group_add)
        Choice("Everybody in the group", null, s.groupRing == GroupRing.EVERYBODY) { set { it.copy(groupRing = GroupRing.EVERYBODY) } }
        Choice("Only my contacts", "Others in the group do not make your phone ring", s.groupRing == GroupRing.CONTACTS) { set { it.copy(groupRing = GroupRing.CONTACTS) } }
    }
}

/** What the service says about its relay, in plain words. */
fun relayLine(relay: Boolean?) = when (relay) {
    true -> "There is one. Calls also get through networks that do not let phones reach each other directly."
    false -> "None at the moment. Between some networks a call may not connect; Wi-Fi on one side usually helps."
    null -> "Asking the service…"
}
