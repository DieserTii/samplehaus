package app.tubehaus.sampling.store

import kotlinx.serialization.Serializable

/** Die Einstellungen des Sampling-Moduls, wie die des Browser-Plugins (Vault, Ordner, Vorlage, Sync). */
@Serializable
data class SamplingSettings(
    /** der Obsidian-Vault, in den exportiert wird; leer = Obsidian-Button bleibt ausgeblendet */
    val vault: String = "",
    /** der Zielordner im Vault, wie "Sampling-Inbox" im Plugin */
    val folder: String = "Sampling-Inbox",
    /** eigene Notizvorlage mit {title} {artist} {timestamp} {bpm} {key} {speed} {source} {tags} {notes} {url} {whosampled} {date}; leer = Standard */
    val template: String = "",
    /** Basisadresse der eigenen TubeHaus-Instanz fuer den Sync, z. B. https://tube.example.de */
    val serverUrl: String = "",
    /** Sync-Token aus den Server-Einstellungen */
    val token: String = "",
)
