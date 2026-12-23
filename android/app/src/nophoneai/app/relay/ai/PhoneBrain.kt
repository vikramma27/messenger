package app.relay.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Stands in for the phone's own model in builds without Google's library. */
class PhoneBrain : Brain {
    override val name = ""
    override val reach = 0
    suspend fun status() = Own.NO
    fun download(): Flow<Long> = emptyFlow()
    override fun ask(rules: String, text: String): Flow<String> = emptyFlow()
    override fun close() = Unit
}
