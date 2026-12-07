package app.tubehaus.sampling.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import app.tubehaus.sampling.model.SamplingNote
import app.tubehaus.sampling.sync.ObsidianExporter
import app.tubehaus.ui.AppState
import app.tubehaus.ui.tr

/** der Song-Schluessel, unter dem die Notizen dieses Videos liegen (wie beim Anlegen im SamplingSheet) */
internal fun sampleSongKey(videoId: String): String = "tubehaus|https://youtu.be/" + videoId

/** "1:23" oder "1:02:03" -> Sekunden; null wenn unlesbar */
internal fun parseTimestamp(s: String): Double? {
    val parts = s.trim().split(":")
    if (parts.isEmpty() || parts.size > 3) return null
    var t = 0.0
    for (p in parts) {
        val v = p.toDoubleOrNull() ?: return null
        if (v < 0) return null
        t = t * 60 + v
    }
    return t
}

internal fun formatStamp(sec: Double): String {
    val s = sec.toInt(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    val pad = { n: Int -> if (n < 10) "0$n" else "$n" }
    return if (h > 0) "$h:" + pad(m) + ":" + pad(r) else "$m:" + pad(r)
}

/**
 * Die Samples direkt unter dem Video (anstelle der Kommentare): alle Notizen zu diesem Song
 * chronologisch auf der Zeitachse, antippbar zum Springen, bearbeitbar und loeschbar.
 */
@Composable
fun SamplingPanel(app: AppState, videoId: String, title: String) {
    val scope = rememberCoroutineScope()
    val payload by app.sampling.store.data.collectAsState()
    val settings by app.sampling.settings.collectAsState()
    // chronologisch auf der Zeitachse des Songs; ohne Timestamp nach dem Erfassungszeitpunkt
    val notes = payload.history[sampleSongKey(videoId)].orEmpty()
        .sortedWith(compareBy({ parseTimestamp(it.timestamp) ?: -1.0 }, { it.createdAt }))

    var newOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<SamplingNote?>(null) }
    var confirmDelete by remember { mutableStateOf<SamplingNote?>(null) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Samples") + if (notes.isNotEmpty()) " (${notes.size})" else "",
                 fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { settingsOpen = true }) { Text(tr("Settings")) }
            Button(onClick = { newOpen = true }, modifier = Modifier.padding(start = 8.dp)) {
                Text(tr("New note"))
            }
        }
        if (notes.isEmpty()) {
            Text(tr("No samples yet"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                 modifier = Modifier.padding(top = 4.dp))
        }
        for (n in notes) {
            NoteRow(
                n = n,
                canObsidian = settings.vault.isNotBlank(),
                onSeek = { sec -> app.player.seekTo((sec * 1000).toLong()) },
                onObsidian = {
                    ObsidianExporter(
                        app.platform::openExternal, settings.vault, settings.folder,
                        settings.template.ifBlank { ObsidianExporter.DEFAULT_TEMPLATE },
                    ).export(n, fileNameOf(n))
                },
                onEdit = { edit = n },
                onDelete = { confirmDelete = n },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
        }
    }

    if (newOpen) SamplingSheet(
        store = app.sampling.store,
        videoId = videoId,
        source = "tubehaus",
        title = title,
        positionMs = { app.player.state.value.positionMs },
        speed = { app.player.state.value.speed },
        topTags = app.sampling.store.topTags(),
        nowMillis = { app.sampling.nowMs() },
        onDismiss = { newOpen = false },
    )
    edit?.let { n ->
        EditNoteDialog(
            n = n,
            topTags = app.sampling.store.topTags(),
            nowMillis = { app.sampling.nowMs() },
            onSave = { changed ->
                scope.launch {
                    app.sampling.store.upsert(changed)
                    edit = null
                }
            },
            onCancel = { edit = null },
        )
    }
    confirmDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(tr("Delete note")) },
            text = { Text(tr("This sample note is deleted on this device and, via sync, everywhere.")) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.sampling.store.delete(n, app.sampling.nowMs())
                        confirmDelete = null
                    }
                }) { Text(tr("Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("Cancel")) } },
        )
    }
    if (settingsOpen) SamplingSettingsSheet(app, onDismiss = { settingsOpen = false })
}

