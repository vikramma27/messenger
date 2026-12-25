package app.relay.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.core.Diary

/** The record of what went wrong (Settings, About): read it here, pass it on as plain text, or empty it. */
@Composable
fun EventRecord(onClose: () -> Unit) {
    val c = LocalContext.current
    var lines by remember { mutableStateOf(Diary.readable()) }
    Sheet(onClose, full = true, own = true) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            Say("What went wrong", Type.title, Modifier.semantics { heading() })
            Say("Only the kind of each error and when it happened. No names, numbers, messages, keys or addresses are in it, so you can pass it on to whoever helps you.", Type.bodySmall, color = Ui.c.text2)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Button("Pass it on", Modifier.weight(1f), enabled = lines.isNotEmpty()) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
                    c.startActivity(Intent.createChooser(send, "Pass on the record"))
                }
                Button("Empty it", Modifier.weight(1f), Btn.TONAL, enabled = lines.isNotEmpty()) { Diary.clear(); lines = Diary.readable() }
            }
        }
        if (lines.isEmpty()) Say("Nothing went wrong so far.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
        else LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(lines) { Say(it, Type.bodySmall) }
        }
    }
}
