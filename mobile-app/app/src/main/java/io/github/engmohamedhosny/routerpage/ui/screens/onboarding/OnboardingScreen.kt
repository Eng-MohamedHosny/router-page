package io.github.engmohamedhosny.routerpage.ui.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.github.engmohamedhosny.routerpage.ui.components.BarButton
import io.github.engmohamedhosny.routerpage.ui.components.BoardGlyphs
import io.github.engmohamedhosny.routerpage.ui.components.BoardTextField
import io.github.engmohamedhosny.routerpage.ui.components.SvgIcon
import io.github.engmohamedhosny.routerpage.ui.components.motion.Motion
import io.github.engmohamedhosny.routerpage.ui.components.motion.enterOnChange
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.GlassSurface
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardGlassCanvas
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardHeroGlow
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardIcons
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardPrimaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSecondaryButton
import io.github.engmohamedhosny.routerpage.ui.screens.common.BoardSwitch
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.common.rememberBoardColors
import io.github.engmohamedhosny.routerpage.ui.theme.PlusJakartaSans
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme
import io.github.engmohamedhosny.routerpage.ui.theme.ThemeMode

/**
 * The 6 steps of M2 Onboarding (`Onboarding.dc.html`).
 */
enum class OnboardingStep(val index: Int) {
    Welcome(0),
    WhyBrowserSaysNo(1),
    LocalNetworkPermission(2),
    FindRouter(3),
    SaveRouter(4),
    Done(5),
}

@Immutable
data class DiscoveredRouterOption(
    val ip: String,
    val name: String,
    val badge: String,
)

@Immutable
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.Welcome,
    val comparisonConnectedIp: String = "192.168.1.250",
    val discoveredRouters: List<DiscoveredRouterOption> = DefaultDiscoveredRouters,
    val selectedRouterIp: String = "192.168.1.250",
    val manualIpInput: String = "",
    val routerNameInput: String = "Home router",
    val selectedIcon: RouterArtId = RouterArtId.White2c,
    val iconChoices: List<RouterArtId> = DefaultOnboardingIcons,
    val rememberSignIn: Boolean = false,
    val user: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
) {
    /** Never prints the password. */
    override fun toString(): String =
        "OnboardingUiState(step=$step, rememberSignIn=$rememberSignIn)"

    companion object {
        val DefaultDiscoveredRouters = listOf(
            DiscoveredRouterOption(ip = "192.168.1.250", name = "Home router", badge = "Gateway"),
            DiscoveredRouterOption(ip = "192.168.1.2", name = "Living room AP", badge = "AP"),
            DiscoveredRouterOption(ip = "192.168.1.40", name = "Unknown device", badge = "HTTP"),
        )

        val DefaultOnboardingIcons = listOf(
            RouterArtId.White2c,
            RouterArtId.SetA3,
            RouterArtId.Black3c,
            RouterArtId.SetA6,
            RouterArtId.SetB1,
        )
    }
}

