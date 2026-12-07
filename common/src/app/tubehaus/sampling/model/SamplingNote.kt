package app.tubehaus.sampling.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Ein Eintrag im Sample-Notes-Format (kanonisch laut sync.js der Browser-Erweiterung).
 * Feldreihenfolge und -namen sind fix, damit App und Erweiterung identisch serialisieren.
 */
@Serializable
data class SamplingNote(
    val id: String,
    val createdAt: Long,          // ms epoch
    val updatedAt: Long,          // ms epoch
    val inObsidian: Boolean = false,
    // ENTRY_STRING_FIELDS der Erweiterung:
    val title: String = "",
    val timestamp: String = "",   // "mm:ss" bzw. "h:mm:ss"
    val bpm: String = "",
    val musicKey: String = "",    // "8A" oder "Am", je nach keyFormat
    val speed: String = "",
    val tags: String = "",        // kommagetrennt, wie in der Erweiterung
    val notes: String = "",
    val related: String = "",     // Quell-Dienst
    val source: String = "",
    val url: String = "",
    val dateTime: String = "",    // Legacy-Anzeigeformat, bleibt fuer Kompatibilitaet
) {
    /** Song-Schluessel wie in shared.js: pro Quelle + Video stabil. */
    val songKey: String get() = "$source|$url"
}

@Serializable
data class Tombstone(val id: String, val at: Long)

/** Vom Server/von der Sync-Datei gelesenes oder geschriebenes Paket. */
@Serializable
data class SyncPayload(
    @SerialName("history") val history: Map<String, List<SamplingNote>>,
    @SerialName("tombstones") val tombstones: Map<String, Long>,
)

val samplingJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}