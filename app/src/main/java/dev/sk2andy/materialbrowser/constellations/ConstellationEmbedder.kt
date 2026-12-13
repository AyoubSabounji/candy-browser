package dev.sk2andy.materialbrowser.constellations

import android.content.Context

/** Retained compatibility surface for saved data; Focus omits optional neural indexing. */
internal class ConstellationEmbedder(context: Context) : AutoCloseable {
    fun isModelReady(): Boolean = false
    fun downloadModel(onProgress: (Float) -> Unit): Boolean = false
    fun embed(title: String, text: String): List<Float>? = null
    override fun close() = Unit
    companion object { const val EMBEDDING_DIMENSIONS = 512 }
}