@Composable
private fun NoteRow(
    n: SamplingNote,
    canObsidian: Boolean,
    onSeek: (Double) -> Unit,
    onObsidian: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // der Timestamp springt dorthin, gros genug zum Antippen
            Text(formatStamp(parseTimestamp(n.timestamp) ?: 0.0),
                 color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                 modifier = Modifier.clickable(onClick = { parseTimestamp(n.timestamp)?.let(onSeek) }))
            if (n.bpm.isNotBlank()) Text("  ·  ${n.bpm} BPM", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (n.musicKey.isNotBlank()) Text("  ·  ${n.musicKey}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (n.speed.isNotBlank() && n.speed != "1x") Text("  ·  ${n.speed}", fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            if (canObsidian) TextButton(onClick = onObsidian) { Text(tr("Obsidian")) }
            TextButton(onClick = onEdit) { Text(tr("Edit")) }
            TextButton(onClick = onDelete) { Text(tr("Delete")) }
        }
        if (n.tags.isNotBlank()) Text(n.tags, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary,
             modifier = Modifier.padding(top = 2.dp))
        if (n.notes.isNotBlank()) Text(n.notes, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        if (n.dateTime.isNotBlank()) Text(n.dateTime, fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** eine Notiz bearbeiten: Timestamp, Tags, BPM, Tonart, Text */
@Composable
private fun EditNoteDialog(
    n: SamplingNote,
    topTags: List<String>,
    nowMillis: () -> Long,
    onSave: (SamplingNote) -> Unit,
    onCancel: () -> Unit,
) {
    var ts by remember { mutableStateOf(n.timestamp) }
    var tags by remember { mutableStateOf(n.tags) }
    var bpm by remember { mutableStateOf(n.bpm) }
    var musicKey by remember { mutableStateOf(n.musicKey) }
    var notes by remember { mutableStateOf(n.notes) }
    val selected = remember { mutableStateListOf<String>().also { addAll(n.tags.split(',').map(String::trim).filter(String::isNotEmpty)) } }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(tr("Edit note")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ts, { ts = it }, label = { Text(tr("Timestamp")) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (tag in topTags.filter { it.startsWith(tags, true) }.take(8)) {
                        FilterChip(
                            selected = tag in selected,
                            onClick = {
                                if (tag in selected) { selected.remove(tag); tags = selected.joinToString(",") }
                                else { selected.add(tag); tags = selected.joinToString(",") }
                            },
                            label = { Text(tag) },
                        )
                    }
                }
                OutlinedTextField(tags, {
                    tags = it
                    selected.clear()
                    selected.addAll(it.split(',').map(String::trim).filter(String::isNotEmpty))
                }, label = { Text(tr("Tags")) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(bpm, { bpm = it }, label = { Text("BPM") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(musicKey, { musicKey = it }, label = { Text(tr("Key")) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(notes, { notes = it }, label = { Text(tr("Note")) }, minLines = 3)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(n.copy(
                    timestamp = ts.trim(), tags = tags.trim(), bpm = bpm.trim(),
                    musicKey = musicKey.trim(), notes = notes.trim(),
                    updatedAt = nowMillis(),
                ))
            }) { Text(tr("Save")) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr("Cancel")) } },
    )
}

/** der Dateiname im Vault: Titel gesaeubert, plus Timestamp zum Eindeutigmachen */
private fun fileNameOf(n: SamplingNote): String =
    (n.title.ifBlank { "Sample" }).replace(Regex("""[\\/:*?"<>|#%]"""), "").trim().take(50) +
        " - " + (parseTimestamp(n.timestamp)?.let { formatStamp(it) } ?: n.timestamp).replace(":", ".")
