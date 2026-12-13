package dev.sk2andy.materialbrowser.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import java.net.IDN
import java.net.URI
import java.util.Base64
import java.util.Locale

/** Immutable, packaged domain policy, independent of user-configurable extensions. */
internal object FocusSitePolicy {
    private val fallback = setOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "ytimg.com", "facebook.com", "fb.com", "fb.watch", "facebook.net", "fbcdn.net", "tradingview.com", "chess.com", "eporner.com", "fpo.xxx", "pornzog.com", "porntrex.com")
    @Volatile private var loadedDomains: Set<String>? = null
    @Volatile private var loadedPage: String? = null
    @Volatile private var loadedPageUri: String? = null

    private fun domains(context: Context): Set<String> = loadedDomains ?: synchronized(this) {
        loadedDomains ?: run {
            val source = context.assets.open("focus_domains.js").bufferedReader().use { it.readText() }
            val array = JSONArray("[" + source.substringAfter('[').substringBeforeLast(']') + "]")
            val result = HashSet<String>(array.length() * 2)
            for (i in 0 until array.length()) result.add(array.getString(i))
            check(result.size >= 70000) { "Incomplete focus blocklist" }
            result.addAll(fallback)
            result.also { loadedDomains = it }
        }
    }

    private fun host(url: String): String? = runCatching {
        val raw = Uri.parse(url).host?.trimEnd('.') ?: return null
        IDN.toASCII(raw).lowercase(Locale.ROOT)
    }.getOrNull()

    fun isBlocked(context: Context, url: String): Boolean {
        var current = host(url) ?: return false
        val blocked = domains(context)
        while (true) {
            if (current in blocked) return true
            val dot = current.indexOf('.')
            if (dot < 0) return false
            current = current.substring(dot + 1)
        }
    }

    private val googleHost = Regex("(^|\\.)google\\.(com|[a-z]{2}|co\\.[a-z]{2}|com\\.[a-z]{2})$")

    fun safeSearchUrl(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        val hostname = host(url) ?: return url
        if (uri.scheme !in setOf("http", "https")) return url
        val path = uri.path.orEmpty()
        val google = googleHost.containsMatchIn(hostname)
        val duck = hostname == "duckduckgo.com" || hostname.endsWith(".duckduckgo.com")
        val bing = hostname == "bing.com" || hostname.endsWith(".bing.com")
        val brave = hostname == "search.brave.com" || hostname == "safe.search.brave.com"
        val query = uri.getQueryParameter("q") != null
        val parameter = when {
            google && (path in setOf("/search", "/images", "/webhp", "/imghp") || path == "/" && query) -> "safe" to "active"
            duck && query -> "kp" to "1"
            bing && (query || path.startsWith("/images") || path.startsWith("/videos")) -> "adlt" to "strict"
            brave && query -> "safesearch" to "strict"
            else -> return url
        }
        val items = uri.encodedQuery.orEmpty().split('&').filter { it.isNotEmpty() }
        val safe = items.filter { Uri.decode(it.substringBefore('=')).equals(parameter.first, true) }
        val required = parameter.first + "=" + parameter.second
        if (safe.size == 1 && safe[0] == required) return url
        return uri.buildUpon().encodedQuery(
            (items.filterNot { Uri.decode(it.substringBefore('=')).equals(parameter.first, true) } + required).joinToString("&")
        ).build().toString()
    }

    fun pageHtml(context: Context): String = loadedPage ?: synchronized(this) {
        loadedPage ?: context.assets.open("focus_blocked.html").bufferedReader().use { it.readText() }.also { loadedPage = it }
    }

    fun pageUri(context: Context): String = loadedPageUri ?: synchronized(this) {
        loadedPageUri ?: ("data:text/html;charset=utf-8;base64," + Base64.getEncoder().encodeToString(pageHtml(context).toByteArray(Charsets.UTF_8))).also { loadedPageUri = it }
    }

    fun navigationUrl(context: Context, url: String): String =
        if (isBlocked(context, url)) pageUri(context) else safeSearchUrl(url)
}
