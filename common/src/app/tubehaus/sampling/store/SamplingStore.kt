package app.tubehaus.sampling.store

import app.tubehaus.sampling.model.SamplingNote
import app.tubehaus.sampling.model.SyncPayload
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Lokale Haltung der Notizen. Die Persistenz wird als Lambda injiziert
 * (SamplingFileStore); die API bleibt gleich.
 */
class SamplingStore(private val persist: suspend (SyncPayload) -> Unit) {

    private val _data = MutableStateFlow(SyncPayload(emptyMap(), emptyMap()))
    val data get() = _data

    fun load(payload: SyncPayload) {
        _data.value = payload
    }

    fun notesFor(songKey: String): List<SamplingNote> =
        _data.value.history[songKey].orEmpty()

    /** die zehn meistgenutzten Tags, fuer die Chips im SamplingSheet */
    fun topTags(limit: Int = 10): List<String> =
        _data.value.history.values.asSequence().flatten()
            .flatMap { n -> n.tags.split(',', ' ') }
            .map { it.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it.lowercase() }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit).map { it.key }

    suspend fun upsert(note: SamplingNote) {
        val current = _data.value
        val list = current.history[note.songKey].orEmpty().filterNot { it.id == note.id }
        val merged = current.copy(
            history = current.history + (note.songKey to (list + note).sortedBy { it.createdAt })
        )
        apply(merged)
    }

    suspend fun delete(note: SamplingNote, now: Long) {
        val (history, tombs) = SamplingMerge.delete(
            _data.value.history, _data.value.tombstones, note, now
        )
        apply(_data.value.copy(history = history, tombstones = tombs))
    }

    suspend fun replaceMerged(incoming: SyncPayload) {
        val (history, tombs) = SamplingMerge.merge(
            _data.value.history, incoming.history, incoming.tombstones
        )
        apply(_data.value.copy(history = history, tombstones = tombs))
    }

    private suspend fun apply(next: SyncPayload) {
        _data.value = next
        persist(next)
    }
}