package app.relay.core

/** From now on this phone has a way to the service of its own: one that was linked has the address of the first phone. */
suspend fun Phone.over(relay: Relay) {
    val own = Wire(relay).also { wire = it }
    e.tx { with(e) { saveMe(need().copy(server = own.door())) } }
    until("connected over its own wire") { own.carried.get() > 0 && e.online.value == Online.ON }
}
