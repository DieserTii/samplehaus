package app.tubehaus.ios

import app.tubehaus.engine.Net
import app.tubehaus.engine.ServerVideo
import app.tubehaus.engine.Stream
import app.tubehaus.engine.originalFirst
import app.tubehaus.ui.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.Foundation.NSData
import platform.Foundation.NSFileHandle
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create

/** ein Stueck Ton: wo es in der Datei liegt, wie gross es ist, wie lange es spielt */
private class Piece(val at: Long, val size: Long, val seconds: Double)

/** Index (sidx) und Init-Segment eines Formats: solange das Video laeuft, aendern sie sich nicht */
private class FormatIndex(val url: String, val init: ByteArray, val pieces: List<Piece>, val seconds: Double)

/**
 * Der Ton fuer die BPM-/Tonart-Erkennung des Sampling-Moduls (und die Waveform). Live abgreifen
 * geht bei HLS nicht (MTAudioProcessingTap feuert nur bei Dateien, die App spielt aber alles als
 * HLS), deshalb wird das AAC-Format des Videos offline gelesen: der Index (sidx) sagt, wo jedes
 * Segment liegt und wie lange es spielt (genau wie in HlsBridge.media). Lange Videos haben
 * allerdings keinen flachen Index: der sidx-Kasten endet in einem Verweis auf den naechsten
 * (reference_type 1); ohne die Kette mitzulesen fand die Analyse hinter dessen Ende kein Ton
 * mehr und brach an fester Stelle ab. Die Segmente ab der Klick-Position liegen direkt
 * hintereinander und werden als EIN Byterange geladen; Index und Init-Segment werden pro Format
 * nur einmal geholt.
 *
 * Jeder Fehlschlag landet mit Grund in [lastError] (fuer die Anzeige), statt nur null zu liefern.
 */
object IosAudioTap {

    /** das zuletzt geladene Index+Init: ein Video wird zur Zeit analysiert, ein Platz reicht */
    private var index: FormatIndex? = null

    /** Grund des letzten Fehlschlags ("" = kein Versuch oder gelungen); die Anzeige zeigt ihn */
    var lastError: String = ""
        private set

    /** ein Grund von ausserhalb (etwa: der Player hat keinen Stream), bevor extract nicht lief */
    fun note(reason: String) { lastError = reason }

