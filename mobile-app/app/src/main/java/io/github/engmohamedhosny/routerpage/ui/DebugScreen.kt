package io.github.engmohamedhosny.routerpage.ui

import android.net.Uri
import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.redactUrl

data class ChildWindowUi(
    val id: Int,
    val webView: WebView,
)

/**
 * The M0/M1 debug screen: a URL field, Go, a status line, the router WebView, a plain error panel,
 * external-link confirmation dialog, and full-screen child-window dialogs. The real UI arrives in M2.
 */
@Composable
fun DebugScreen(
    url: String,
    onUrlChange: (String) -> Unit,
    onGo: () -> Unit,
    status: String,
    webView: View,
    webViewKey: Int = 0,
    pageError: RouterError? = null,
    onRetryError: () -> Unit = {},
    onDismissError: () -> Unit = {},
    pendingExternalLink: Uri? = null,
    onConfirmExternalLink: (Uri) -> Unit = {},
    onDismissExternalLink: () -> Unit = {},
    childWindows: List<ChildWindowUi> = emptyList(),
    onCloseChildWindow: (WebView) -> Unit = {},
) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().fillMaxSize()) {
                val focus = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                val go = {
                    keyboard?.hide()
                    focus.clearFocus()
                    onGo()
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = onUrlChange,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        singleLine = true,
                        label = { Text("Router address") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                            autoCorrectEnabled = false,
                        ),
                        keyboardActions = KeyboardActions(onGo = { go() }),
                    )
                    Button(onClick = go) { Text("Go") }
                }
                Text(
                    status,
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    key(webViewKey) {
                        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                    }
                    if (pageError != null) {
                        ErrorPanel(
                            error = pageError,
                            onRetry = onRetryError,
                            onDismiss = onDismissError,
                        )
                    }
                }
            }
        }

        if (pendingExternalLink != null) {
            ExternalLinkDialog(
                uri = pendingExternalLink,
                onConfirm = { onConfirmExternalLink(pendingExternalLink) },
                onDismiss = onDismissExternalLink,
            )
        }

        for (child in childWindows) {
            key(child.id) {
                ChildWindowDialog(
                    child = child,
                    onClose = { onCloseChildWindow(child.webView) },
                )
            }
        }
    }
}

@Composable
private fun ErrorPanel(
    error: RouterError,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = error.code,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = error.explanation,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRetry) { Text("Retry") }
                OutlinedButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun ExternalLinkDialog(
    uri: Uri,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open external link?") },
        text = {
            Text(
                "This link is outside your local network. Open it in your browser?\n\n${redactUrl(uri.toString())}",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ChildWindowDialog(
    child: ChildWindowUi,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Popup",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.semantics { contentDescription = "Close popup" },
                    ) {
                        Text("✕")
                    }
                }
                AndroidView(
                    factory = { child.webView },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}
