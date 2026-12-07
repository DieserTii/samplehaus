package app.tubehaus.sampling.store

import app.tubehaus.engine.Sys
import app.tubehaus.engine.readTextOrNull
import app.tubehaus.engine.writeText
import app.tubehaus.sampling.model.SyncPayload
import app.tubehaus.sampling.model.samplingJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import okio.Path

/**
 * JSON-Datei-Persistenz im Stil von data/Store.kt: liest sampling.json beim
 * Anlegen und schreibt Aenderungen debounced zurueck. Die Helfer readTextOrNull
 * und writeText kommen aus engine/Files.kt (okio, laeuft auf allen Plattformen).
 */
class SamplingFileStore(private val file: Path, scope: CoroutineScope) {

    private val initial: SyncPayload = try {
        file.readTextOrNull()?.takeIf { it.isNotBlank() }
            ?.let { samplingJson.decodeFromString(SyncPayload.serializer(), it) }
    } catch (e: Exception) {
        // eine unlesbare Datei bleibt liegen, statt sie mit nichts zu ueberschreiben
        null
    } ?: SyncPayload(emptyMap(), emptyMap())

    private val pending = MutableStateFlow<SyncPayload?>(null)

    /** ueber AppState erreichbar: app.sampling.store */
    val store = SamplingStore { payload -> pending.value = payload }

    init {
        pending.drop(1).debounce(500).onEach { p -> if (p != null) write(p) }.launchIn(scope)
    }

    fun nowMs(): Long = Sys.nowMs()

    private fun write(p: SyncPayload) = try {
        file.writeText(samplingJson.encodeToString(SyncPayload.serializer(), p))
    } catch (e: Exception) {
        // der naechste Eintrag (oder App-Start) schreibt erneut
    }
}