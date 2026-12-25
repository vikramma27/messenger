package app.relay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.relay.core.Message
import app.relay.core.SendState
import app.relay.core.newId
import kotlinx.coroutines.launch

/**
 * Only in the second app for the try-outs on an emulator: gives the first chat a long history, [n] messages that end [days] ago.
 * Sending thousands of them for real would only measure the service. See scripts/device/measure.py, history.
 */
class Fill : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val n = i.getIntExtra("n", 5_000).coerceIn(1, 20_000); val days = i.getIntExtra("days", 1).toLong()
        val e = c.graph.engine; val done = goAsync()
        c.graph.scope.launch {
            try {
                val at = e.now() - days * 86_400_000
                e.tx {
                    val who = friends().first().id; val me = e.me.value!!.id
                    repeat(n) { k ->
                        val mine = k % 5 < 2
                        add(Message(guid = newId(), chat = who, sender = if (mine) me else who, mine = mine, at = at - (n - k) * 420_000L, body = WORDS[k % WORDS.size] + " " + (k + 1), state = SendState.READ))
                    }
                    refresh(who)
                }
                done.resultData = "filled $n"
            } finally { done.finish() }
        }
    }

    private companion object {
        val WORDS = listOf(
            "All right", "The train leaves at seven, so we should be at the station by half past six at the latest. I will bring the tickets and something to eat.",
            "நாளைக்கு எத்தனை மணிக்கு வருவீங்க? வீட்ல எல்லாரும் இருப்பாங்க.", "Yes 👍", "Here is the page about the exhibition: https://example.org/exhibition/rooms",
            "Can you look at the list again? I think two things are missing:\n- candles\n- a present for the host", "Innaiku evening free ah? Tea kudikka polaam.", "I was thinking about what you said, and you are right: we should not decide this in a hurry. Let us wait for the answer, look at both rooms, and talk about it at the weekend when everybody has time.",
        )
    }
}
