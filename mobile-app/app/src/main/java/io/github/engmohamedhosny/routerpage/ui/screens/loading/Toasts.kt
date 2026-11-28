package io.github.engmohamedhosny.routerpage.ui.screens.loading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BoardToast
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** The four toasts of board M7. */
@Immutable
sealed interface RouterToast {
    data class SignedIn(val user: String) : RouterToast

    data object AutoSignInNotSupported : RouterToast

    /** Offers "Edit". */
    data object WrongPassword : RouterToast

    data class Answered(val routerName: String, val millis: Long) : RouterToast

    /** Anything the boards have no toast of their own for. */
    data class Message(val text: String, val warn: Boolean = false) : RouterToast
}

/** Toasts stacked at the bottom, 16 dp from the sides and 24 dp up. */
@Composable
fun ToastStack(
    toasts: List<RouterToast>,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        toasts.forEach { Toast(it, onEdit) }
    }
}

@Composable
private fun Toast(toast: RouterToast, onEdit: () -> Unit) {
    val p = RouterPageTheme.palette
    when (toast) {
        is RouterToast.SignedIn ->
            BoardToast(stringResource(R.string.sa_toast_signed_in, toast.user), p.ok)
        RouterToast.AutoSignInNotSupported ->
            BoardToast(stringResource(R.string.sa_toast_unsupported), p.warn)
        RouterToast.WrongPassword -> BoardToast(
            text = stringResource(R.string.sa_toast_wrong_password),
            dot = p.bad,
            actionLabel = stringResource(R.string.sa_edit),
            onAction = onEdit,
        )
        is RouterToast.Answered ->
            BoardToast(stringResource(R.string.sa_toast_answered, toast.routerName, toast.millis), p.ok)
        is RouterToast.Message -> BoardToast(toast.text, if (toast.warn) p.warn else p.ok)
    }
}
