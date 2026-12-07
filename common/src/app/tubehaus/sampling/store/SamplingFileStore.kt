package app.tubehaus.sampling.store

import app.tubehaus.sampling.model.SyncPayload
import app.tubehaus.sampling.model.samplingJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.CoroutineScope

/**
 * JSON-Datei-Persistenz im Stil von data/Store.kt: schreibt das SyncPayload
 * debounced in eine Datei und liest es beim Start zurueck.
 *
 * Die eigentliche Datei-IO (readText/writeText) kommt aus dem Plattformteil:
 * entweder ueber die expect/actual-Helfer der App oder ueber denselben Pfad,
 * den data/Store.kt fuer seine Personen-Dateien nutzt (TODO beim Einhaengen).
 */
class SamplingFileStore(
    private val scope: CoroutineScope,
    private val readFile: suspend () -> String?,
    private val writeFile: suspend (String) -> Unit,
) {
    val store = SamplingStore { /* ersetzt weiter unten */ }
    private var dirty = true

    suspend fun load(): SamplingStore {
        val text = readFile()
        val payload = if (text.isNullOrBlank()) SyncPayload(emptyMap(), emptyMap())
        else samplingJson.decodeFromString(SyncPayload.serializer(), text)
        store.load(payload)
        return store
    }

    /** Debounced Speichern im Stil von Store.kt. */
    fun startAutoSave() {
        store.data
            .drop(1)
            .debounce(500)
            .onEach { dirty = true; writeIfDirty() }
            .launchIn(scope)
    }

    private suspend fun writeIfDirty() {
        if (!dirty) return
        dirty = false
        writeFile(samplingJson.encodeToString(SyncPayload.serializer(), store.data.value))
    }
}