    /** [seconds] Mono-PCM ab [positionMs] aus [s]; onProgress meldet die schon geladenen Sekunden */
    suspend fun extract(s: Stream, positionMs: Long, seconds: Int, onProgress: (Int) -> Unit): AudioSnapshot? {
        lastError = ""
        try {
            // das beste AAC der Spur, die auch der Player nimmt: Original-Sprache, sonst die Standard-Spur
            val formats = originalFirst(
                s.audio.filter { it.mime == "audio/mp4" && it.codecs.startsWith("mp4a") && !it.drc && it.initRange != null && it.indexRange != null }
            ).groupBy { it.audioTrack ?: "" }.values.map { same -> same.maxBy { it.bitrate } }
            val f = formats.firstOrNull { it.audioContent == "original" }
                ?: formats.firstOrNull { it.audioDefault }
                ?: formats.firstOrNull()
            if (f == null) {
                lastError = "kein Audio-Format mit Index"
                AppLog.log("audio", "kein Audio-Format mit Index (${s.audio.size} Audio-Formate insgesamt)")
                return null
            }
            AppLog.log("audio", "Format itag ${f.itag}, ${f.bitrate} bps, Track ${f.audioTrackName ?: f.audioTrack ?: "-"}, ${formats.size} Kandidaten")
            val auth = ServerVideo.authFor(f.url)
            fun ranges(first: Long, last: Long): Map<String, String> =
                if (auth == null) mapOf("Range" to "bytes=$first-$last")
                else mapOf("Range" to "bytes=$first-$last", "Authorization" to auth)

            // Index (sidx, samt Kette) und Init-Segment nur einmal je Format-URL
            if (index?.url != f.url) {
                val idx = f.indexRange!!
                val (status, box) = Net.bytes(f.url, ranges(idx.first, idx.last))
                if (status !in 200..299) {
                    lastError = "Index: HTTP $status"
                    AppLog.log("audio", "Index-Download: HTTP $status (Range ${idx.first}-${idx.last})")
                    return null
                }
                val walked = walk(f.url, { a, b -> ranges(a, b) }, box, idx.first, 0) ?: return null
                val pieces = walked.first
                if (pieces.isEmpty()) {
                    lastError = "Index ohne Ton-Stuecke"
                    AppLog.log("audio", "sidx gelesen, aber keine Ton-Stuecke darin")
                    return null
                }
                AppLog.log("audio", "Index: ${pieces.size} Stuecke, ${mmss(pieces.sumOf { it.seconds })} Ton")
                val init = f.initRange!!
                val (hstatus, initBytes) = Net.bytes(f.url, ranges(init.first, init.last))
                if (hstatus !in 200..299) {
                    lastError = "Init-Segment: HTTP $hstatus"
                    return null
                }
                index = FormatIndex(f.url, initBytes, pieces, pieces.sumOf { it.seconds })
            }
            val ix = index!!

            // die Segmente, die [positionMs, positionMs + seconds] ueberlappen: ein Bereich, eine Anfrage
            val startSec = positionMs / 1000.0
            var first = -1L
            var total = 0L
            var secs = 0.0
            var t = 0.0
            for (p in ix.pieces) {
                if (t + p.seconds > startSec && t < startSec + seconds) {
                    if (first < 0L) first = p.at
                    total += p.size
                    secs += p.seconds
                }
                t += p.seconds
                if (t >= startSec + seconds) break
            }
            if (first < 0L || total <= 0L) {
                lastError = "kein Audio bei ${mmss(startSec)}, der Index endet bei ${mmss(ix.seconds)}"
                AppLog.log("audio", lastError)
                return null
            }

            // der eine Byterange ueber alle noetigen Segmente; die Laenge muss genau stimmen
            val (st, bytes) = Net.bytes(f.url, ranges(first, first + total - 1))
            if (st !in 200..299) {
                lastError = "Segment: HTTP $st"
                AppLog.log("audio", "Segment-Download: HTTP $st (Range $first-${first + total - 1}, ${total / 1024} KB)")
                return null
            }
            if (bytes.size.toLong() != total) {
                lastError = "Segment: ${bytes.size / 1024} KB statt ${total / 1024} KB"
                AppLog.log("audio", lastError)
                return null
            }
            onProgress(secs.toInt().coerceAtMost(seconds))

            // die Datei schreiben und von Swift dekodieren lassen
            return withContext(Dispatchers.Default) {
                val all = Buffer()
                all.write(ix.init)
                all.write(bytes)
                val file = (NSTemporaryDirectory() + "sampling-audio.m4a").toPath()
                FileSystem.SYSTEM.write(file) { write(all, all.size) }
                val snap = AudioTapBridgeHolder.bridge?.decode(file.toString())
                if (snap == null) {
                    lastError = "Dekodierung fehlgeschlagen"
                    AppLog.log("audio", "Dekodierung fehlgeschlagen (${total / 1024} KB, Bridge ${if (AudioTapBridgeHolder.bridge == null) "fehlt" else "da"})")
                } else {
                    AppLog.log("audio", "Stueck ${mmss(startSec)}-${mmss(startSec + secs)} dekodiert: ${snap.samples.size} Samples, ${snap.rate} Hz")
                }
                snap
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = "Netz: " + (e.message ?: e.toString())
            AppLog.log("audio", lastError)
            return null
        }
    }

    /**
     * WAV-Export: [seconds] Sekunden ab [startMs] aus [s] als 16-Bit-Mono-WAV nach [destPath].
     * Dekodiert in Bloecken (je 120 s) wie extract() — so bleibt der Speicher klein und der
     * Fortschritt sichtbar (onProgress: schon geschriebene Sekunden) — und schreibt die Samples
     * sofort in die Datei; die Laengen im WAV-Kopf werden am Ende gepatcht. Das Ton-Ende vor
     * [seconds] endet den Export frueh (was da ist, ist der Export), nur ein ganz leerer Export
     * scheitert (lastError).
     */
    suspend fun exportWav(s: Stream, startMs: Long, seconds: Int, destPath: String, onProgress: (Int) -> Unit): Boolean {
        lastError = ""
        try {
            val out = destPath.toPath()
            out.parent?.let { FileSystem.SYSTEM.createDirectories(it) }
            var rate = -1
            var dataBytes = 0L
            var done = 0
            val blockLen = 120
            // die Datei mit dem 44-Byte-Kopf anlegen (Rate noch offen, wird am Ende gepatcht)
            FileSystem.SYSTEM.write(out) { write(wavHeader(44100), 0, 44) }
            val handle = NSFileHandle.fileHandleForUpdatingAtPath(destPath)
            if (handle == null) {
                lastError = "Zieldatei nicht schreibbar"
                AppLog.log("audio", lastError)
                return false
            }
            try {
                val ok = withContext(Dispatchers.Default) {
                    var at = startMs
                    while (done < seconds) {
                        val len = minOf(blockLen, seconds - done)
                        val snap = extract(s, at, len) { }
                        if (snap == null) {
                            if (dataBytes > 0L) break // Ton-Ende erreicht: was da ist, ist der Export
                            return@withContext false  // lastError hat extract() gesetzt
                        }
                        if (rate <= 0) rate = snap.rate
                        val bytes = wavBytes(snap.samples)
                        handle.seekToEndOfFile()
                        handle.writeData(bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) })
                        dataBytes += bytes.size
                        done += len
                        at += len * 1000L
                        onProgress(done.coerceAtMost(seconds))
                    }
                    if (dataBytes == 0L) {
                        lastError = "kein Ton dekodiert"
                        return@withContext false
                    }
                    // die echten Laengen in den Kopf schreiben (RIFF-, Rate- und Daten-Felder)
                    fun le32(v: Long): ByteArray = byteArrayOf(
                        (v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(),
                        ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())
                    fun put(at: ULong, b: ByteArray) {
                        handle.seek(toFileOffset = at)
                        handle.writeData(b.usePinned { NSData.create(bytes = it.addressOf(0), length = b.size.toULong()) })
                    }
                    put(4uL, le32(36 + dataBytes))
                    put(24uL, le32(rate.toLong()))
                    put(28uL, le32(rate.toLong() * 2))
                    put(40uL, le32(dataBytes))
                    AppLog.log("audio", "WAV geschrieben: ${dataBytes / 1024} KB, ${rate} Hz, ${mmss(done.toDouble())}")
                    true
                }
                return ok
            } finally {
                handle.closeFile()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = "Export: " + (e.message ?: e.toString())
            AppLog.log("audio", lastError)
            return false
        }
    }

    /** 44-Byte-WAV-Kopf: PCM, 16-Bit, Mono, [rate] (die Laengen-Felder werden spaeter gepatcht) */
    private fun wavHeader(rate: Int): ByteArray {
        fun le32(v: Long) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(), ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())
        fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())
        val h = ByteArray(44)
        "RIFF".toByteArray().copyInto(h, 0)
        le32(0).copyInto(h, 4)                       // Groesse: wird gepatcht
        "WAVE".toByteArray().copyInto(h, 8)
        "fmt ".toByteArray().copyInto(h, 12)
        le32(16).copyInto(h, 16)
        le16(1).copyInto(h, 20)                       // PCM
        le16(1).copyInto(h, 22)                       // Mono
        le32(rate.toLong()).copyInto(h, 24)
        le32(rate.toLong() * 2).copyInto(h, 28)       // byte rate
        le16(2).copyInto(h, 32)                       // Block-Align
        le16(16).copyInto(h, 34)                      // Bits
        "data".toByteArray().copyInto(h, 36)
        le32(0).copyInto(h, 40)                       // Datenlaenge: wird gepatcht
        return h
    }

    /** Mono-Float-Samples als 16-Bit-PCM (Little Endian, begrenzt auf [-1, 1]) */
    private fun wavBytes(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        var i = 0
        for (x in samples) {
            val v = (x.coerceIn(-1f, 1f) * 32767f).toInt()
            out[i++] = (v and 0xff).toByte()
            out[i++] = ((v shr 8) and 0xff).toByte()
        }
        return out
    }

    /** die Verweise eines sidx-Kastens: (verschachtelt?, Groesse, Dauer) und wo der erste liegt (relativ zum Kasten) */
    private class Refs(val refs: List<Triple<Boolean, Long, Double>>, val firstAt: Long)

    /** der Kasten [b] ohne seinen Kopf: version 0 zaehlt 32-bit, version 1 64-bit */
    private fun parseSidx(b: ByteArray): Refs {
        fun u(at: Int, n: Int): Long {
            var v = 0L
            for (i in 0 until n) v = (v shl 8) or (b[at + i].toLong() and 0xff)
            return v
        }
        val i = (4 until b.size - 4).firstOrNull {
            b[it] == 's'.code.toByte() && b[it + 1] == 'i'.code.toByte() && b[it + 2] == 'd'.code.toByte() && b[it + 3] == 'x'.code.toByte()
        } ?: error("no sidx box")
        val boxEnd = i - 4 + u(i - 4, 4)
        var p = i + 4
        val wide = if (b[p].toInt() == 0) 4 else 8
        p += 8
        val scale = u(p, 4).toDouble(); p += 4
        p += wide
        val first = u(p, wide); p += wide
        p += 2
        val count = u(p, 2).toInt(); p += 2
        val refs = (0 until count).map { k ->
            val at = p + k * 12
            val v = u(at, 4)
            Triple((v shr 31) == 1L, v and 0x7FFFFFFF, u(at + 4, 4) / scale)
        }
        return Refs(refs, boxEnd + first)
    }

    /**
     * alle Ton-Stuecke hinter einem sidx-Kasten ([box] = seine Bytes, [boxStart] = seine Position
     * in der Datei): mediale Verweise direkt, verschachtelte (reference_type 1) als weiteren
     * Kasten, der extra geladen und ebenso ausgewertet wird. Zurueck: die Stuecke und die
     * Dateiposition dahinter.
     */
    private suspend fun walk(url: String, headers: (Long, Long) -> Map<String, String>, box: ByteArray, boxStart: Long, depth: Int): Pair<List<Piece>, Long>? {
        val r = try {
            parseSidx(box)
        } catch (e: Exception) {
            lastError = "Index unlesbar (${e.message})"
            AppLog.log("audio", lastError)
            return null
        }
        var at = boxStart + r.firstAt
        val out = ArrayList<Piece>()
        var chained = 0
        for ((nested, size, secs) in r.refs) {
            if (size <= 0L) continue
            if (!nested) {
                out.add(Piece(at, size, secs))
                at += size
            } else if (depth < 8) {
                chained++
                val (st, child) = Net.bytes(url, headers(at, at + size - 1))
                if (st !in 200..299 || child.size.toLong() != size) {
                    lastError = "Index-Kette: HTTP $st"
                    AppLog.log("audio", "Index-Kette: HTTP $st bei Tiefe $depth, ${child.size} statt $size Bytes")
                    return null
                }
                val sub = walk(url, headers, child, at, depth + 1) ?: return null
                out.addAll(sub.first)
                at = sub.second
            } else {
                lastError = "Index zu tief verschachtelt"
                AppLog.log("audio", lastError)
                return null
            }
        }
        if (depth > 0 || chained > 0) AppLog.log("audio", "sidx Ebene $depth: ${out.size} Stuecke, $chained Folgekaesten")
        return out to at
    }

    /** 195:43 statt 11743 Sekunden */
    private fun mmss(t: Double): String {
        val s = t.toInt().coerceAtLeast(0)
        return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0')
    }
}
