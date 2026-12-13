package dev.sk2andy.materialbrowser.reader

import java.io.IOException

/** Focus uses Android system TTS instead of packaging the native neural runtime. */
internal class OfflineSpeechEngine(files: OfflineSpeechModelFiles) : LocalSpeechEngine {
    override val sampleRate = 44_100
    override fun synthesize(text: String, isCancelled: () -> Boolean): FloatArray =
        throw IOException("Use Android system voice in Candy Focus")
    override fun close() = Unit
}
