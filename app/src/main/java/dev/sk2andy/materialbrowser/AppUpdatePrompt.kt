package dev.sk2andy.materialbrowser

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import dev.sk2andy.materialbrowser.update.FocusUpdateInstaller
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.sk2andy.materialbrowser.browser.actions.BrowserDownloadManager
import dev.sk2andy.materialbrowser.browser.actions.DownloadActionResult
import dev.sk2andy.materialbrowser.data.BrowserDownloadRequest
import dev.sk2andy.materialbrowser.update.AppReleaseChannel
import dev.sk2andy.materialbrowser.update.AppUpdateTrack
import dev.sk2andy.materialbrowser.update.AvailableAppUpdate
import dev.sk2andy.materialbrowser.update.GitHubAppUpdateChecker

@Composable
internal fun AppUpdatePrompt(
    context: Context,
    visible: Boolean,
    onOpenReleaseNotes: (String) -> Boolean,
) {
    var updateCheckCompleted by rememberSaveable { mutableStateOf(false) }
    var availableUpdateVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var availableUpdateUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var availableUpdateFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var dismissed by rememberSaveable { mutableStateOf(false) }
    val updateChecker = remember { GitHubAppUpdateChecker() }
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var availableChecksum by rememberSaveable { mutableStateOf("") }
    val availableUpdate = availableUpdateVersion?.let { version ->
        val url = availableUpdateUrl ?: return@let null
        val fileName = availableUpdateFileName ?: return@let null
        AvailableAppUpdate(version, url, fileName, availableChecksum)
    }

    LaunchedEffect(updateCheckCompleted) {
        if (updateCheckCompleted) return@LaunchedEffect
        if (BuildConfig.ENABLE_GITHUB_UPDATES && !BuildConfig.FOSS_DISTRIBUTION) {
            val releaseChannel = AppReleaseChannel.forBuild(
                systemWebViewOnly = BuildConfig.SYSTEM_WEBVIEW_ONLY,
                trustsUserCertificates = BuildConfig.TRUST_USER_CERTIFICATES,
            )
            updateChecker.findAvailableUpdate(
                currentVersionName = BuildConfig.VERSION_NAME,
                channel = releaseChannel,
                track = if (BuildConfig.NIGHTLY_BUILD) AppUpdateTrack.Nightly else AppUpdateTrack.Stable,
            )?.let { update ->
                availableUpdateVersion = update.versionName
                availableUpdateUrl = update.downloadUrl
                availableUpdateFileName = update.fileName
                availableChecksum = update.sha256
            }
        }
        updateCheckCompleted = true
    }

    if (availableUpdate != null && !dismissed && visible) {
        AppUpdateDialog(
            update = availableUpdate,
            onDismiss = { dismissed = true },
            onOpenReleaseNotes = {
                if (onOpenReleaseNotes(availableUpdate.releaseNotesUrl)) dismissed = true
            },
            downloadEnabled = !downloading,
            onDownload = {
                if (!downloading) {
                    downloading = true
                    scope.launch {
                        try {
                            Toast.makeText(context, "Downloading and verifying update", Toast.LENGTH_SHORT).show()
                            val file = FocusUpdateInstaller.download(context, availableUpdate)
                            FocusUpdateInstaller.install(context, file)
                            dismissed = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Toast.makeText(context, error.message ?: "Update verification failed", Toast.LENGTH_LONG).show()
                        } finally { downloading = false }
                    }
                }
            },

        )
    }
}

@Composable
internal fun AppUpdateDialog(
    update: AvailableAppUpdate,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenReleaseNotes: () -> Unit,
    downloadEnabled: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_available_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        R.string.update_available_message,
                        update.versionName,
                    ),
                )
                TextButton(onClick = onOpenReleaseNotes) {
                    Text(stringResource(R.string.action_view_release_notes))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDownload, enabled = downloadEnabled) {
                Text(stringResource(R.string.action_download_update))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_later))
            }
        },
    )
}
