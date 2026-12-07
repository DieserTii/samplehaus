package app.tubehaus.sampling.sync

import app.tubehaus.sampling.model.SyncPayload
import app.tubehaus.sampling.model.samplingJson
import app.tubehaus.sampling.store.SamplingMerge

/**
 * Abgleich mit der eigenen TubeHaus-Instanz.
 * Endpunkt (serverseitig zu bauen, Skizze in docs/sampling-sync-server.mjs):
 *   POST {base}/api/sampling/sync
 *     Request : SyncPayload (JSON)
 *     Response: SyncPayload (serverseitig gemerged)
 * Auth: Token-Header, wie die uebrigen TubeHaus-APIs.
 */
class ServerSyncClient(
    private val baseUrl: String,
    private val token: String,
    private val now: () -> Long,
    private val http: suspend (url: String, body: String) -> String, // plattformabhaengig
) {
    suspend fun sync(local: SyncPayload): SyncPayload {
        val pruned = local.copy(tombstones = SamplingMerge.pruneTombstones(local.tombstones, now()))
        val response = samplingJson.decodeFromString(
            SyncPayload.serializer(),
            http("$baseUrl/api/sampling/sync", samplingJson.encodeToString(SyncPayload.serializer(), pruned))
        )
        // Auch die Serverantwort lokal mergen, damit nichts kollidiert:
        val (history, tombs) = SamplingMerge.merge(pruned.history, response.history, response.tombstones)
        return SyncPayload(history, tombs)
    }
}