/**
 * Stateless M2 Onboarding flow matching `docs/mobile/design-handoff/project/Onboarding.dc.html`.
 */
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onAllowLocalNetwork: () -> Unit = {},
    onSelectRouter: (String) -> Unit = {},
    onManualIpChange: (String) -> Unit = {},
    onRouterNameChange: (String) -> Unit = {},
    onSelectIcon: (RouterArtId) -> Unit = {},
    onRememberSignInChange: (Boolean) -> Unit = {},
    onUserChange: (String) -> Unit = {},
    onPasswordChange: (String) -> Unit = {},
    onPasswordVisibleChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val step = state.step
    val isDone = step == OnboardingStep.Done
    val showBack = step.index in 1..4

    val stepLabel = if (isDone) {
        stringResource(R.string.rp_b_onboarding_done)
    } else {
        stringResource(R.string.rp_b_onboarding_step_of, step.index + 1)
    }

    val title = when (step) {
        OnboardingStep.Welcome -> stringResource(R.string.rp_b_onboarding_t1)
        OnboardingStep.WhyBrowserSaysNo -> stringResource(R.string.rp_b_onboarding_t2)
        OnboardingStep.LocalNetworkPermission -> stringResource(R.string.rp_b_onboarding_t3)
        OnboardingStep.FindRouter -> stringResource(R.string.rp_b_onboarding_t4)
        OnboardingStep.SaveRouter -> stringResource(R.string.rp_b_onboarding_t5)
        OnboardingStep.Done -> stringResource(R.string.rp_b_onboarding_t6)
    }

    val subtitle = when (step) {
        OnboardingStep.Welcome -> stringResource(R.string.rp_b_onboarding_x1)
        OnboardingStep.WhyBrowserSaysNo -> stringResource(R.string.rp_b_onboarding_x2)
        OnboardingStep.LocalNetworkPermission -> stringResource(R.string.rp_b_onboarding_x3)
        OnboardingStep.FindRouter -> stringResource(R.string.rp_b_onboarding_x4)
        OnboardingStep.SaveRouter -> stringResource(R.string.rp_b_onboarding_x5)
        OnboardingStep.Done -> stringResource(R.string.rp_b_onboarding_x6, state.routerNameInput)
    }

    val nextLabel = when (step) {
        OnboardingStep.Welcome -> stringResource(R.string.rp_b_onboarding_get_started)
        OnboardingStep.WhyBrowserSaysNo -> stringResource(R.string.rp_b_onboarding_got_it)
        OnboardingStep.LocalNetworkPermission -> stringResource(R.string.rp_b_next)
        OnboardingStep.FindRouter -> stringResource(R.string.rp_b_onboarding_use_this)
        OnboardingStep.SaveRouter -> stringResource(R.string.rp_b_onboarding_save_open)
        OnboardingStep.Done -> stringResource(R.string.rp_b_onboarding_open_router)
    }

    BoardGlassCanvas(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top step indicator + Skip (height: 52dp, padding-inline: 20dp 6dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(start = 20.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stepLabel,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = palette.muted,
                    ),
                )
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .alpha(if (isDone) 0f else 1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !isDone, role = Role.Button, onClick = onSkip)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.rp_b_skip),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = palette.muted,
                        ),
                    )
                }
            }

            // Body + footer (padding: 0 14dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
            ) {
                // Scrollable middle section for very small phones (320×640) while preserving
                // exact spacing on 360×800 via weight(1f).
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    // Hero artwork area (height: 200dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BoardHeroGlow(modifier = Modifier.size(width = 300.dp, height = 190.dp))
                        if (step == OnboardingStep.LocalNetworkPermission) {
                            GlassSurface(
                                modifier = Modifier.size(104.dp),
                                shape = RoundedCornerShape(32.dp),
                                blurRadius = 20.dp,
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = BoardIcons.Wifi,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(48.dp),
                                    )
                                }
                            }
                        } else {
                            Image(
                                painter = painterResource(RouterArtId.Rezus.drawableRes),
                                contentDescription = stringResource(R.string.rp_b_onboarding_hero_cd),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(width = 280.dp, height = 180.dp),
                            )
                        }
                    }

                    // Main glass card (padding: 20dp 16dp 16dp, radius: 28dp)
                    GlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        blurRadius = 30.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                // the card grows and shrinks with its step, and each step comes in
                                .animateContentSize(tween(Motion.SCREEN, easing = Motion.Decelerate))
                                .enterOnChange(step)
                                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = title,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 25.sp,
                                    lineHeight = 28.75.sp,
                                    letterSpacing = (-0.03).em,
                                    color = palette.fg,
                                    textAlign = TextAlign.Center,
                                ),
                            )
                            Text(
                                text = subtitle,
                                style = TextStyle(
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.9.sp,
                                    color = palette.muted,
                                    textAlign = TextAlign.Center,
                                ),
                                modifier = Modifier.padding(top = 8.dp),
                            )

                            when (step) {
                                OnboardingStep.Welcome -> WelcomeFeaturesBody()
                                OnboardingStep.WhyBrowserSaysNo -> BrowserComparisonBody(
                                    connectedIp = state.comparisonConnectedIp,
                                )

                                OnboardingStep.LocalNetworkPermission -> LocalNetworkPermBody(
                                    onAllow = onAllowLocalNetwork,
                                )

                                OnboardingStep.FindRouter -> FindRouterBody(
                                    routers = state.discoveredRouters,
                                    selectedIp = state.selectedRouterIp,
                                    manualIp = state.manualIpInput,
                                    onSelectRouter = onSelectRouter,
                                    onManualIpChange = onManualIpChange,
                                )

                                OnboardingStep.SaveRouter -> SaveRouterBody(
                                    routerName = state.routerNameInput,
                                    selectedIp = state.selectedRouterIp,
                                    selectedIcon = state.selectedIcon,
                                    iconChoices = state.iconChoices,
                                    rememberSignIn = state.rememberSignIn,
                                    onRouterNameChange = onRouterNameChange,
                                    onSelectIcon = onSelectIcon,
                                    onRememberSignInChange = onRememberSignInChange,
                                    signIn = {
                                        SignInFields(
                                            state,
                                            onUserChange,
                                            onPasswordChange,
                                            onPasswordVisibleChange,
                                            onNext,
                                        )
                                    },
                                )

                                OnboardingStep.Done -> Unit
                            }
                        }
                    }
                }

                // Progress dots (gap: 6dp, padding-bottom: 14dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val activeDot = step.index.coerceAtMost(4)
                    for (d in 0..4) {
                        Box(
                            modifier = Modifier
                                .width(if (d == activeDot) 22.dp else 6.dp)
                                .height(6.dp)
                                .alpha(if (d <= step.index) 1f else 0.3f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(palette.accent),
                        )
                    }
                }

                // Footer buttons (gap: 10dp, padding-bottom: 18dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showBack) {
                        BoardSecondaryButton(
                            text = stringResource(R.string.rp_b_back),
                            onClick = onBack,
                            height = 50.dp,
                            cornerRadius = 14.dp,
                            horizontalPadding = 18.dp,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    BoardPrimaryButton(
                        text = nextLabel,
                        onClick = onNext,
                        modifier = Modifier.weight(1f),
                        height = 50.dp,
                        cornerRadius = 14.dp,
                        horizontalPadding = 18.dp,
                        fontSize = 15.sp,
                        trailingIcon = BoardIcons.ArrowForward,
                        trailingIconSize = 16.dp,
                        iconSpacing = 6.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeFeaturesBody() {
    val palette = RouterPageTheme.palette
    val items = listOf(
        BoardIcons.Shield20 to stringResource(R.string.rp_b_onboarding_f1),
        BoardIcons.Home to stringResource(R.string.rp_b_onboarding_f2),
        BoardIcons.Key to stringResource(R.string.rp_b_onboarding_f3),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { (icon, title) ->
            WelcomeFeatureRow(icon = icon, title = title, chipColor = palette.chip)
        }
    }
}

@Composable
private fun WelcomeFeatureRow(
    icon: ImageVector,
    title: String,
    chipColor: androidx.compose.ui.graphics.Color,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(chipColor)
            .border(1.dp, palette.glassLine, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.soft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = title,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = palette.fg,
            ),
        )
    }
}

