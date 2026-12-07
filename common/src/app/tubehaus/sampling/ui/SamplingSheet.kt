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
    /** die Position des Players jetzt (beim Öffnen vorbelegt, der Knopf "Jetzt" holt sie frisch) */
    positionMs: () -> Long,
    speed: () -> Float,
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
    // der Timestamp: vorbelegt mit der aktuellen Position, frei editierbar (m:ss oder h:mm:ss)
    var ts by remember { mutableStateOf(formatStamp(positionMs() / 1000.0)) }
    val selectedTags = remember { mutableStateListOf<String>() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)

            OutlinedTextField(ts, { ts = it }, label = { Text("Timestamp") }, singleLine = true,
                supportingText = { Text("m:ss oder h:mm:ss") },
                trailingIcon = {
                    TextButton(onClick = { ts = formatStamp(positionMs() / 1000.0) }) { Text("Jetzt") }
                })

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
                                timestamp = ts.trim().ifBlank { formatStamp(positionMs() / 1000.0) },
                                bpm = bpm, musicKey = musicKey,
                                speed = formatSpeed(speed()),
                                tags = selectedTags.joinToString(",") +
                                    (tagInput.trim().takeIf { it.isNotEmpty() }?.let { (if (selectedTags.isNotEmpty()) "," else "") + it } ?: ""),
                                notes = notes,
                                related = source,
                                url = "https://youtu.be/" + videoId,
                            )
                        )
                        onDismiss()
                    }
                }) { Text("Speichern") }
            }
        }
    }
}

internal fun formatSpeed(speed: Float): String = "${(speed * 100).toInt() / 100.0}x"

private fun newId(now: Long): String =
    "n" + now.toString(36) + Random.nextInt(0x10000, 0xFFFFF).toString(36)
