package io.github.engmohamedhosny.routerpage.ui

import android.net.Uri
import android.view.View
import android.webkit.WebView
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.engmohamedhosny.routerpage.signin.ConfirmAnswer
import io.github.engmohamedhosny.routerpage.web.ConfirmText
import io.github.engmohamedhosny.routerpage.web.RouterError
import io.github.engmohamedhosny.routerpage.web.redactUrl

data class ChildWindowUi(
    val id: Int,
    val webView: WebView,
)

/** One line of the saved-routers list. */
data class RouterRow(
    val id: String,
    val name: String,
    val address: String,
    val hasSignIn: Boolean,
    val unencrypted: Boolean,
)

/** The add/edit form as it was opened; what is typed stays inside the composable. */
data class RouterDraft(
    val id: String?,
    val name: String = "",
    val address: String = "",
    val user: String = "",
    val remember: Boolean = true,
    val hasSignIn: Boolean = false,
)

/** An HTTP auth challenge that the user answers by hand. */
data class ManualAuthUi(val host: String, val realm: String)

data class SignInUi(
    val routers: List<RouterRow> = emptyList(),
    val showRouters: Boolean = false,
    val editor: RouterDraft? = null,
    val editorError: String? = null,
    val sessionOpen: Boolean = false,
    /** the last sign-in message and outcome */
    val line: String = "",
    val confirm: ConfirmText? = null,
    val manualAuth: ManualAuthUi? = null,
)

interface SignInActions {
    fun showRouters(show: Boolean)

    fun addRouter()

    fun editRouter(id: String)

    /** The callee zeroes [password]. */
    fun saveRouter(draft: RouterDraft, password: CharArray)

    fun cancelEdit()

    fun openRouter(id: String)

    fun forgetSignIn(id: String)

    fun deleteRouter(id: String)

    fun reload()

    fun closeRouter()

    fun answer(answer: ConfirmAnswer)

    fun manualSignIn(user: String, password: String)

    fun cancelManualSignIn()
}

