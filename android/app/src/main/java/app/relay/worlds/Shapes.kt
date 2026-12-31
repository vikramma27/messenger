package app.relay.worlds

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.relay.ui.LocalNav
import app.relay.ui.TopBar

// NOT BUILT YET: only the place where it goes.
@Suppress("UNUSED_PARAMETER") @Composable fun ShapesPage(file: Long) { val nav = LocalNav.current; Column { TopBar("Shapes of sound", { nav.back() }) } }
