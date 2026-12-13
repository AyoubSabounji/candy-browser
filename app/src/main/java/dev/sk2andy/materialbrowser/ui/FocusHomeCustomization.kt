package dev.sk2andy.materialbrowser.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.sk2andy.materialbrowser.data.FavoriteEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal object FocusHomeIcons {
    private fun file(context: Context, profile: String, url: String): File {
        val id = MessageDigest.getInstance("SHA-256").digest((profile + "\u0000" + url).toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(File(context.filesDir, "focus_shortcut_icons"), "$id.png")
    }
    fun read(context: Context, profile: String, urls: List<String>): Map<String, Bitmap> =
        urls.distinct().take(200).mapNotNull { url ->
            val path = file(context, profile, url)
            if (!path.isFile) null else BitmapFactory.decodeFile(path.absolutePath)?.let { url to it }
        }.toMap()

    fun save(context: Context, profile: String, url: String, uri: Uri): Boolean = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        check(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384)
        val options = BitmapFactory.Options().apply {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
            inSampleSize = sample
        }
        val source = requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
        val edge = minOf(source.width, source.height)
        val crop = Bitmap.createBitmap(source, (source.width-edge)/2, (source.height-edge)/2, edge, edge)
        val icon = Bitmap.createScaledBitmap(crop, 128, 128, true)
        val path = file(context, profile, url)
        path.parentFile?.mkdirs()
        val temp = File(path.parentFile, path.name + ".tmp")
        temp.outputStream().use { check(icon.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        check(temp.renameTo(path))
        true
    }.getOrDefault(false)

    fun remove(context: Context, profile: String, url: String) { file(context, profile, url).delete() }
}

@Composable
internal fun FocusHomeCustomization(
    mode: Int, columns: Int, iconSize: Int, profile: String, favorites: List<FavoriteEntry>,
    onMode: (Int) -> Unit, onColumns: (Int) -> Unit, onSize: (Int) -> Unit,
    onIconsChanged: () -> Unit, onWallpaper: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<FavoriteEntry?>(null) }
    var notice by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = selected
        if (uri != null && target != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { FocusHomeIcons.save(context, profile, target.url, uri) }
            if (saved) onIconsChanged()
            notice = if (saved) "Website image saved" else "Could not read this image"
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Customize start page") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Show", style = MaterialTheme.typography.titleSmall)
                Row { listOf("Favorites", "Visited", "Hidden").forEachIndexed { i, label ->
                    TextButton(onClick = { onMode(i) }) { Text(if (mode == i) "✓ $label" else label) }
                } }
                Text("Columns", style = MaterialTheme.typography.titleSmall)
                Row { (3..5).forEach { value -> TextButton(onClick = { onColumns(value) }) { Text(if (columns == value) "✓ $value" else "$value") } } }
                Text("Shortcut size", style = MaterialTheme.typography.titleSmall)
                Row { listOf(28, 36, 44).forEach { value -> TextButton(onClick = { onSize(value) }) { Text(if (iconSize == value) "✓ $value" else "$value") } } }
                if (onWallpaper != null) TextButton(onClick = { onDismiss(); onWallpaper() }) { Text("Change profile wallpaper") }
                Text("Website images", style = MaterialTheme.typography.titleSmall)
                if (favorites.isEmpty()) Text("Add a favorite first.")
                favorites.take(30).forEach { site ->
                    TextButton(onClick = { selected = site; picker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text(site.title.ifBlank { site.url }) }
                }
                selected?.let { site ->
                    TextButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { FocusHomeIcons.remove(context, profile, site.url) }; onIconsChanged(); notice = "Default icon restored" }
                    }) { Text("Restore default icon for " + site.title.ifBlank { site.url }) }
                }
                if (notice.isNotEmpty()) Text(notice)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