@Composable
private fun BrowserComparisonBody(connectedIp: String) {
    val palette = RouterPageTheme.palette
    val colors = rememberBoardColors()
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Chrome card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(palette.chip)
                .border(1.dp, palette.glassLine, cardShape),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = stringResource(R.string.rp_b_onboarding_chrome),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = palette.muted,
                    ),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = palette.glassLine)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(palette.badSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.Close26,
                        contentDescription = null,
                        tint = palette.bad,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_cant_secure),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = palette.fg,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_ssl_code),
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Normal,
                            fontSize = 10.5.sp,
                            color = palette.bad,
                            textDirection = TextDirection.Ltr,
                        ),
                    )
                }
            }
        }

        // Router Page card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.chipStrong)
                .border(1.dp, palette.glassLine, cardShape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = BoardIcons.RouterApp,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = palette.fg,
                    ),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = palette.glassLine)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(palette.okSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.Check26,
                        contentDescription = null,
                        tint = palette.ok,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_connected_to, connectedIp),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = palette.fg,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_connected_sub),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            color = palette.muted,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalNetworkPermBody(onAllow: () -> Unit) {
    val palette = RouterPageTheme.palette
    val items = listOf(
        stringResource(R.string.rp_b_onboarding_perm_1),
        stringResource(R.string.rp_b_onboarding_perm_2),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { text ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(palette.okSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = BoardIcons.Check30,
                        contentDescription = null,
                        tint = palette.ok,
                        modifier = Modifier.size(12.dp),
                    )
                }
                Text(
                    text = text,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.sp,
                        lineHeight = 18.85.sp,
                        color = palette.fg,
                    ),
                )
            }
        }
        Spacer(Modifier.height(0.dp))
        BoardPrimaryButton(
            text = stringResource(R.string.rp_b_allow),
            onClick = onAllow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            height = 50.dp,
            cornerRadius = 14.dp,
            fontSize = 15.sp,
        )
    }
}

