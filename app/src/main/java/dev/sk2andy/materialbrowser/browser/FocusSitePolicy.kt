package dev.sk2andy.materialbrowser.browser

import java.net.URI
import java.util.Locale

/** Personal focus restriction independent of configurable privacy rules. */
internal object FocusSitePolicy {
    private val domains = setOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "ytimg.com", "facebook.com", "fb.com", "fb.watch", "facebook.net", "fbcdn.net", "tradingview.com", "chess.com")

    fun isBlocked(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()
            ?.trimEnd('.')?.lowercase(Locale.ROOT) ?: return false
        return domains.any { host == it || host.endsWith("." + it) }
    }
}
