package dev.sk2andy.materialbrowser.reader

import java.io.File
import java.io.IOException

/** Compatibility for stored reader settings; no native speech engine is bundled. */
internal class PocketSpeechEngine(directory: File, voice: String) : LocalSpeechEngine {
    override val sampleRate = 24_000
    override fun synthesize(text: String, isCancelled: () -> Boolean): FloatArray =
        throw IOException("Use Android system voice in Candy Focus")
    override fun close() = Unit
}
