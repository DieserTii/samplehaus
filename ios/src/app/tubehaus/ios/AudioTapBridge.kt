package app.tubehaus.ios

/**
 * Implementiert in ios/app/AudioTap.swift: MTAudioProcessingTap feuert bei HLS nicht (die App
 * spielt alles als HLS), deshalb laedt die BPM-/Tonart-Erkennung die Tonsegmente ab der
 * Klick-Position als Byteranges herunter (IosAudioTap, wie HlsBridge seine Listen baut) und
 * dekodiert die zusammengesetzte Datei hier mit AVAssetReader in Mono-PCM.
 */
interface AudioTapBridge {
    /** dekodiert die lokale fMP4-Datei (Init- und Segment-Bytes) in Mono-Float-Samples */
    fun decode(file: String): AudioSnapshot?
}

/** Hier hinterlegt Swift seine Bruecke (setUpAudioTap, aufgerufen aus App.swift beim Start). */
object AudioTapBridgeHolder {
    var bridge: AudioTapBridge? = null
}

/** Mono-PCM, dekodiert aus der Ton-Datei des Videos. */
class AudioSnapshot(val samples: FloatArray, val rate: Int)