/**
 * The debug screen: a URL field, the saved routers, the router WebView, a plain error panel, the
 * sign-in question, external-link confirmation and full-screen child-window dialogs. The designed
 * UI arrives in M2.
 *
 * Forms that take a password are drawn inside the activity's window, not in a dialog window: that
 * window is excluded from Autofill and Content Capture. Nothing typed into them is saveable state.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DebugScreen(
    url: String,
    onUrlChange: (String) -> Unit,
    onGo: () -> Unit,
    status: String,
    webView: View?,
    signIn: SignInUi,
    actions: SignInActions,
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
        Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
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
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    TextButton(
                        onClick = { actions.showRouters(!signIn.showRouters) },
                        modifier = Modifier.testTag("rp-routers"),
                    ) { Text(if (signIn.showRouters) "Hide routers" else "Saved routers") }
                    if (signIn.sessionOpen) {
                        TextButton(onClick = actions::reload, modifier = Modifier.testTag("rp-reload")) { Text("Reload") }
                        TextButton(onClick = actions::closeRouter, modifier = Modifier.testTag("rp-close")) { Text("Close") }
                    }
                }
                Text(
                    status,
                    Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (signIn.line.isNotEmpty()) {
                    Text(
                        signIn.line,
                        Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag("rp-signin-line"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // clipped: a WebView with nothing drawn yet paints over the bar above it
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                    // none while nothing is open
                    if (webView != null) {
                        key(webViewKey) {
                            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                        }
                    }
                    if (pageError != null) {
                        ErrorPanel(
                            error = pageError,
                            onRetry = onRetryError,
                            onDismiss = onDismissError,
                        )
                    }
                    if (signIn.showRouters && signIn.editor == null) {
                        RoutersPanel(signIn.routers, actions)
                    }
                    if (signIn.editor != null) {
                        key(signIn.editor.id) {
                            RouterEditor(signIn.editor, signIn.editorError, actions)
                        }
                    }
                    if (signIn.manualAuth != null) {
                        ManualAuthPanel(signIn.manualAuth, actions)
                    }
                }
            }
        }

        if (signIn.confirm != null) {
            ConfirmDialog(signIn.confirm, actions)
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
private fun RoutersPanel(routers: List<RouterRow>, actions: SignInActions) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Saved routers", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Button(onClick = actions::addRouter, modifier = Modifier.testTag("rp-add")) { Text("Add router") }
            }
            if (routers.isEmpty()) {
                Text("None yet.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            for (router in routers) {
                key(router.id) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(router.name, style = MaterialTheme.typography.titleSmall)
                    val note = when {
                        !router.hasSignIn -> "no saved sign-in"
                        router.unencrypted -> "sign-in saved · sent without encryption"
                        else -> "sign-in saved"
                    }
                    Text("${router.address} · $note", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { actions.openRouter(router.id) },
                            modifier = Modifier.testTag("rp-open-${router.name}"),
                        ) { Text("Open") }
                        TextButton(
                            onClick = { actions.editRouter(router.id) },
                            modifier = Modifier.testTag("rp-edit-${router.name}"),
                        ) { Text("Edit") }
                        if (router.hasSignIn) {
                            TextButton(
                                onClick = { actions.forgetSignIn(router.id) },
                                modifier = Modifier.testTag("rp-forget-${router.name}"),
                            ) { Text("Forget") }
                        }
                        TextButton(
                            onClick = { actions.deleteRouter(router.id) },
                            modifier = Modifier.testTag("rp-delete-${router.name}"),
                        ) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouterEditor(draft: RouterDraft, error: String?, actions: SignInActions) {
    var name by remember { mutableStateOf(draft.name) }
    var address by remember { mutableStateOf(draft.address) }
    var user by remember { mutableStateOf(draft.user) }
    // never rememberSaveable: the password must not reach the saved instance state
    var password by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(draft.remember) }
    BackHandler(onBack = actions::cancelEdit)

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (draft.id == null) "Add router" else "Edit router", style = MaterialTheme.typography.titleMedium)
            PlainField(name, { name = it }, "Name", "rp-name")
            PlainField(address, { address = it }, "Address (e.g. 192.168.1.1)", "rp-address", KeyboardType.Uri)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Remember sign-in", Modifier.weight(1f))
                Switch(checked = keep, onCheckedChange = { keep = it }, modifier = Modifier.testTag("rp-remember"))
            }
            if (keep) {
                PlainField(user, { user = it }, "Username", "rp-user")
                PasswordField(
                    password,
                    { password = it },
                    if (draft.hasSignIn) "Password (empty = keep)" else "Password",
                    "rp-password",
                )
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val secret = password.toCharArray()
                        actions.saveRouter(draft.copy(name = name, address = address, user = user, remember = keep), secret)
                    },
                    modifier = Modifier.testTag("rp-save"),
                ) { Text("Save") }
                OutlinedButton(onClick = actions::cancelEdit) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun ManualAuthPanel(challenge: ManualAuthUi, actions: SignInActions) {
    var user by remember(challenge) { mutableStateOf("") }
    var password by remember(challenge) { mutableStateOf("") }
    BackHandler(onBack = actions::cancelManualSignIn)

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Sign in to ${challenge.host}", style = MaterialTheme.typography.titleMedium)
            Text(challenge.realm, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            PlainField(user, { user = it }, "Username", "rp-auth-user")
            PasswordField(password, { password = it }, "Password", "rp-auth-password")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { actions.manualSignIn(user, password) },
                    modifier = Modifier.testTag("rp-auth-ok"),
                ) { Text("Sign in") }
                OutlinedButton(
                    onClick = actions::cancelManualSignIn,
                    modifier = Modifier.testTag("rp-auth-cancel"),
                ) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun PlainField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, tag: String) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        singleLine = true,
        label = { Text(label) },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        // a password keyboard type keeps the IME from learning or suggesting it
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide" else "Show") } },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ConfirmDialog(question: ConfirmText, actions: SignInActions) {
    AlertDialog(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        onDismissRequest = { actions.answer(ConfirmAnswer.DENY) },
        // a stray touch must not answer for the user
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(question.title) },
        text = { Text(question.body) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(
                    onClick = { actions.answer(ConfirmAnswer.ALLOW) },
                    modifier = Modifier.testTag("rp-confirm-allow"),
                ) { Text("Sign in") }
                if (question.offerUpdate) {
                    TextButton(
                        onClick = { actions.answer(ConfirmAnswer.ALLOW_AND_UPDATE) },
                        modifier = Modifier.testTag("rp-confirm-update"),
                    ) { Text("Trust it and sign in") }
                }
                TextButton(
                    onClick = { actions.answer(ConfirmAnswer.DENY) },
                    modifier = Modifier.testTag("rp-confirm-deny"),
                ) { Text("Not now") }
            }
        },
    )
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
