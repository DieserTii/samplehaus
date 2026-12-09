# Sampling-Modul (SampleHaus, Phase 1)

Sample-Notes-Funktionen (Notizen, Tags, Vorlagen, Tombstone-Sync, Obsidian-Export)
als Module fuer die TubeHaus-App. Basis: ios-app-Branch, AGPL-3.0.

| Datei | Zweck |
|---|---|
| common/src/app/tubehaus/sampling/model/SamplingNote.kt | Datenmodell, kanonisches Format wie sync.js der Erweiterung |
| common/src/app/tubehaus/sampling/store/SamplingMerge.kt | Merge-Regeln aus sync.js (kommutativ, Tombstones) |
| common/src/app/tubehaus/sampling/store/SamplingStore.kt | lokaler State + Persistenz-Hook |
| common/src/app/tubehaus/sampling/store/SamplingFileStore.kt | JSON-Datei-Persistenz im Stil von data/Store.kt |
| common/src/app/tubehaus/sampling/sync/ServerSyncClient.kt | Sync mit der eigenen TubeHaus-Instanz |
| common/src/app/tubehaus/sampling/sync/ObsidianExport.kt | Export via obsidian://advanced-uri |
| common/src/app/tubehaus/sampling/ui/SamplingSheet.kt | Compose-Sheet fuer den WatchScreen |
| docs/sampling-sync-server.mjs | Skizze Server-Endpunkt POST /api/sampling/sync |

Die Erweiterungsseite (sync-server.js) liegt im Repo DieserTii/sample-notes, Branch SampleHaus.
Wichtig: Die ID-Bildungsformel fuer Altdaten (cyrb53 in sync.js) ist eingefroren
und darf beim Port nicht veraendert werden.

Verdrahtet: SamplingFileStore haengt in AppState (app.sampling, sampling.json im
Datenordner), der WatchScreen hat einen Sample-Chip mit SamplingSheet,
ObsidianExport nutzt Platform.openExternal (kein expect/actual noetig).

Verdrahtet: SamplingFileStore haengt in AppState (app.sampling, sampling.json im Datenordner), der WatchScreen hat einen Sample-Chip mit SamplingSheet.
Obsidian-Export: Einzel-Button ("Obsidian") und Batch ("Alle \u2192 Obsidian") im Sheet \u2014 pro Note eine eigene obsidian://advanced-uri mit mode=append&createIfNotExists=true (kurze Links, damit das OS-Protokoll sie uebergeben kann). Vault/Ordner kommen aus den Settings (obsidianVault/obsidianFolder, UI unter Integrations \u2192 SampleHaus; leerer Vault = zuletzt genutzter). Gesendete Notes werden ueber inObsidian markiert (SamplingStore.markObsidianSent), inkl. Tombstone-Sync-kompatiblem updatedAt.

Noch offen: Kompilieren und testen (Gradle-Build), Sync-Endpunkt am Server (Skizze in docs/sampling-sync-server.mjs) und sync-server.js in der Erweiterung aktivieren.