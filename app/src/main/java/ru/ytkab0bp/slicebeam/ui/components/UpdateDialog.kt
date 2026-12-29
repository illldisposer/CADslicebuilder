package ru.ytkab0bp.slicebeam.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.utils.GitHubUpdater
import ru.ytkab0bp.slicebeam.utils.GitHubUpdater.State

/** „New version available“ with download, progress and install in one window. */
@Composable
internal fun UpdateDialog() {
    val context = LocalContext.current
    when (val state = GitHubUpdater.state) {
        State.Hidden -> Unit
        is State.Available -> UpdateWindow(
            title = stringResource(R.string.UpdateAvailableTitle),
            message = stringResource(
                if (state.release.plan != null) R.string.UpdateAvailablePartial else R.string.UpdateAvailableMessage,
                state.release.version, BuildConfig.VERSION_NAME,
                ((state.release.downloadBytes + 999_999L) / 1_000_000L).toInt(),
                (state.release.bytes / 1_000_000L).toInt(),
            ),
            dismiss = stringResource(R.string.UpdateLater),
            confirm = stringResource(R.string.UpdateDownload),
        ) { GitHubUpdater.download(context, state.release) }
        is State.Downloading -> UpdateWindow(
            title = stringResource(R.string.UpdateDownloadingTitle, state.version),
            message = stringResource(R.string.UpdateDownloadingMessage, state.percent),
            dismiss = stringResource(R.string.UpdateBackground),
            percent = state.percent,
        )
        is State.Ready -> UpdateWindow(
            title = stringResource(R.string.UpdateReadyTitle),
            message = stringResource(R.string.UpdateReadyMessage, state.version),
            dismiss = stringResource(R.string.UpdateLater),
            confirm = stringResource(R.string.UpdateInstall),
        ) { GitHubUpdater.install(context, state.version) }
        is State.Failed -> UpdateWindow(
            title = stringResource(R.string.UpdateFailedTitle),
            message = state.message,
            dismiss = stringResource(android.R.string.ok),
        )
    }
}

@Composable
private fun UpdateWindow(
    title: String,
    message: String,
    dismiss: String,
    confirm: String? = null,
    percent: Int? = null,
    onConfirm: () -> Unit = {},
) {
    val button = Modifier.heightIn(min = 48.dp)
    AlertDialog(
        onDismissRequest = GitHubUpdater::dismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(message)
                if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (confirm != null) TextButton(onClick = onConfirm, modifier = button) { Text(confirm) }
            else TextButton(onClick = GitHubUpdater::dismiss, modifier = button) { Text(dismiss) }
        },
        dismissButton = if (confirm == null) null else {
            { TextButton(onClick = GitHubUpdater::dismiss, modifier = button) { Text(dismiss) } }
        },
    )
}