@Composable
private fun FindRouterBody(
    routers: List<DiscoveredRouterOption>,
    selectedIp: String,
    manualIp: String,
    onSelectRouter: (String) -> Unit,
    onManualIpChange: (String) -> Unit,
) {
    val palette = RouterPageTheme.palette
    val placeholder = stringResource(R.string.rp_b_onboarding_type_ip)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        routers.forEach { item ->
            val isSelected = item.ip == selectedIp
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .semantics { selected = isSelected }
                    .clip(shape)
                    .background(palette.chip)
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) palette.accent else palette.glassLine,
                        shape = shape,
                    )
                    .clickable(role = Role.RadioButton) { onSelectRouter(item.ip) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Radio circle (18dp, 2dp accent border, 8dp inner dot)
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .border(2.dp, palette.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.ip,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            color = palette.fg,
                            textDirection = TextDirection.Ltr,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = item.name,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            color = palette.muted,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.soft)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = item.badge,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = palette.accent,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        // Manual IP input (height: 46dp, radius: 13dp)
        val inputShape = RoundedCornerShape(13.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(inputShape)
                .background(palette.field)
                .border(1.dp, palette.glassLine, inputShape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = manualIp,
                onValueChange = onManualIpChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.5.sp,
                    color = palette.fg,
                    textDirection = TextDirection.Ltr,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = placeholder },
                decorationBox = { inner ->
                    if (manualIp.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = TextStyle(
                                fontFamily = PlusJakartaSans,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = palette.fg.copy(alpha = 0.6f),
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
        }
    }
}

@Composable
private fun SaveRouterBody(
    routerName: String,
    selectedIp: String,
    selectedIcon: RouterArtId,
    iconChoices: List<RouterArtId>,
    rememberSignIn: Boolean,
    onRouterNameChange: (String) -> Unit,
    onSelectIcon: (RouterArtId) -> Unit,
    onRememberSignInChange: (Boolean) -> Unit,
    signIn: @Composable () -> Unit,
) {
    val palette = RouterPageTheme.palette
    val colors = rememberBoardColors()
    val nameCd = stringResource(R.string.rp_b_onboarding_name_cd)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Name input + IP chip (gap: 8dp, height: 48dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val nameShape = RoundedCornerShape(13.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(nameShape)
                    .background(palette.field)
                    .border(2.dp, palette.accent, nameShape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = routerName,
                    onValueChange = onRouterNameChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = palette.fg,
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = nameCd },
                )
            }
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.soft)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = selectedIp,
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = palette.accent,
                        textDirection = TextDirection.Ltr,
                    ),
                    maxLines = 1,
                )
            }
        }

        // 5 router icon selector row (gap: 6dp, height: 50dp, radius: 12dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            iconChoices.forEachIndexed { idx, art ->
                val isSelected = art == selectedIcon
                val tileShape = RoundedCornerShape(12.dp)
                val cd = stringResource(R.string.rp_b_onboarding_icon_cd, idx + 1)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .semantics {
                            contentDescription = cd
                            selected = isSelected
                        }
                        .clip(tileShape)
                        .background(colors.chipStrong)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) palette.accent else palette.glassLine,
                            shape = tileShape,
                        )
                        .clickable(role = Role.Button) { onSelectIcon(art) }
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(art.drawableRes),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Remember sign-in toggle card (padding: 10dp 12dp, radius: 16dp); on, it opens up to the
        // two fields
        val cardShape = RoundedCornerShape(16.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(palette.chip)
                .border(1.dp, palette.glassLine, cardShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_remember),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = palette.fg,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.rp_b_onboarding_encrypted),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Normal,
                            fontSize = 11.5.sp,
                            color = palette.muted,
                        ),
                    )
                }
                BoardSwitch(
                    checked = rememberSignIn,
                    onCheckedChange = onRememberSignInChange,
                    contentDescriptionLabel = stringResource(R.string.rp_b_onboarding_remember),
                )
            }
            // the fields come into view as they open: on a small phone they are below the fold
            val intoView = remember { BringIntoViewRequester() }
            LaunchedEffect(rememberSignIn) {
                if (rememberSignIn) {
                    delay(Motion.SHEET_IN.toLong())
                    intoView.bringIntoView()
                }
            }
            AnimatedVisibility(
                visible = rememberSignIn,
                enter = expandVertically(tween(Motion.SHEET_IN, easing = Motion.Decelerate)) +
                    fadeIn(tween(Motion.SHEET_IN)),
                exit = shrinkVertically(tween(Motion.SHEET_OUT, easing = Motion.Accelerate)) +
                    fadeOut(tween(Motion.DIALOG_OUT)),
            ) {
                Box(Modifier.bringIntoViewRequester(intoView).padding(top = 10.dp)) {
                    signIn()
                }
            }
        }
    }
}

