package io.github.engmohamedhosny.routerpage.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.engmohamedhosny.routerpage.R
import io.github.engmohamedhosny.routerpage.ui.components.AddressPillContent
import io.github.engmohamedhosny.routerpage.ui.components.PageSecurity
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.components.TopBarState
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditField
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditMode
import io.github.engmohamedhosny.routerpage.ui.screens.addedit.AddEditUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.HttpAuthUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingStep
import io.github.engmohamedhosny.routerpage.ui.screens.loading.LoadingUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.RouterToast
import io.github.engmohamedhosny.routerpage.ui.screens.loading.SignInPromptUiState
import io.github.engmohamedhosny.routerpage.ui.screens.loading.StepStatus
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RouterCardUi
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RoutersUiState
import io.github.engmohamedhosny.routerpage.ui.screens.start.AddressChip
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartRouter
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartUiState
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabCardUi
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabKind
import io.github.engmohamedhosny.routerpage.ui.screens.tabs.TabsUiState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.LegacyStripState
import io.github.engmohamedhosny.routerpage.ui.screens.topbar.RouterViewUiState

/** The sample data of the boards' English rows. */
object Samples {
    val start = StartUiState(
        tabCount = 3,
        chips = listOf(
            AddressChip("192.168.1.250", openedBefore = true),
            AddressChip("192.168.1.1", openedBefore = true),
            AddressChip("192.168.0.1"),
            AddressChip("192.168.1.254"),
            AddressChip("10.0.0.1"),
        ),
        routers = listOf(
            StartRouter("1", "Home router", "192.168.1.250", RouterImage.White2c, true),
            StartRouter("2", "Living room AP", "192.168.1.2", RouterImage.SetA3, true),
            StartRouter("3", "Upstairs extender", "192.168.1.3", RouterImage.Black3c, false),
            StartRouter("4", "WE modem", "192.168.1.1", RouterImage.SetA6, true),
        ),
    )

    private val tls = AddressPillContent.Page(PageSecurity.Tls("1.0"), "192.168.1.250")

    val routerView = RouterViewUiState(
        topBar = TopBarState(tls, tabCount = 3, loadingProgress = 0.64f),
        legacyStrip = LegacyStripState("1.0", "admin"),
        showPinchHint = true,
    )
    val routerViewScrolled = routerView.copy(barVisible = false, showPinchHint = false, showScrollUpHint = true)
    val reloaded = RouterViewUiState(
        topBar = TopBarState(
            AddressPillContent.Page(PageSecurity.Local, "192.168.1.2"),
            tabCount = 4,
            loadingProgress = 0.38f,
        ),
        showReloadedHint = true,
    )

    private val baseTabs = listOf(
        TabCardUi("1", "Home router", "192.168.1.250", TabKind.Router("HUAWEI"), selected = true),
        TabCardUi("2", "", "", TabKind.Start),
        TabCardUi(
            "3",
            "Living room AP",
            "192.168.1.2",
            TabKind.Router("Access Point", Color(0xFF3A3F48), Color(0xFF23262C)),
            loading = true,
        ),
    )
    val tabs = TabsUiState(baseTabs, limit = 4)
    val tabsFull = TabsUiState(
        baseTabs + TabCardUi(
            "4",
            "Upstairs extender",
            "192.168.1.3",
            TabKind.Router("HUAWEI"),
            online = false,
            paused = true,
        ),
        limit = 4,
    )

    private val allRouters = listOf(
        RouterCardUi("1", "Home router", "192.168.1.250", RouterImage.White2c, RouterStatus.Online, "admin", "HG531"),
        RouterCardUi("2", "Living room AP", "192.168.1.2", RouterImage.SetA3, RouterStatus.Online),
        RouterCardUi("3", "Upstairs extender", "192.168.1.3", RouterImage.Black3c, RouterStatus.Offline, "admin"),
        RouterCardUi("4", "WE modem", "192.168.1.1", RouterImage.SetA6, RouterStatus.Online),
        RouterCardUi("5", "Garage AP", "192.168.1.5", RouterImage.Graphite3, RouterStatus.Online),
        RouterCardUi("6", "Office router", "10.0.0.1", RouterImage.Slate2, RouterStatus.Online, "admin"),
    )
    val routers = RoutersUiState(tabCount = 2, routers = allRouters, savedCount = 6)
    val routersMenu = routers.copy(menuRouterId = "1")
    val routersSearch = routers.copy(query = "ap", routers = listOf(allRouters[1], allRouters[4]))

    val add = AddEditUiState(mode = AddEditMode.Add, initialFocus = AddEditField.Name)
    val edit = AddEditUiState(
        mode = AddEditMode.Edit,
        name = "Home router",
        address = "192.168.1.250",
        remember = true,
        user = "admin",
    )

