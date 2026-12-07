package app.tubehaus.sampling.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.tubehaus.engine.Net
import app.tubehaus.sampling.store.SamplingSettings
import app.tubehaus.sampling.sync.ServerSyncClient
import app.tubehaus.ui.AppState
import app.tubehaus.ui.tr

/** die Einstellungen des Sampling-Moduls: Obsidian (Vault, Ordner, Vorlage) und Sync (Server, Token) */
@Composable
fun SamplingSettingsSheet(app: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val current by app.sampling.settings.collectAsState()
    var vault by remember { mutableStateOf(current.vault) }
    var folder by remember { mutableStateOf(current.folder) }
    var template by remember { mutableStateOf(current.template) }
    var serverUrl by remember { mutableStateOf(current.serverUrl) }
    var token by remember { mutableStateOf(current.token) }
    var syncResult by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Sample-Einstellungen", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(vault, { vault = it }, label = { Text("Obsidian Vault") }, singleLine = true,
                supportingText = { Text("Der Name deines Vaults, wie im Browser-Plugin.") })
            OutlinedTextField(folder, { folder = it }, label = { Text("Zielordner") }, singleLine = true,
                supportingText = { Text("Standard: Sampling-Inbox") })
            OutlinedTextField(template, { template = it }, label = { Text("Notizvorlage") }, minLines = 3,
                supportingText = { Text("Leer = Standardvorlage. Platzhalter: {title} {artist} {timestamp} {bpm} {key} {speed} {source} {tags} {notes} {url} {whosampled} {date}") })
            HorizontalDivider()
            OutlinedTextField(serverUrl, { serverUrl = it }, label = { Text("Sync-Server (TubeHaus-Instanz)") }, singleLine = true,
                supportingText = { Text("z. B. https://tube.example.de - dort muss der Sampling-Endpunkt laufen.") })
            OutlinedTextField(token, { token = it }, label = { Text("Sync-Token") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    app.sampling.saveSettings(SamplingSettings(
                        vault = vault.trim(), folder = folder.trim().ifBlank { "Sampling-Inbox" },
                        template = template, serverUrl = serverUrl.trim().trimEnd('/'), token = token.trim(),
                    ))
                    onDismiss()
                }) { Text(tr("Save")) }
                OutlinedButton(enabled = serverUrl.isNotBlank(), onClick = {
                    scope.launch {
                        syncResult = try {
                            val s = app.sampling.settings.value
                            val client = ServerSyncClient(s.serverUrl, s.token, { app.sampling.nowMs() }) { url, body ->
                                Net.post(url, body, mapOf(
                                    "Content-Type" to "application/json",
                                    "X-Sample-Notes-Token" to s.token,
                                ))
                            }
                            val merged = client.sync(app.sampling.store.data.value)
                            app.sampling.store.replaceMerged(merged)
                            "Synchronisiert"
                        } catch (e: Exception) {
                            "Fehlgeschlagen: " + (e.message ?: e.toString()).take(80)
                        }
                    }
                }) { Text(tr("Sync now")) }
            }
            if (syncResult.isNotEmpty()) Text(syncResult, style = MaterialTheme.typography.bodySmall)
        }
    }
}
