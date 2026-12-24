package app.relay.games

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Stand-in until the designer's clock arrives (branch games-motion): [total] and [left] in ms, called only while a timer runs. */
@Composable fun TurnClock(total: Long, left: Long, mine: Boolean, who: String, kind: String, modifier: Modifier) = Box(modifier)
