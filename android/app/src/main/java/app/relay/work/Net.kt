package app.relay.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the phone's network is good for at the moment. */
enum class Reach {
    /** There is no network. */
    NONE,
    /** A Wi-Fi, as in a hotel or a train, that lets nothing through before one has signed in on its page. */
    SIGN_IN,
    /** Connected, but Android found no way from there to the internet. */
    SILENT,
    OPEN,
}

/** Listens to the network the phone uses, and tells when it is worth trying again at once. */
class Net(context: Context) : ConnectivityManager.NetworkCallback() {
    private val all = context.getSystemService(ConnectivityManager::class.java)
    private var again: () -> Unit = {}
    private val now = MutableStateFlow(all.activeNetwork.let { n -> if (n == null) Reach.NONE else all.getNetworkCapabilities(n)?.let(::reachOf) ?: Reach.OPEN })
    val reach: StateFlow<Reach> = now

    /** [back] is called when there is a new network, and when the one there is begins to let things through. */
    fun listen(back: () -> Unit) { again = back; all.registerDefaultNetworkCallback(this) }

    override fun onAvailable(network: Network) = again()

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        val was = now.value
        now.value = reachOf(networkCapabilities)
        // Signed in: it is the same network as before, so nobody says that a new one is there.
        if (was != Reach.OPEN && now.value == Reach.OPEN) again()
    }

    override fun onLost(network: Network) { now.value = Reach.NONE }

    val metered get() = all.isActiveNetworkMetered

    /** Abroad on another company's network, where every megabyte may cost. */
    val roaming: Boolean get() = if (Build.VERSION.SDK_INT >= 28) all.getNetworkCapabilities(all.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) == false
        else @Suppress("DEPRECATION") (all.activeNetworkInfo?.isRoaming == true)
}

private fun reachOf(c: NetworkCapabilities) = when {
    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) -> Reach.SIGN_IN
    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Reach.OPEN
    else -> Reach.SILENT
}