/** The user name and password, as Add router asks for them. */
@Composable
private fun SignInFields(
    state: OnboardingUiState,
    onUserChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPasswordVisibleChange: (Boolean) -> Unit,
    onDone: () -> Unit,
) {
    val palette = RouterPageTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoardTextField(
            value = state.user,
            onValueChange = onUserChange,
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
            onValueChange = onPasswordChange,
            placeholder = stringResource(R.string.sa_password),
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
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            trailing = {
                BarButton(
                    stringResource(R.string.sa_show_password),
                    { onPasswordVisibleChange(!state.passwordVisible) },
                ) {
                    SvgIcon(BoardGlyphs.Eye, 18.dp, if (state.passwordVisible) palette.accent else palette.muted)
                }
            },
        )
    }
}

@Preview(name = "Onboarding 1 Welcome Light", widthDp = 360, heightDp = 800)
@Composable
private fun OnboardingWelcomeLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        OnboardingScreen(
            state = OnboardingUiState(step = OnboardingStep.Welcome),
            onSkip = {},
            onBack = {},
            onNext = {},
        )
    }
}

@Preview(name = "Onboarding 3 Permission Dark", widthDp = 360, heightDp = 800)
@Composable
private fun OnboardingPermissionDarkPreview() {
    RouterPageTheme(mode = ThemeMode.Dark, isLowRamOverride = false) {
        OnboardingScreen(
            state = OnboardingUiState(step = OnboardingStep.LocalNetworkPermission),
            onSkip = {},
            onBack = {},
            onNext = {},
        )
    }
}

@Preview(name = "Onboarding 5 Save Light", widthDp = 360, heightDp = 800)
@Composable
private fun OnboardingSaveLightPreview() {
    RouterPageTheme(mode = ThemeMode.Light, isLowRamOverride = false) {
        OnboardingScreen(
            state = OnboardingUiState(step = OnboardingStep.SaveRouter),
            onSkip = {},
            onBack = {},
            onNext = {},
        )
    }
}
