package io.github.engmohamedhosny.routerpage.ui.screens.addedit

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.BarButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardBackground
import io.github.engmohamedhosny.routerpage.ui.components.BoardButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BoardHeader
import io.github.engmohamedhosny.routerpage.ui.components.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.components.BoardTextField
import io.github.engmohamedhosny.routerpage.ui.components.Bold
import io.github.engmohamedhosny.routerpage.ui.components.ExtraBold
import io.github.engmohamedhosny.routerpage.ui.components.FieldLabel
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterPicture
import io.github.engmohamedhosny.routerpage.ui.components.SemiBold
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.bleedEnd
import io.github.engmohamedhosny.routerpage.ui.components.boardColors
import io.github.engmohamedhosny.routerpage.ui.components.chipFill
import io.github.engmohamedhosny.routerpage.ui.components.rpStyle
import io.github.engmohamedhosny.routerpage.ui.components.screenBlobs
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

enum class AddEditMode { Add, Edit }

enum class AddEditField { Name, Address }

@Immutable
data class AddEditUiState(
    val mode: AddEditMode,
    val name: String = "",
    val address: String = "",
    val icon: RouterImage = RouterImage.White2c,
    val remember: Boolean = false,
    val user: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    /** The opt-in for http-only routers, shown with the sign-in fields. */
    val showSilentOption: Boolean = true,
    val silent: Boolean = false,
    /** The field that takes the keyboard when the sheet opens. */
    val initialFocus: AddEditField? = null,
) {
    /** Never prints the password. */
    override fun toString(): String =
        "AddEditUiState(mode=$mode, icon=$icon, remember=$remember, silent=$silent)"
}

@Immutable
data class AddEditCallbacks(
    val onClose: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onAddressChange: (String) -> Unit = {},
    val onIconChange: (RouterImage) -> Unit = {},
    val onRememberChange: (Boolean) -> Unit = {},
    val onUserChange: (String) -> Unit = {},
    val onPasswordChange: (String) -> Unit = {},
    val onPasswordVisibleChange: (Boolean) -> Unit = {},
    val onSilentChange: (Boolean) -> Unit = {},
    val onRemove: () -> Unit = {},
)

/** Board M6: add or edit a router, as a full-screen sheet. */
@Composable
fun AddEditScreen(
    state: AddEditUiState,
    callbacks: AddEditCallbacks,
    modifier: Modifier = Modifier,
) {
    BoardBackground(modifier = modifier.fillMaxSize(), blobs = screenBlobs(460.dp)) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            Header(state.mode, callbacks)
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // SpaceBetween + a minimum height pins "Remove router" to the bottom (margin-top: auto)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .navigationBarsPadding()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        NameAndAddress(state, callbacks)
                        IconRow(state.icon, callbacks.onIconChange)
                        RememberCard(state, callbacks)
                        if (state.remember && state.showSilentOption) {
                            SilentCard(state.silent, callbacks.onSilentChange)
                        }
                    }
                    if (state.mode == AddEditMode.Edit) {
                        RemoveButton(callbacks.onRemove)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(mode: AddEditMode, callbacks: AddEditCallbacks) {
    val p = RouterPageTheme.palette
    BoardHeader(startPadding = 4.dp, endPadding = 10.dp, spacing = 4.dp) {
        BarButton(stringResource(R.string.sa_close), callbacks.onClose) {
            SvgIcon(BoardGlyphs.Close22, 18.dp, p.fg)
        }
        val add = mode == AddEditMode.Add
        Text(
            stringResource(if (add) R.string.sa_add_title else R.string.sa_edit_title),
            style = rpStyle(19f, ExtraBold, p.fg, tracking = -0.02f),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        BoardButton(
            text = stringResource(if (add) R.string.sa_add else R.string.sa_save),
            onClick = callbacks.onSave,
            height = 40.dp,
            radius = 12.dp,
            fontSize = 14.5f,
            padding = 16.dp,
        )
    }
}

@Composable
private fun NameAndAddress(state: AddEditUiState, callbacks: AddEditCallbacks) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.sa_name))
        BoardTextField(
            value = state.name,
            onValueChange = callbacks.onNameChange,
            placeholder = stringResource(R.string.sa_name_hint),
            requestFocus = state.initialFocus == AddEditField.Name,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(stringResource(R.string.sa_ip))
        BoardTextField(
            value = state.address,
            onValueChange = callbacks.onAddressChange,
            placeholder = stringResource(R.string.sa_ip_hint),
            ltr = true,
            requestFocus = state.initialFocus == AddEditField.Address,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        )
    }
}