    val loading = LoadingUiState(
        topBar = TopBarState(tls, tabCount = 2, loadingProgress = 0.55f),
        routerName = "Home router",
        address = "192.168.1.250",
        steps = listOf(
            LoadingStep.Find("192.168.1.250", StepStatus.Done),
            LoadingStep.Security("1.0", StepStatus.Done),
            LoadingStep.SignIn("admin", StepStatus.Current),
            LoadingStep.Page(StepStatus.Pending),
        ),
    )

    val askBar = TopBarState(
        AddressPillContent.Page(PageSecurity.Http, "192.168.1.1"),
        tabCount = 2,
        loadingProgress = 0.30f,
    )
    val ask = SignInPromptUiState("WE modem", "http://192.168.1.1", "admin", R.drawable.router_set_a6)

    val authBar = TopBarState(
        AddressPillContent.Page(PageSecurity.Local, "192.168.1.3"),
        tabCount = 2,
        loadingProgress = 0.40f,
    )
    val auth = HttpAuthUiState("192.168.1.3", user = "admin", password = "password", remember = true)

    val toastBar = TopBarState(tls, tabCount = 2)
    val toasts = listOf(
        RouterToast.SignedIn("admin"),
        RouterToast.AutoSignInNotSupported,
        RouterToast.WrongPassword,
        RouterToast.Answered("Home router", 3),
    )
}

// ------------------------------------------------------------------ stand-ins for the router's page

private val Ink = Color(0xFF1C2733)

/** The board's 760 px page at scale .4737, so its numbers below are already scaled down. */
private const val S = 0.4737f

private fun pageStyle(size: Float, bold: Boolean = false, color: Color = Ink) = TextStyle(
    fontSize = (size * S).sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    color = color,
)

@Composable
private fun Section(title: String, rows: List<Pair<String, String>>) {
    Column {
        Text(title, style = pageStyle(15f, bold = true, color = Color(0xFF1B4A86)))
        Box(
            Modifier
                .padding(top = (6 * S).dp)
                .fillMaxWidth()
                .height((2 * S).dp)
                .background(Color(0xFF2A62A8)),
        )
        Column(Modifier.padding(top = (12 * S).dp)) {
            rows.forEach { (key, value) ->
                Row(Modifier.height((33 * S).dp)) {
                    Box(
                        Modifier
                            .width((190 * S).dp)
                            .fillMaxHeight()
                            .background(Color(0xFFF4F7FB))
                            .padding(start = (10 * S).dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(key, style = pageStyle(13f)) }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.White)
                            .padding(start = (10 * S).dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(value, style = pageStyle(13f)) }
                }
            }
        }
    }
}

@Composable
fun BoxScope.HuaweiPage() {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFE6EBF2)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height((56 * S).dp)
                .background(Color(0xFF22548F))
                .padding(start = (22 * S).dp),
            contentAlignment = Alignment.CenterStart,
        ) { Text("HUAWEI  HG531 V1", style = pageStyle(18f, bold = true, color = Color.White)) }
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .width((170 * S).dp)
                    .fillMaxHeight()
                    .background(Color(0xFFD3DCE8))
                    .padding(top = (12 * S).dp),
            ) {
                listOf("Status", "Basic", "Advanced", "WLAN", "Maintain").forEach {
                    Text(
                        it,
                        style = pageStyle(13f, bold = it == "Status"),
                        modifier = Modifier.padding(horizontal = (18 * S).dp, vertical = (8 * S).dp),
                    )
                }
            }
            Column(Modifier.padding(horizontal = (26 * S).dp, vertical = (22 * S).dp)) {
                Section(
                    "Device Information",
                    listOf(
                        "Device name" to "HG531 V1",
                        "Software version" to "V100R001C00B012",
                        "LAN IP address" to "192.168.1.250",
                        "ADSL status" to "Showtime · 16 Mbps",
                        "Uptime" to "3 days 04:12:51",
                    ),
                )
                Box(Modifier.height((26 * S).dp))
                Section("WLAN", listOf("SSID" to "Home-5G", "Security" to "WPA2-PSK", "Channel" to "Auto (6)"))
            }
        }
    }
}

@Composable
fun BoxScope.AccessPointPage() {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFF2F4F7)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(Color(0xFF2E3239))
                .padding(start = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) { Text("Access Point · Web Manager", style = TextStyle(fontSize = 12.sp, color = Color.White)) }
        Column(Modifier.padding(14.dp)) {
            Text("Wireless", style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink))
            repeat(3) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(Color.White),
                )
            }
        }
    }
}

@Composable
fun BoxScope.BlankPage() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFE6EBF2)),
    )
}
