//
// BPM-/Tonart-Erkennung: der Ton wird nicht live abgegriffen (MTAudioProcessingTap feuert bei HLS
// nicht, und die App spielt alles als HLS), sondern offline aus dem AAC-Format des Videos geladen.
// Der Kotlin-Teil (ios/src/.../IosAudioTap.kt) holt Init- und Segment-Byteranges ab der Klick-
// Position, genauso wie HlsBridge seine Listen baut, schreibt sie in eine Datei und dekodiert
// sie hier mit AVAssetReader in Mono-Float-Samples, wie es der Analyzer (Analyzer.kt) erwartet.

import AVFoundation
import TubeHausKit

func setUpAudioTap() {
    AudioTapBridgeHolder.shared.bridge = SamplingAudioDecoder()
}

/** die Ton-Spur synchron laden; die blockierende Variante ist ab iOS 16 veraltet, aber die Bruecke von Kotlin ist synchron, deshalb die Markierung hier, die die Warnung unterdrueckt */
@available(iOS, deprecated: 16.0)
private func audioTracks(_ asset: AVAsset) -> [AVAssetTrack] {
    asset.tracks(withMediaType: .audio)
}

/** dekodiert die vom Kotlin-Teil zusammengesetzte Ton-Datei (fMP4) in Mono-PCM */
final class SamplingAudioDecoder: AudioTapBridge {
    func decode(file: String) -> AudioSnapshot? {
        let asset = AVURLAsset(url: URL(fileURLWithPath: file))
        guard let track = audioTracks(asset).first else { return nil }
        guard let reader = try? AVAssetReader(asset: asset) else { return nil }
        // Mono-Float32, fest auf 48 kHz resampelt (Downmix und Resampling macht AVFoundation selbst);
        // die Abtastrate steht damit von vornherein fest und muss keinem CMSampleBuffer entnommen werden
        let out = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsBigEndianKey: false,
            AVNumberOfChannelsKey: 1,
            AVSampleRateKey: 48000,
        ])
        reader.add(out)
        reader.startReading()
        var samples: [Float] = []
        while let buf = out.copyNextSampleBuffer() {
            var list = AudioBufferList()
            var block: CMBlockBuffer?
            if CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
                buf,
                bufferListSizeNeededOut: nil,
                bufferListOut: &list,
                bufferListSize: MemoryLayout<AudioBufferList>.size,
                blockBufferAllocator: nil,
                blockBufferMemoryAllocator: nil,
                flags: 0,
                blockBufferOut: &block) == noErr {
                for b in UnsafeMutableAudioBufferListPointer(&list) {
                    if let d = b.mData {
                        let p = d.assumingMemoryBound(to: Float.self)
                        samples.append(contentsOf: UnsafeBufferPointer(start: p, count: Int(b.mDataByteSize) / 4))
                    }
                }
            }
        }
        guard !samples.isEmpty else { return nil }
        let fa = KotlinFloatArray(size: Int32(samples.count))
        for (i, v) in samples.enumerated() { fa.set(index: Int32(i), value: v) }
        return AudioSnapshot(samples: fa, rate: 48000)
    }
}
