package io.github.engmohamedhosny.routerpage.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.update.UpdateInfo

/** "There is a newer version", in the app's question card. Nothing happens without a tap. */
@Composable
internal fun UpdateCard(info: UpdateInfo, onDownload: () -> Unit, onReleaseNotes: () -> Unit, onLater: () -> Unit) {
    // a short screen scrolls the card rather than cutting off its answers
    Box(Modifier.verticalScroll(rememberScrollState())) {
        QuestionCard(
            title = stringResource(R.string.update_available_title, info.versionName),
            body = info.notes.ifBlank { stringResource(R.string.update_no_notes) },
            confirmLabel = stringResource(R.string.update_download),
            cancelLabel = stringResource(R.string.update_later),
            onConfirm = onDownload,
            onCancel = onLater,
            extraLabel = stringResource(R.string.update_notes),
            onExtra = onReleaseNotes,
            filledExtra = false,
        )
    }
}
