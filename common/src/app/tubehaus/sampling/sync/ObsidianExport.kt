package app.tubehaus.sampling.sync

import app.tubehaus.sampling.model.SamplingNote

class ObsidianExporter(
    /** wie die Plattform externe Adressen oeffnet: app.platform::openExternal */
    private val open: (String) -> Unit,
    private val vault: String,
    private val folder: String = "Sampling-Inbox",
    private val template: String = DEFAULT_TEMPLATE,
) {
    fun render(note: SamplingNote): String {
        var out = template
        for ((ph, value) in placeholders(note)) out = out.replace(ph, value)
        return out.lineSequence()
            .filter { line -> line.contains("::") || line.isNotBlank() }
            .joinToString("\n")
    }

    private fun placeholders(n: SamplingNote) = mapOf(
        "{title}" to n.title, "{artist}" to "",        // artist: Feld der Erweiterung pruefen
        "{timestamp}" to n.timestamp, "{bpm}" to n.bpm,
        "{key}" to n.musicKey, "{speed}" to n.speed,
        "{source}" to n.related, "{tags}" to n.tags,
        "{notes}" to n.notes, "{url}" to n.url,
        "{date}" to n.dateTime,
        "{whosampled}" to "https://www.whosampled.com/search/tracks/?q=${n.title}",
    )

    fun uriFor(note: SamplingNote, fileName: String): String {
        val body = percentEncode(render(note))
        return "obsidian://advanced-uri?vault=${percentEncode(vault)}" +
            "&filepath=${percentEncode("$folder/$fileName")}&mode=append&createIfNotExists=true&data=$body"
    }

    fun export(note: SamplingNote, fileName: String) {
        open(uriFor(note, fileName))
    }

    /** Common-Main-kompatibles Percent-Encoding (kein java.net im Common-Code) */
    private fun percentEncode(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            if (c in 0x30..0x39 || c in 0x41..0x5A || c in 0x61..0x7A ||
                c == 0x2D || c == 0x5F || c == 0x2E || c == 0x7E
            ) append(c.toChar())
            else {
                append('%')
                append((c shr 4).toString(16).uppercase())
                append((c and 0xF).toString(16).uppercase())
            }
        }
    }

    companion object {
        /** Dateiname wie in der Erweiterung (shared.js safeFileName), inkl. .md */
        fun safeFileName(title: String): String {
            val cleaned = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimEnd('.').take(80)
            return cleaned.ifEmpty { "note" } + ".md"
        }

        const val DEFAULT_TEMPLATE =
            "# {title}\n\n- Quelle: {source} - {timestamp} - {speed}\n- BPM: {bpm} - Tonart: {key}\n- [WhoSampled]({whosampled})\n\n{notes}\n\n{tags}\n\n---\n[bpm:: {bpm}]\n[key:: {key}]\n[url:: {url}]"
    }
}