@Composable
private fun IconRow(selected: RouterImage, onSelect: (RouterImage) -> Unit) {
    val p = RouterPageTheme.palette
    val iconLabel = stringResource(R.string.sa_icon)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(iconLabel)
        Row(
            modifier = Modifier
                .bleedEnd(16.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shape = RoundedCornerShape(14.dp)
            RouterImage.entries.forEachIndexed { index, image ->
                val isSelected = image == selected
                val label = stringResource(R.string.sa_icon_n, index + 1)
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(shape)
                        .background(chipFill())
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) p.accent else p.glassLine, shape)
                        .clickable(role = Role.RadioButton) { onSelect(image) }
                        .semantics {
                            this.selected = isSelected
                            contentDescription = label
                        }
                        // 5 dp padding inside the 1 dp border
                        .padding(6.dp),
                ) {
                    RouterPicture(image.res, Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** The 16 dp glass card the two switches sit in. */
@Composable
private fun cardModifier(): Modifier {
    val shape = RoundedCornerShape(16.dp)
    return Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(chipFill())
        .border(1.dp, RouterPageTheme.palette.glassLine, shape)
        .padding(horizontal = 15.dp, vertical = 13.dp)
}

@Composable
private fun RememberCard(state: AddEditUiState, callbacks: AddEditCallbacks) {
    val p = RouterPageTheme.palette
    Column(
        // the card opens up to the sign-in fields
        cardModifier().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val label = stringResource(R.string.sa_remember)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = rpStyle(14f, Bold, p.fg))
                Text(stringResource(R.string.sa_remember_text), style = rpStyle(12f, color = p.muted))
            }
            BoardSwitch(state.remember, callbacks.onRememberChange, label)
        }
        if (state.remember) {
            BoardTextField(
                value = state.user,
                onValueChange = callbacks.onUserChange,
                placeholder = stringResource(R.string.sa_username_hint),
                height = 48.dp,
                radius = 13.dp,
                ltr = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
            )
            BoardTextField(
                value = state.password,
                onValueChange = callbacks.onPasswordChange,
                placeholder = stringResource(R.string.sa_password),
                // the board's password box is a bordered div: 48 + 2
                height = 50.dp,
                radius = 13.dp,
                visualTransformation = if (state.passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { callbacks.onSave() }),
                trailing = {
                    BarButton(
                        stringResource(R.string.sa_show_password),
                        { callbacks.onPasswordVisibleChange(!state.passwordVisible) },
                    ) {
                        SvgIcon(BoardGlyphs.Eye, 18.dp, if (state.passwordVisible) p.accent else p.muted)
                    }
                },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SvgIcon(BoardGlyphs.Lock, 13.dp, p.ok)
                Text(stringResource(R.string.sa_encrypted), style = rpStyle(12f, SemiBold, p.ok))
            }
        }
    }
}

@Composable
private fun SilentCard(checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = RouterPageTheme.palette
    Row(
        cardModifier(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val label = stringResource(R.string.sa_silent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = rpStyle(14f, Bold, p.fg))
            Text(stringResource(R.string.sa_silent_text), style = rpStyle(12f, color = p.muted, line = 1.45f))
            Text(
                stringResource(R.string.sa_http_only),
                style = rpStyle(10.5f, Bold, p.warn, tracking = 0.04f),
                modifier = Modifier
                    .padding(top = 3.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.warnSoft)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        BoardSwitch(checked, onChange, label)
    }
}

@Composable
private fun RemoveButton(onRemove: () -> Unit) {
    val p = RouterPageTheme.palette
    val board = boardColors()
    BoardButton(
        text = stringResource(R.string.sa_remove_router),
        onClick = onRemove,
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth(),
        fill = board.dangerBg,
        ink = p.bad,
        line = board.dangerRing,
        gap = 8.dp,
        leading = { SvgIcon(BoardGlyphs.Trash, 16.dp, p.bad) },
    )
}
