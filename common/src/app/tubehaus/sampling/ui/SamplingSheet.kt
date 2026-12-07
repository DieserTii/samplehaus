package app.tubehaus.sampling.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.tubehaus.sampling.model.SamplingNote
import app.tubehaus.sampling.store.SamplingStore
import kotlin.random.Random

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamplingSheet(
    store: SamplingStore,
    videoId: String,
    source: String,
    title: String,
    positionSec: Double,
    speed: Float,
    topTags: List<String>,          // 10 haeufigste Tags aus dem Store
    nowMillis: () -> Long,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState()
    var notes by remember { mutableStateOf("") }
    var tagInput by remember { mutableStateOf("") }
    var bpm by remember { mutableStateOf("") }
    var musicKey by remember { mutableStateOf("") }
    val selectedTags = remember { mutableStateListOf<String>() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text("Bei " + formatTime(positionSec) + " - " + formatSpeed(speed),
                 style = MaterialTheme.typography.bodySmall)

            // Tag-Chips: haeufigste Tags, Live-Filter beim Tippen
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val visible = topTags.filter { it.startsWith(tagInput, true) }
                items(visible.take(10)) { tag ->
                    FilterChip(
                        selected = tag in selectedTags,
                        onClick = { if (tag in selectedTags) selectedTags.remove(tag) else selectedTags.add(tag) },
                        label = { Text(tag) },
                    )
                }
            }
            TextField(tagInput, { tagInput = it }, label = { Text("Tags") },
                      modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(bpm, { bpm = it }, label = { Text("BPM") },
                          modifier = Modifier.weight(1f))
                TextField(musicKey, { musicKey = it }, label = { Text("Tonart") },
                          modifier = Modifier.weight(1f))
            }
            TextField(notes, { notes = it }, label = { Text("Notiz") },
                      minLines = 3, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        val now = nowMillis()
                        store.upsert(
                            SamplingNote(
                                id = newId(now),
                                createdAt = now,
                                updatedAt = now,
                                title = title,
                                timestamp = formatTime(positionSec),
                                bpm = bpm, musicKey = musicKey,
                                speed = formatSpeed(speed),
                                tags = selectedTags.joinToString(","),
                                notes = notes,
                                related = source,
                                url = "https://youtu.be/" + videoId,
                            )
                        )
                        onDismiss()
                    }
                }) { Text("Speichern") }
                OutlinedButton(onClick = { /* Phase 3: Analyse-Start */ }) { Text("BPM/Key") }
                OutlinedButton(onClick = { /* Obsidian-Export, sobald die Settings vault/folder haben */ }) {
                    Text("Obsidian")
                }
            }
        }
    }
}

private fun pad2(n: Int): String = if (n < 10) "0$n" else "$n"

private fun formatTime(sec: Double): String {
    val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "$h:" + pad2(m) + ":" + pad2(r) else "$m:" + pad2(r)
}

private fun formatSpeed(speed: Float): String = "${(speed * 100).toInt() / 100.0}x"

private fun newId(now: Long): String =
    "n" + now.toString(36) + Random.nextInt(0x10000, 0xFFFFF).toString(36)