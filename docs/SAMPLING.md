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
| sampling-sync-server/ | Lauffaehiger Sync-Server (Node, Docker): POST /api/sampling/sync |

Die Erweiterungsseite (sync-server.js) liegt im Repo DieserTii/sample-notes, Branch SampleHaus.
Wichtig: Die ID-Bildungsformel fuer Altdaten (cyrb53 in sync.js) ist eingefroren
und darf beim Port nicht veraendert werden.

Verdrahtet: SamplingFileStore haengt in AppState (app.sampling, sampling.json im
Datenordner), der WatchScreen zeigt das SamplingPanel mit dem Erfassungsformular
(SamplingSheet) unter dem Video, ObsidianExport nutzt Platform.openExternal
(kein expect/actual noetig).

Obsidian-Export: Einzel-Export je Notiz (Panel-Zeile und "Save to Obsidian" im
Formular) und Batch "Alle -> Obsidian" im Panel-Kopf: alle noch nicht gesendeten
Eintraege aller Songs, pro Eintrag eine eigene obsidian://advanced-uri mit
mode=append&createIfNotExists=true (kurze Links, damit das OS-Protokoll sie
uebergeben kann), 300 ms Abstand, danach markiert via SamplingStore.markObsidianSent
(inObsidian inkl. tombstone-sync-kompatiblem updatedAt). Vault/Ordner/Vorlage
kommen aus den Settings (Sample-Einstellungen; leerer Ordner = Sampling-Inbox).

Erledigt: Sync-Client der App, Sync-Server (sampling-sync-server/), Server-Sync
in der Erweiterung (Branch SampleHaus von DieserTii/sample-notes), Dopeness-Ratings
mit Sync, Obsidian-Einzel- und Batch-Export, Diagnoseprotokoll (AppLog, [welle]/[audio]/[sync]).