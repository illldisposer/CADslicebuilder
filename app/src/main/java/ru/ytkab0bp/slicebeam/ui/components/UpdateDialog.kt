package ru.ytkab0bp.slicebeam.ui.components

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.BuildConfig
import ru.ytkab0bp.slicebeam.R
import ru.ytkab0bp.slicebeam.utils.AppLanguage
import ru.ytkab0bp.slicebeam.utils.GitHubUpdater
import ru.ytkab0bp.slicebeam.utils.GitHubUpdater.State
import ru.ytkab0bp.slicebeam.utils.UpdateNews
import ru.ytkab0bp.slicebeam.utils.UpdateNotice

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
            news = GitHubUpdater.news?.takeIf { it.version == state.release.version },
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
            news = GitHubUpdater.news?.takeIf { it.version == state.version },
        ) { GitHubUpdater.install(context, state.version) }
        is State.Failed -> UpdateWindow(
            title = stringResource(R.string.UpdateFailedTitle),
            message = state.message,
            dismiss = stringResource(android.R.string.ok),
        )
    }
}

/** Asks once whether new versions may be announced; Android's own question follows after a yes. */
@Composable
internal fun UpdateNoticeQuestion(activity: Activity) {
    if (GitHubUpdater.state != State.Hidden || !UpdateNotice.shouldAsk(activity)) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.UpdateNoticeAskTitle)) },
        text = { Text(stringResource(R.string.UpdateNoticeAskMessage)) },
        confirmButton = {
            TextButton(onClick = { UpdateNotice.answer(activity, true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.UpdateNoticeAskYes))
            }
        },
        dismissButton = {
            TextButton(onClick = { UpdateNotice.answer(activity, false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.UpdateNoticeAskNo))
            }
        },
    )
}

@Composable
private fun UpdateWindow(
    title: String,
    message: String,
    dismiss: String,
    confirm: String? = null,
    percent: Int? = null,
    news: UpdateNews? = null,
    onConfirm: () -> Unit = {},
) {
    val button = Modifier.heightIn(min = 48.dp)
    AlertDialog(
        onDismissRequest = GitHubUpdater::dismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (news != null) NewsText(news)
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

/** Picture and description of the new version, above the question whether to load it. */
@Composable
private fun NewsText(news: UpdateNews) {
    val language = AppLanguage.current.code
    news.picture?.let { picture ->
        Image(
            picture.asImageBitmap(), stringResource(R.string.UpdatePicture),
            Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit,
        )
    }
    val title = news.title(language)
    Text(title.ifEmpty { stringResource(R.string.UpdateNewsHeading) }, style = MaterialTheme.typography.titleMedium)
    val text = news.text(language)
    if (text.isNotEmpty()) Text(text)
}
