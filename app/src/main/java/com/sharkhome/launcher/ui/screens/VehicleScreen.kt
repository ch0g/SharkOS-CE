package com.sharkhome.launcher.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sharkhome.launcher.Screen
import com.sharkhome.launcher.car.ReportExporter
import com.sharkhome.launcher.container
import com.sharkhome.launcher.system.AppPermissions
import com.sharkhome.launcher.system.AppUpdater
import com.sharkhome.launcher.system.LocalAdb
import kotlinx.coroutines.launch
import com.sharkhome.launcher.ui.ACCENT_SWATCH_DP
import com.sharkhome.launcher.ui.ACCENT_SWATCH_GAP_DP
import com.sharkhome.launcher.ui.AccentChoices
import com.sharkhome.launcher.ui.C
import com.sharkhome.launcher.ui.accentPickerWidthDp
import com.sharkhome.launcher.ui.LocalAccent
import com.sharkhome.launcher.ui.components.BtnStyle
import com.sharkhome.launcher.ui.components.CarView
import com.sharkhome.launcher.ui.components.DButton
import com.sharkhome.launcher.ui.components.DsIcon
import com.sharkhome.launcher.ui.components.Hairline
import com.sharkhome.launcher.ui.components.Ic
import com.sharkhome.launcher.ui.components.LineSegmented
import com.sharkhome.launcher.ui.components.ChevronButton
import com.sharkhome.launcher.ui.components.PillSwitch
import com.sharkhome.launcher.ui.components.Radius4
import com.sharkhome.launcher.ui.components.T
import com.sharkhome.launcher.ui.components.ThinBar
import com.sharkhome.launcher.ui.components.Car
import com.sharkhome.launcher.ui.components.CarImage
import com.sharkhome.launcher.ui.components.Panel
import com.sharkhome.launcher.ui.components.Segmented
import com.sharkhome.launcher.ui.components.Shape10
import com.sharkhome.launcher.ui.components.SmallButton
import com.sharkhome.launcher.ui.components.StatRow
import com.sharkhome.launcher.ui.components.Txt
import com.sharkhome.launcher.ui.components.fmt
import com.sharkhome.launcher.ui.components.prefsTick
import com.sharkhome.launcher.ui.components.rememberCar

private enum class SettingsTab(val label: String, val icon: Ic) {
    DISPLAY("Display & themes", Ic.Display),
    PERMISSIONS("Permissions & ADB", Ic.Shield),
    TABS("Tabs", Ic.Apps),
    STARTUP("Start-up", Ic.Sparkle),
    DIAGNOSTICS("Diagnostics", Ic.Diagnostics),
    TEST("Test", Ic.Sliders),
    UPDATES("Updates", Ic.About),
    HOME_ASSISTANT("Home Assistant", Ic.HomeAssistant),
    PHONE("Phone app", Ic.Phone),
}

/** Settings: the things you set up once. A tab strip across the top, one page below. */
@Composable
fun SettingsScreen(onNavigate: (Screen) -> Unit, initialTab: Int = 0) {
    var tab by remember(initialTab) { mutableStateOf(SettingsTab.entries[initialTab.coerceIn(0, SettingsTab.entries.size - 1)]) }
    val c = LocalContext.current.container
    val hasUpdate by c.updater.hasUpdate.collectAsState()
    prefsTick()
    // Home Assistant's settings go with its tab.
    val shown = SettingsTab.entries.filter { it != SettingsTab.HOME_ASSISTANT || c.prefs.tabOn(com.sharkhome.launcher.settings.AppTab.HOME_ASSISTANT) }
    if (tab !in shown) tab = SettingsTab.TABS
    Column(Modifier.fillMaxSize().padding(end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        com.sharkhome.launcher.ui.components.NavTabStrip(
            shown.map { com.sharkhome.launcher.ui.components.StripTab(it.label, it.icon, badge = it == SettingsTab.UPDATES && hasUpdate) },
            shown.indexOf(tab), { tab = shown[it] },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                SettingsTab.DISPLAY -> Box(Modifier.padding(top = 8.dp)) { DisplayTab() }
                SettingsTab.PERMISSIONS -> UtilitiesScreen()
                SettingsTab.TABS -> Box(Modifier.padding(top = 8.dp)) { TabsSettingsScreen() }
                SettingsTab.STARTUP -> AdvancedSettingsScreen(onNavigate, part = 1)
                SettingsTab.DIAGNOSTICS -> Box(Modifier.padding(top = 8.dp)) { DiagnosticsTab() }
                SettingsTab.TEST -> Box(Modifier.padding(top = 8.dp)) { TestLabScreen(onOpenCluster = { onNavigate(Screen.CLUSTER) }) }
                SettingsTab.UPDATES -> Box(Modifier.padding(top = 8.dp)) { AboutTab() }
                SettingsTab.PHONE -> Box(Modifier.padding(top = 8.dp)) { PhoneAppScreen() }
                SettingsTab.HOME_ASSISTANT -> Box(Modifier.padding(top = 8.dp)) {
                    HomeAssistantSettingsTab(onOpenHaTab = { onNavigate(Screen.HA_TAB) })
                }
            }
        }
    }
}

/** Controls: quick toggles, driver-assist settings BYD resets, and verified BYD vehicle settings. */
@Composable
fun ControlsScreen(onNavigate: (Screen) -> Unit, initialTab: Int = 0) {
    var tab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 2)) }
    Column(Modifier.fillMaxSize().padding(end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        com.sharkhome.launcher.ui.components.NavTabStrip(
            listOf(
                com.sharkhome.launcher.ui.components.StripTab("Quick controls", Ic.Sliders),
                com.sharkhome.launcher.ui.components.StripTab("Startup controls", Ic.SteeringWheel),
                com.sharkhome.launcher.ui.components.StripTab("BYD settings", Ic.Gear),
            ),
            tab, { tab = it },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> QuickSettingsScreen(onNavigate)
                1 -> AdvancedSettingsScreen(onNavigate, part = 0)
                else -> BydSettingsScreen()
            }
        }
    }
}

/** Car: status and fuel at a glance. */
@Composable
fun CarScreen() {
    Box(Modifier.fillMaxSize().padding(end = 24.dp, bottom = 24.dp, top = 8.dp)) { VehicleTab() }
}

@Composable
private fun VehicleTab() {
    val car = rememberCar()
    val c = LocalContext.current.container
    val adapterStatus by c.carAdapter.status.collectAsState()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(32.dp)) {
            T("Car", 32, FontWeight.Medium, lineHeight = 38)
            // Top view, front facing left: the car's right side is at the top.
            Box(Modifier.fillMaxWidth().height(348.dp).border(1.dp, C.Line).padding(24.dp)) {
                CarImage(Modifier.fillMaxSize().padding(horizontal = 140.dp, vertical = 8.dp), CarView.TOP)
                TyreReading("Front right", car.n("tyre.fr"), Modifier.align(Alignment.TopStart), Alignment.Start)
                TyreReading("Rear right", car.n("tyre.rr"), Modifier.align(Alignment.TopEnd), Alignment.End)
                TyreReading("Front left", car.n("tyre.fl"), Modifier.align(Alignment.BottomStart), Alignment.Start)
                TyreReading("Rear left", car.n("tyre.rl"), Modifier.align(Alignment.BottomEnd), Alignment.End)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatBox("Battery", car.n("vehicle.batteryPct").fmt(0, "%"), car.n("vehicle.batteryPct"), "HV battery", Modifier.weight(1f))
                StatBox("Fuel", car.n("vehicle.fuelPct").fmt(0, "%"), car.n("vehicle.fuelPct"), "Fuel gauge", Modifier.weight(1f))
                StatBox("Energy use", car.n("vehicle.consumption").fmt(1), null, "kWh/100 km, last 50 km", Modifier.weight(1f))
            }
            // Extended Fuel Tank & Real-Range Estimator
            ExtendedFuelPanel(car)
            Column {
                Hairline(color = C.LineStrong)
                DetailRow("Odometer", car.n("vehicle.odometerKm").fmt(0, " km"))
                DetailRow("Trip A", car.n("trip.aKm").fmt(1, " km"))
                DetailRow("Trip B", car.n("trip.bKm").fmt(1, " km"))
                DetailRow("Lifetime EV / HEV Split", "${car.n("vehicle.evMileage").fmt(0, " km")} EV · ${car.n("vehicle.hevMileage").fmt(0, " km")} HEV")
                DetailRow("12V Auxiliary Battery", car.n("battery.voltage").fmt(1, " V"))
                DetailRow("HV Battery Health", car.n("vehicle.batteryHealth").fmt(0, "%"))
                DetailRow("SOC Hold Target", car.n("energy.socTarget").fmt(0, "%"))
                DetailRow("Power source", car.readable("vehicle.powerMode"))
                DetailRow("Drive mode", car.readable("drive.mode"))
                DetailRow("Avg fuel (50 km)", car.n("vehicle.fuelAvg").fmt(1, " L/100 km"))
                DetailRow(
                    "50 km Energy Breakdown",
                    "Drive ${car.n("energy.drivePct50km").fmt(0, "%")} · A/C ${car.n("energy.acPct50km").fmt(0, "%")} · Aux ${car.n("energy.auxPct50km").fmt(0, "%")}",
                )
            }
        }
        Column(
            Modifier.width(520.dp).fillMaxHeight().padding(bottom = 16.dp).clip(Radius4).background(C.SurfacePanel).border(1.dp, C.Line, Radius4).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Car connection", 24, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                T(android.os.Build.DISPLAY.take(24), 14, color = C.InkMuted)
            }
            T(adapterStatus, 14, color = C.InkMuted, maxLines = 2)
            LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp)) {
                items(c.carAdapter.adapters.values.toList()) { a ->
                    // Same plain names and wording as Settings > Diagnostics.
                    val detail = if (a.iface != null) "Working" else if (a.error.isNullOrBlank() || a.error.contains("no adapter", true)) "Not provided by this car" else a.error
                    ProbeRow(adapterTitle(a.name), detail, if (a.iface != null) Status.OK else Status.OFF)
                }
                items(c.bydAuto.loaded().keys.toList()) { k -> ProbeRow("BYD device: $k", "Ready to use", Status.OK) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DButton("Check again", { c.vehicle.reprobe() }, Modifier.weight(1f))
                val ctx = LocalContext.current
                DButton("Save report", {
                    Toast.makeText(ctx, ReportExporter.save(ctx, c.vehicle.report()), Toast.LENGTH_LONG).show()
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            }
        }
    }
}

@Composable
private fun TyreReading(label: String, psi: Double?, modifier: Modifier, align: Alignment.Horizontal) {
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        T(label, 14, color = C.InkMuted)
        T(psi.fmt(0, " psi"), 24, FontWeight.SemiBold)
    }
}

/**
 * Fuel in litres. The car only reports the gauge %, so litres = % × the tank size set here (Shark 6: 60 L).
 * (Replaces a panel that assumed a hidden 6 L reserve below 0%; nothing on the car backs that up.)
 */
@Composable
private fun ExtendedFuelPanel(car: Car) {
    val c = LocalContext.current.container
    prefsTick()
    val tank = c.prefs.fuelTankL
    val fuelPct = car.n("vehicle.fuelPct")
    val litres = fuelPct?.let { it / 100.0 * tank }
    Column(
        Modifier.fillMaxWidth().clip(Radius4).background(C.SurfacePanel).border(1.dp, C.Line, Radius4).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T("Fuel in litres", 20, FontWeight.SemiBold)
                T("Estimated from the fuel gauge and your tank size. The car's own fuel range is the one to trust near empty.", 14, color = C.InkMuted, maxLines = 2)
            }
            T("Tank", 16, color = C.InkSecondary)
            ChevronButton(Ic.Minus, "Smaller tank", { c.prefs.fuelTankL = (tank - 1).coerceAtLeast(20.0) }, size = 48.dp, iconSize = 20.dp)
            T("${tank.fmt(0)} L", 22, FontWeight.Medium)
            ChevronButton(Ic.Plus, "Bigger tank", { c.prefs.fuelTankL = (tank + 1).coerceAtMost(150.0) }, size = 48.dp, iconSize = 20.dp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                T("Fuel left (approx.)", 14, color = C.InkMuted)
                T(litres.fmt(1, " L"), 28, FontWeight.Light, lineHeight = 34)
                T("Gauge ${fuelPct.fmt(0, "%")}", 14, color = C.InkSecondary)
            }
            Column(Modifier.weight(1f)) {
                T("Real range", 14, color = C.InkMuted)
                T(car.totalKm().fmt(0, " km"), 28, FontWeight.Light, lineHeight = 34)
                T("EV + fuel combined", 14, color = C.InkSecondary)
            }
            Column(Modifier.weight(1f)) {
                T("Trip fuel used", 14, color = C.InkMuted)
                T(car.n("trip.fuel").fmt(1, " L"), 28, FontWeight.Light, lineHeight = 34)
                T("Trip ${car.n("trip.distance").fmt(1, " km")}", 13, color = C.InkSecondary)
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, pct: Double?, sub: String, modifier: Modifier) {
    Column(modifier.border(1.dp, C.Line, Radius4).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T(label, 16, color = C.InkMuted)
        T(value, 36, FontWeight.Light, lineHeight = 46)
        if (pct != null) ThinBar((pct / 100).toFloat())
        T(sub, 16, color = C.InkSecondary)
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        T(label, 16, color = C.InkSecondary, modifier = Modifier.weight(1f))
        T(value, 16, FontWeight.Medium)
    }
    Hairline()
}

@Composable
private fun DisplayTab() {
    val ctx = LocalContext.current
    val c = ctx.container
    val p = c.prefs
    prefsTick()
    val all by c.apps.apps.collectAsState()

    fun persist(uri: Uri) = runCatching {
        ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val pickCar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { persist(uri); p.carImageUri = uri.toString() }
    }
    var showNavPicker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Txt("Display & themes", 32, FontWeight.Medium)
        SettingRow("Driver's seat", "Puts the driver's controls on this side of the screen") {
            Segmented(listOf("Left", "Right"), if (p.driverOnRight) 1 else 0, { p.driverOnRight = it == 1 }, Modifier.width(320.dp))
        }
        SettingRow("Menu position", "Where the navigation bar sits: the side, the top or the bottom of the screen") {
            val pos = listOf("left", "right", "top", "bottom")
            Segmented(listOf("Left", "Right", "Top", "Bottom"), pos.indexOf(p.navPosition).coerceAtLeast(0), { p.navPosition = pos[it] }, Modifier.width(460.dp))
        }
        SettingRow("Font size", "Across the whole app") {
            Segmented(com.sharkhome.launcher.ui.SizeLabels, p.fontSize, { p.fontSize = it }, Modifier.width(620.dp))
        }
        SettingRow("Menu & sidebar size", "The sidebar and the slide-out menu") {
            Segmented(com.sharkhome.launcher.ui.SizeLabels, p.uiSize, { p.uiSize = it }, Modifier.width(620.dp))
        }
        SettingRow(
            "Home screen grid size",
            "${GridPreset.fromId(p.homeGridSize).label}. Your widgets are resized to fit",
        ) {
            val cur = GridPreset.fromId(p.homeGridSize)
            Segmented(
                GridPreset.entries.map { it.shortLabel },
                cur.ordinal,
                { idx ->
                    val next = GridPreset.entries[idx]
                    if (next != cur) {
                        val existing = (if (p.homeGrid != null) parseGrid(p.homeGrid!!, cur.cols, cur.rows)
                        else rescaleGrid(migrateColumns(p.homeLayout), GRID_COLS, GRID_ROWS, cur.cols, cur.rows))
                            // DEFAULT_GRID is written for the 12 × 8 grid, so scale it from there.
                            .ifEmpty { rescaleGrid(parseGrid(DEFAULT_GRID), GRID_COLS, GRID_ROWS, cur.cols, cur.rows) }
                        val sw = switchGridLayout(existing, cur, next, p.homeGridBase, p.homeGridBaseSize)
                        p.homeGridBase = sw.base
                        p.homeGridBaseSize = sw.baseSize
                        p.homeGridSize = next.id
                        p.homeGrid = serializeGrid(sw.widgets)
                    }
                },
                Modifier.width(480.dp),
            )
        }
        SettingRow("Speed shown", if (p.useGpsSpeed) "Measured by GPS, so it drops out in tunnels" else "Same reading as the instrument cluster") {
            Segmented(
                listOf("From the car", "From GPS"),
                if (p.useGpsSpeed) 1 else 0,
                { p.useGpsSpeed = (it == 1) },
                Modifier.width(480.dp),
            )
        }
        SettingRow("Speed position", "Where the speed sits on the car widget while driving. Left is the current layout; Right swaps it with Real range.") {
            val modes = listOf("left", "right")
            LineSegmented(
                listOf("Left", "Right"),
                modes.indexOf(p.driveSpeedPosition).coerceAtLeast(0),
                { p.driveSpeedPosition = modes[it] },
                Modifier.width(320.dp),
                height = 52.dp,
                textSize = 16,
            )
        }
        SettingRow("Full screen mode", "Hides BYD's bar at the bottom") {
            Segmented(
                listOf("On", "Off"),
                if (p.fullScreenMode) 0 else 1,
                { p.fullScreenMode = (it == 0) },
                Modifier.width(480.dp),
            )
        }
        val dash by c.dashcam.settings.collectAsState()
        SettingRow("Icon in BYD's top bar", "Tap it from any app to come back here") {
            Segmented(listOf("Off", "On"), if (dash.topBarIcon) 1 else 0, { i -> c.dashcam.update { it.copy(topBarIcon = i == 1) } }, Modifier.width(320.dp))
        }
        SettingRow("Theme", "Auto follows the car's own light or dark theme") {
            val modes = listOf("auto", "light", "dark", "shark")
            Segmented(listOf("Auto", "Light", "Dark", "Shark blue"), modes.indexOf(p.themeMode).coerceAtLeast(0), { p.themeMode = modes[it] }, Modifier.width(620.dp))
        }
        SettingRow("Accent colour", "Used for anything switched on. Pick a swatch or enter any #RRGGBB colour.") {
            AccentColourPicker(p.accent) { p.accent = it }
        }
        SettingRow("Seat colours", "Heat, vent and climate buttons, and regen on the car widget. Classic is amber, blue, green and the accent; Cyberpunk is neon pink, neon cyan and neon yellow.") {
            val modes = listOf("classic", "cyberpunk")
            LineSegmented(
                listOf("Classic", "Cyberpunk"),
                modes.indexOf(p.seatColours).coerceAtLeast(0),
                { p.seatColours = modes[it] },
                Modifier.width(340.dp),
                height = 52.dp,
                textSize = 16,
            )
        }
        SettingRow("Seat button style", "How seat and climate buttons look while they are on: a solid fill, an outline, or just the icon.") {
            val modes = listOf("fill", "outline", "dashes")
            LineSegmented(
                listOf("Fill", "Outline", "Dashes"),
                modes.indexOf(p.seatButtonStyle).coerceAtLeast(0),
                { p.seatButtonStyle = modes[it] },
                Modifier.width(460.dp),
                height = 52.dp,
                textSize = 16,
            )
        }
        SettingRow("Weather icons", "Colour keeps the amber sun and blue rain. Cyberpunk uses neon yellow, pink and cyan. Mono is greyscale.") {
            val modes = listOf("colour", "cyberpunk", "mono")
            LineSegmented(
                listOf("Colour", "Cyberpunk", "Mono"),
                modes.indexOf(p.weatherIcons).coerceAtLeast(0),
                { p.weatherIcons = modes[it] },
                Modifier.width(480.dp),
                height = 52.dp,
                textSize = 16,
            )
        }
        SettingRow("Car colour", (com.sharkhome.launcher.ui.components.CarPaints.firstOrNull { it.id == p.carColor } ?: com.sharkhome.launcher.ui.components.CarPaints[0]).let { "${it.name} · ${it.market}" } + "") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.sharkhome.launcher.ui.components.CarPaints.forEach { paint ->
                    val sel = (p.carColor ?: "deep_sea_blue") == paint.id
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(paint.swatch)
                            .border(if (sel) 3.dp else 1.dp, if (sel) C.Text else C.Line, CircleShape)
                            .clickable { p.carColor = paint.id },
                    )
                }
            }
        }
        SettingRow("Picture of your ute", "Replaces the built-in side view. A side-on photo with the background removed looks best") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CarImage(Modifier.width(180.dp).height(70.dp))
                SmallButton("Choose photo", { pickCar.launch(arrayOf("image/*")) })
                SmallButton("Use built-in", { p.carImageUri = null })
            }
        }
        SettingRow("Navigation app", all.firstOrNull { it.pkg == p.navPackage }?.label ?: "Any map app") {
            SmallButton(if (showNavPicker) "Close" else "Choose", { showNavPicker = !showNavPicker })
        }
        SettingRow("Map widget source", "Auto projects Android Auto / CarPlay maps when connected or routing") {
            val sources = listOf("auto", "androidauto", "osm")
            Segmented(
                listOf("Auto (AA / CP)", "Always AA / CP", "Local map"),
                sources.indexOf(p.mapSource).coerceAtLeast(0),
                { p.mapSource = sources[it]; c.media.clearProjectionError() },
                Modifier.width(460.dp),
            )
        }
        SettingRow("Android Auto / CarPlay projection", "Map Only shows the navigation map without media apps; Full Screen mirrors the full display") {
            val modes = listOf("cluster", "main", "tbt")
            Segmented(
                listOf("Map Only", "Full Screen", "Turn-by-Turn"),
                modes.indexOf(p.aaProjectionMode).coerceAtLeast(0),
                { p.aaProjectionMode = modes[it]; c.media.clearProjectionError() },
                Modifier.width(460.dp),
            )
        }
        SettingRow("Android Auto / CarPlay scaling", "Auto uses Fill for Map Only and Fit for Full Screen; Fit keeps 100% of the view uncropped") {
            val scales = listOf("auto", "fit", "fill")
            Segmented(
                listOf("Auto", "Fit", "Fill"),
                scales.indexOf(p.aaProjectionScale).coerceAtLeast(0),
                { p.aaProjectionScale = scales[it] },
                Modifier.width(360.dp),
            )
        }
        if (showNavPicker) {
            Panel(color = C.Card2, spacing = 4.dp) {
                all.forEach { app ->
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).clip(Shape10).clickable { p.navPackage = app.pkg; showNavPicker = false }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Txt(app.label, 17, if (app.pkg == p.navPackage) FontWeight.Medium else FontWeight.Normal) }
                }
            }
        }
        SettingRow("Home address", "Used by the Home button on the dashboard map") {
            TextBox(p.homeAddress, { p.homeAddress = it }, Modifier.width(560.dp))
        }
        SettingRow("Work address", "Used by the Work button") {
            TextBox(p.workAddress, { p.workAddress = it }, Modifier.width(560.dp))
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Shape10).background(C.Card).border(1.dp, C.Line, Shape10).padding(horizontal = 24.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt(title, 18, FontWeight.Medium)
            Txt(subtitle, 14, color = C.Text2, maxLines = 2)
        }
        control()
    }
}

/** Parse `#RRGGBB` or `RRGGBB` into a 24-bit RGB int, or null if the text is not a valid colour. */
private fun parseHexRgb(raw: String): Int? {
    val hex = raw.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    return hex.toInt(16)
}

private fun formatAccentHex(argb: Long): String = "#%06X".format(argb and 0xFFFFFFL)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColourPicker(accent: Long, onAccent: (Long) -> Unit) {
    var hexInput by rememberSaveable { mutableStateOf(formatAccentHex(accent)) }
    LaunchedEffect(accent) { hexInput = formatAccentHex(accent) }
    val previewRgb = parseHexRgb(hexInput)
    val previewArgb = previewRgb?.let { 0xFF000000L or it.toLong() }
    val customSelected = AccentChoices.none { it.first == accent }
    val swatch = ACCENT_SWATCH_DP.dp
    val gap = ACCENT_SWATCH_GAP_DP.dp
    // Wide enough for all presets plus the optional custom swatch on one row (see accentPickerWidthDp).
    Column(Modifier.width(accentPickerWidthDp().dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            AccentChoices.forEach { (argb, _) ->
                Box(
                    Modifier.size(swatch).clip(CircleShape).background(Color(argb))
                        .border(3.dp, if (accent == argb) C.Text else Color.Transparent, CircleShape)
                        .clickable { onAccent(argb) },
                )
            }
            if (customSelected) {
                Box(
                    Modifier.size(swatch).clip(CircleShape).background(Color(accent))
                        .border(3.dp, C.Text, CircleShape),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(Color(previewArgb ?: accent))
                    .border(3.dp, if (previewArgb != null) C.Text else C.Line, CircleShape),
            )
            TextBox(hexInput, { hexInput = it }, Modifier.width(180.dp))
            DButton(
                text = "Apply",
                onClick = {
                    val rgb = parseHexRgb(hexInput) ?: return@DButton
                    val next = 0xFF000000L or rgb.toLong()
                    hexInput = formatAccentHex(next)
                    onAccent(next)
                },
                style = if (previewRgb != null) BtnStyle.Primary else BtnStyle.Lightest,
                height = 52.dp,
                textSize = 16,
            )
        }
        if (hexInput.isNotBlank() && previewRgb == null) {
            Txt("Enter a colour as #RRGGBB", 13, color = C.Alert)
        }
    }
}

@Composable
private fun TextBox(value: String, onChange: (String) -> Unit, modifier: Modifier, numeric: Boolean = false) {
    var text by remember(value) { mutableStateOf(value) }
    Box(modifier.height(52.dp).clip(Shape10).background(C.Card2).border(1.dp, C.Line, Shape10).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        BasicTextField(
            text,
            { text = it; onChange(it) },
            singleLine = true,
            textStyle = TextStyle(color = C.Text, fontSize = 17.sp),
            cursorBrush = SolidColor(C.Text),
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DiagnosticsTab() {
    var subTab by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Txt("Diagnostics", 32, FontWeight.Medium)
            Segmented(listOf("Car connection", "Car explorer", "ADAS watcher"), subTab, { subTab = it }, Modifier.width(680.dp))
        }
        when (subTab) {
            1 -> ExplorerScreen()
            2 -> DiagnosticsAdasView()
            else -> DiagnosticsSystemView()
        }
    }
}

@Composable
private fun DiagnosticsSystemView() {
    val ctx = LocalContext.current
    val c = ctx.container
    val car = rememberCar()
    val adapterStatus by c.carAdapter.status.collectAsState()
    val mediaAccess by c.media.hasAccess.collectAsState()
    val motion by c.motion.motion.collectAsState()
    val aaAppReady by c.media.aaAppServiceReady.collectAsState()
    val aaSvcReady by c.media.aaServiceReady.collectAsState()
    val aaConnected by c.media.androidAutoConnected.collectAsState()
    val aaNavApp by c.media.aaNavAppActive.collectAsState()
    val aaProjectionError by c.media.aaProjectionError.collectAsState()

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(560.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Txt("Car connection", 24, FontWeight.Medium)
            // The answer first, in plain words: is the car talking to the app, and what isn't answering?
            val adapterList = c.carAdapter.adapters.values.toList()
            val okCount = adapterList.count { it.iface != null }
            val missing = adapterList.filter { it.iface == null }.map { adapterTitle(it.name).substringBefore(" (") }
            Panel(Modifier.fillMaxWidth(), spacing = 6.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (adapterList.isEmpty()) C.Alert else if (missing.isEmpty()) C.Ok else C.Warn))
                    Txt(
                        when {
                            adapterList.isEmpty() -> "Not connected to the car yet"
                            missing.isEmpty() -> "Everything is connected"
                            else -> "$okCount of ${adapterList.size} car connections working"
                        },
                        18, FontWeight.Medium,
                    )
                }
                if (missing.isNotEmpty() && adapterList.isNotEmpty()) {
                    Txt("Not answering on this car: ${missing.joinToString(", ")}. Features that need them stay hidden; that's normal for some models.", 14, color = C.Text2, maxLines = 3)
                }
                Txt(
                    "GPS ${if (motion.hasGps) "working" else "no signal yet"}  ·  Tilt sensor ${if (motion.hasTiltSensor) "working" else "not found"}  ·  Now-playing access ${if (mediaAccess) "allowed" else "not allowed"}",
                    14, color = C.Text2, maxLines = 2,
                )
            }
            Panel(Modifier.weight(1f).fillMaxWidth(), spacing = 0.dp) {
                Txt(adapterStatus, 15, color = C.Text2, maxLines = 2, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn {
                    val adapters = adapterList
                    items(adapters) { a ->
                        val detail = if (a.iface != null) "Working" else if (a.error.isNullOrBlank() || a.error.contains("no adapter", true)) "Not provided by this car" else a.error
                        ProbeRow(adapterTitle(a.name), detail, if (a.iface != null) Status.OK else Status.OFF)
                    }
                    val loaded = c.bydAuto.loaded()
                    val failed = c.bydAuto.failed()
                    items(loaded.keys.toList()) { k -> ProbeRow("BYD device: $k", "Ready to use", Status.OK) }
                    items(failed.keys.toList()) { k -> ProbeRow("BYD device: $k", failed[k] ?: "", Status.OFF) }
                    item { ProbeRow("Now-playing access", "Lets the app show what's playing", if (mediaAccess) Status.OK else Status.OFF) }
                    item {
                        val appDetail = when {
                            !aaAppReady -> "IAndroidAutoAppManager unavailable"
                            aaNavApp -> "AA session active · navigation/map active"
                            aaConnected -> "AA session active"
                            else -> "IAndroidAutoAppManager ready · idle"
                        }
                        ProbeRow("Android Auto: status", appDetail, if (aaAppReady) Status.OK else Status.OFF)
                    }
                    item {
                        val videoDetail = when {
                            aaProjectionError != null -> "Error: $aaProjectionError"
                            aaSvcReady -> "IAndroidAutoServiceManager connected"
                            else -> "IAndroidAutoServiceManager unavailable"
                        }
                        ProbeRow("Android Auto: map video", videoDetail, if (aaSvcReady && aaProjectionError == null) Status.OK else Status.OFF)
                    }
                    item {
                        val helperCtl by com.sharkhome.launcher.system.WakeHelperControl.status.collectAsState()
                        LaunchedEffect(Unit) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.sharkhome.launcher.system.WakeHelperControl.refresh(ctx)
                            }
                        }
                        val detail = when {
                            !helperCtl.installed -> "Not installed"
                            !helperCtl.supported -> "Installed, too old to switch from SharkOS-CE"
                            helperCtl.enabled -> "On"
                            else -> "Off"
                        }
                        ProbeRow("Wake helper", detail, if (helperCtl.installed && helperCtl.enabled) Status.OK else Status.OFF)
                    }
                    item { ProbeRow("GPS", "Position, speed and heading", if (motion.hasGps) Status.OK else Status.OFF) }
                    item { ProbeRow("Tilt sensor", "Pitch and roll (accelerometer)", if (motion.hasTiltSensor) Status.OK else Status.OFF) }
                }
            }
            Txt("Check again re-tests every connection. Save report writes a text file you can send when asking for help.", 13, color = C.Text2, maxLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallButton("Check again", { c.vehicle.reprobe() }, Modifier.weight(1.2f))
                SmallButton("Save report", {
                    Toast.makeText(ctx, ReportExporter.save(ctx, c.vehicle.report()), Toast.LENGTH_LONG).show()
                }, Modifier.weight(1.2f), primary = true)
                SmallButton("Share", { ReportExporter.share(ctx, c.vehicle.report()) }, Modifier.weight(0.8f))
            }
            val diagScope = rememberCoroutineScope()
            var mediaGrantBusy by remember { mutableStateOf(false) }
            var allGrantBusy by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!mediaAccess) {
                    SmallButton(
                        if (mediaGrantBusy) "Enabling media…" else "Allow media access (ADB)",
                        {
                            if (mediaGrantBusy || allGrantBusy) return@SmallButton
                            diagScope.launch {
                                mediaGrantBusy = true
                                c.media.enableAccessWithAdb()
                                mediaGrantBusy = false
                            }
                        },
                        Modifier.weight(1f),
                        primary = true,
                    )
                }
                SmallButton(
                    if (allGrantBusy) "Granting permissions…" else "Grant SharkOS-CE permissions (ADB)",
                    {
                        if (mediaGrantBusy || allGrantBusy) return@SmallButton
                        diagScope.launch {
                            allGrantBusy = true
                            val res = AppPermissions(ctx, c.adb).grantSelfAllPermissions()
                            c.media.start()
                            c.motion.start()
                            Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show()
                            allGrantBusy = false
                        }
                    },
                    Modifier.weight(1f),
                    primary = mediaAccess,
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Txt("Signals", 24, FontWeight.Medium)
            Txt(
                "The live readings the app uses. The big number is what the app shows; the number in brackets is the raw value the car sends. A dash means the car didn't answer.",
                14, color = C.Text2, maxLines = 2,
            )
            var signalQuery by rememberSaveable { mutableStateOf("") }
            SearchField(signalQuery, { signalQuery = it }, "Search signals, e.g. speed, tyre, battery")
            Panel(Modifier.weight(1f).fillMaxWidth(), spacing = 0.dp) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Txt("Signal", 13, color = C.Text2, modifier = Modifier.width(220.dp))
                    Txt("Value (raw from the car)", 13, color = C.Text2, modifier = Modifier.width(260.dp))
                    Txt("Where it comes from", 13, color = C.Text2, modifier = Modifier.weight(1f))
                }
                LazyColumn {
                    items(car.readings.values.filter { signalQuery.isBlank() || it.key.contains(signalQuery.trim(), ignoreCase = true) }) { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Txt(r.key, 15, FontWeight.Medium, modifier = Modifier.width(220.dp))
                            Txt(
                                if (r.raw != null) "${r.value.fmt(2)}  (raw ${r.raw.fmt(0)}${car.label(r.key)?.let { " · $it" } ?: ""})" else "—",
                                15, color = if (r.raw != null) C.Text else C.Text2, modifier = Modifier.width(260.dp),
                            )
                            Txt(r.source ?: r.error ?: "", 13, color = C.Text2, modifier = Modifier.weight(1f), maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsAdasView() {
    val ctx = LocalContext.current
    val c = ctx.container
    val watcher = c.adasWatcher
    val on by watcher.enabled.collectAsState()
    val watchAll by watcher.watchAll.collectAsState()
    val live by watcher.live.collectAsState()
    val status by watcher.status.collectAsState()
    prefsTick()

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Panel(Modifier.fillMaxWidth(), spacing = 10.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt("ADAS watcher", 22, FontWeight.Medium)
                    Txt(
                        "Off by default. When on, SharkOS reads driver-monitor, lane-keeping and safety-assist values every second and logs only changes. Use this to compare BYD's own buttons with SharkOS.",
                        14, color = C.Text2, maxLines = 3,
                    )
                }
                PillSwitch(on, { watcher.setEnabled(it) })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt("Watch all ADAS getters", 16, FontWeight.Medium)
                    Txt(
                        "Off by default. Also polls every zero-arg int/boolean getter on DiPilot and ADAS, still change-only, so a BYD toggle can reveal a getter that is not in the named list.",
                        13, color = C.Text2, maxLines = 3,
                    )
                }
                PillSwitch(watchAll, { watcher.setWatchAll(it) })
            }
            Txt("Status: $status", 14, color = C.Text2)
            Txt("Working log: ${com.sharkhome.launcher.car.AdasWatchLog.PUBLIC_PATH}", 13, color = C.Text2, maxLines = 2)
            Txt("Save to Downloads, then: ${com.sharkhome.launcher.car.AdasWatchLog.ADB_PULL}", 13, color = C.Text2, maxLines = 2)
            Txt("Saved name: sharkos-adas-YYYYMMDD-HHMMSS.log", 13, color = C.Text2)
            Txt("Logcat: adb logcat -v time -s SharkAdas:V SharkCar:V", 13, color = C.Text2)
            val saveScope = rememberCoroutineScope()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallButton("Clear ADAS log", {
                    watcher.clearLog()
                    Toast.makeText(ctx, "ADAS log cleared", Toast.LENGTH_SHORT).show()
                }, Modifier.weight(1f))
                SmallButton("Save ADAS log to Downloads", {
                    saveScope.launch {
                        val path = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { watcher.saveToDownloads(ctx) }
                        Toast.makeText(
                            ctx,
                            path ?: if (!watcher.logPresent()) "No ADAS log yet. Turn the watcher on first." else "Couldn't save the ADAS log to Downloads",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }, Modifier.weight(1.4f), primary = true)
                SmallButton("Share ADAS log", {
                    if (!watcher.logPresent()) Toast.makeText(ctx, "No ADAS log yet. Turn the watcher on first.", Toast.LENGTH_LONG).show()
                    else watcher.share(ctx)
                }, Modifier.weight(1f))
            }
        }
        Panel(Modifier.weight(1f).fillMaxWidth(), spacing = 0.dp) {
            Txt("Live values", 18, FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
            if (!on) {
                Txt("Turn the watcher on to see live driver-monitor, lane-keeping and safety-assist readings.", 14, color = C.Text2)
            } else if (live.isEmpty()) {
                Txt("Waiting for the first snapshot…", 14, color = C.Text2)
            } else {
                LazyColumn {
                    items(live) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Txt(row.name, 15, FontWeight.Medium, modifier = Modifier.width(220.dp))
                            Txt(row.value, 15, modifier = Modifier.width(120.dp))
                            Txt(row.source, 13, color = C.Text2, modifier = Modifier.weight(1f), maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

private enum class Status { OK, OFF }

/** Plain names for the car's data connections (the technical name stays in brackets). */
private fun adapterTitle(name: String): String = when (name) {
    "hvac" -> "Climate (hvac)"
    "body" -> "Doors, windows & lights (body)"
    "setting" -> "Car settings (setting)"
    "seat" -> "Seats (seat)"
    "power" -> "Power system (power)"
    "cabin" -> "Cabin & pedals (cabin)"
    "assist" -> "Driver assistance (assist)"
    "general" -> "Trip & energy (general)"
    "sensor" -> "Sensors (sensor)"
    "cloud" -> "Motors & connected data (cloud)"
    "battery_service" -> "Software updates (battery_service)"
    else -> name
}

@Composable
private fun ProbeRow(name: String, detail: String, status: Status) {
    // Tighter rows so all eleven car adapters fit in the Car connection panel without a half-cut row at the bottom.
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(name, 16, FontWeight.Medium)
            // "com.ts.lib.caradapter." is the same on every adapter; leaving it off keeps the line short enough to sit
            // beside the Connected chip at any text size.
            Txt(detail.removePrefix("com.ts.lib.caradapter."), 13, color = C.Text2, maxLines = 1)
        }
        val (bg, fg, text) = when (status) {
            Status.OK -> Triple(C.SurfaceRaised, C.Ink, "Connected")
            Status.OFF -> Triple(Color.Transparent, C.InkMuted, "Unavailable")
        }
        Box(Modifier.clip(Shape10).background(bg).padding(horizontal = 12.dp, vertical = 6.dp)) { Txt(text, 14, FontWeight.Medium, fg) }
    }
}

@Composable
private fun AboutTab() {
    val ctx = LocalContext.current
    val c = ctx.container
    val p = c.prefs
    val updater = c.updater
    prefsTick()
    val state by updater.state.collectAsState()
    val adbState by c.adb.state.collectAsState()
    val adbConnected = adbState == LocalAdb.State.CONNECTED
    val accent = LocalAccent.current
    val version = updater.currentVersionName()
    val versionCode = updater.currentVersionCode()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        com.sharkhome.launcher.ui.components.SupportCard()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt("Updates", 32, FontWeight.Medium)
                T("Installed v$version (build $versionCode) · BYD DiLink (Shark 6)", 15, color = C.InkMuted)
            }
            DButton(
                text = if (state is AppUpdater.State.Checking) "Checking…" else "Check for updates",
                onClick = { updater.checkForUpdates() },
                style = BtnStyle.Primary,
                height = 50.dp,
                textSize = 16,
            )
            DButton(
                text = "Releases ↗",
                onClick = { updater.openReleasesPage() },
                style = BtnStyle.Lightest,
                height = 50.dp,
                textSize = 16,
            )
        }

        // GitHub Release Updater card
        Panel(Modifier.fillMaxWidth(), spacing = 14.dp) {
            val normalizedRepo = AppUpdater.normalizeRepo(p.githubRepo)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DsIcon(Ic.Download, accent, 24.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("GitHub Release Updater", 20, FontWeight.SemiBold)
                    T(
                        normalizedRepo?.let { "github.com/$it/releases" } ?: "Invalid repository — enter owner/repo below",
                        14,
                        color = if (normalizedRepo != null) C.InkMuted else C.Alert,
                    )
                }
                val (badgeBg, badgeFg, badgeText) = when (val s = state) {
                    AppUpdater.State.Idle -> Triple(C.SurfaceRaised, C.InkSecondary, "Ready")
                    AppUpdater.State.Checking -> Triple(C.SurfaceRaised, accent, "Checking")
                    is AppUpdater.State.UpToDate -> Triple(C.Ok.copy(alpha = 0.16f), C.Ok, "Up to date")
                    is AppUpdater.State.UpdateAvailable -> Triple(
                        if (s.release.prerelease) C.Warn.copy(alpha = 0.18f) else accent.copy(alpha = 0.18f),
                        if (s.release.prerelease) C.Warn else accent,
                        if (s.release.prerelease) "Pre-release ${s.release.tagName}" else "Update ${s.release.tagName}",
                    )
                    is AppUpdater.State.Downloading -> Triple(accent.copy(alpha = 0.18f), accent, "Downloading")
                    is AppUpdater.State.ReadyToInstall -> Triple(C.Ok.copy(alpha = 0.16f), C.Ok, "Ready to install")
                    is AppUpdater.State.Installing -> Triple(accent.copy(alpha = 0.18f), accent, "Installing")
                    is AppUpdater.State.SavedToDownloads -> Triple(C.Ok.copy(alpha = 0.16f), C.Ok, "Saved")
                    is AppUpdater.State.Error -> Triple(C.Alert.copy(alpha = 0.16f), C.Alert, "Error")
                }
                Box(Modifier.clip(Shape10).background(badgeBg).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    T(badgeText, 14, FontWeight.SemiBold, badgeFg)
                }
            }

            Hairline()

            when (val s = state) {
                AppUpdater.State.Idle -> {
                    T(
                        "With USB debugging on, an update installs in one tap and keeps your settings.",
                        15,
                        color = C.InkSecondary,
                        maxLines = 3,
                    )
                }

                AppUpdater.State.Checking -> {
                    ThinBar(null, color = accent, height = 6.dp)
                    T("Checking GitHub…", 15, color = C.InkSecondary)
                }

                is AppUpdater.State.UpToDate -> {
                    T(
                        "You are running v${s.currentVersion}, which matches the latest release (${s.release.tagName}${s.release.publishedAt.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}).",
                        15,
                        color = C.InkSecondary,
                        maxLines = 3,
                    )
                    if (s.release.notes.isNotBlank()) {
                        ReleaseNotesBox(s.release.notes)
                    }
                }

                is AppUpdater.State.UpdateAvailable -> {
                    val asset = s.release.apkAsset
                    T(
                        "${s.release.title}  ·  v${s.currentVersion} → ${s.release.tagName}${s.release.publishedAt.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}",
                        17,
                        FontWeight.Medium,
                    )
                    if (s.release.notes.isNotBlank()) {
                        ReleaseNotesBox(s.release.notes)
                    }
                    if (asset != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DButton(
                                text = "Update now (${formatBytes(asset.sizeBytes)})",
                                onClick = { updater.downloadAndInstall(s.release) },
                                style = BtnStyle.Primary,
                                height = 52.dp,
                                textSize = 16,
                            )
                            DButton(
                                text = "Download only",
                                onClick = { updater.downloadUpdate(s.release) },
                                style = BtnStyle.Lightest,
                                height = 52.dp,
                                textSize = 16,
                            )
                            T(asset.name, 14, color = C.InkMuted, modifier = Modifier.weight(1f))
                        }
                    } else {
                        T(
                            "Release ${s.release.tagName} does not have an .apk asset attached yet.",
                            15,
                            color = C.Warn,
                            maxLines = 2,
                        )
                    }
                }

                is AppUpdater.State.Downloading -> {
                    val frac = if (s.totalBytes > 0L) (s.bytesRead.toFloat() / s.totalBytes.toFloat()).coerceIn(0f, 1f) else null
                    val pctText = frac?.let { "${(it * 100).toInt()}%" } ?: "…"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        T("Downloading ${s.release.apkAsset?.name ?: s.release.tagName}", 16, FontWeight.Medium, modifier = Modifier.weight(1f))
                        T(
                            "$pctText  ·  ${formatBytes(s.bytesRead)}${if (s.totalBytes > 0L) " / ${formatBytes(s.totalBytes)}" else ""}",
                            15,
                            color = C.InkSecondary,
                        )
                    }
                    ThinBar(frac, color = accent, height = 8.dp)
                }

                is AppUpdater.State.ReadyToInstall -> {
                    T(
                        "Downloaded ${s.apkFile.name} (${formatBytes(s.apkFile.length())}) for ${s.release.tagName}.",
                        16,
                        FontWeight.Medium,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DButton(
                            text = if (adbConnected) "Install silently via ADB" else "Install update",
                            onClick = { updater.installApk(s.release, s.apkFile) },
                            style = BtnStyle.Primary,
                            height = 52.dp,
                            textSize = 16,
                        )
                        DButton(
                            text = "Save to Downloads",
                            onClick = { updater.exportToDownloads(s.release, s.apkFile) },
                            style = BtnStyle.Lightest,
                            height = 52.dp,
                            textSize = 16,
                        )
                    }
                    T(
                        "Turn on USB debugging to install in one tap. Without it, Android's own installer opens.",
                        13,
                        color = C.InkMuted,
                        maxLines = 3,
                    )
                }

                is AppUpdater.State.Installing -> {
                    ThinBar(null, color = accent, height = 6.dp)
                    T(
                        if (s.viaAdb) "Installing ${s.release.tagName}. SharkOS-CE will restart by itself."
                        else "Opening installer for ${s.release.tagName}…",
                        15,
                        color = C.InkSecondary,
                        maxLines = 2,
                    )
                }

                is AppUpdater.State.SavedToDownloads -> {
                    T("Saved APK to ${s.location}", 16, FontWeight.Medium, C.Ok)
                    T(
                        "Open Apps › Install apps › Files to install the saved file.",
                        14,
                        color = C.InkSecondary,
                        maxLines = 2,
                    )
                }

                is AppUpdater.State.Error -> {
                    T(s.message, 15, FontWeight.Medium, C.Alert, maxLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DButton(
                            text = "Retry check",
                            onClick = { updater.checkForUpdates() },
                            style = BtnStyle.Lightest,
                            height = 46.dp,
                            textSize = 15,
                        )
                    }
                }
            }
        }

        // SharkOS-CE helper check
        val helperState by updater.helper.collectAsState()
        LaunchedEffect(Unit) {
            while (true) {
                updater.refreshHelper() // also notices the install finishing in Android's installer
                kotlinx.coroutines.delay(3000)
            }
        }
        Panel(Modifier.fillMaxWidth(), spacing = 14.dp) {
            val (hBg, hFg, hText) = when (helperState) {
                AppUpdater.HelperState.Installed -> Triple(C.Ok.copy(alpha = 0.16f), C.Ok, "Installed")
                AppUpdater.HelperState.Missing -> Triple(C.Warn.copy(alpha = 0.18f), C.Warn, "Not installed")
                AppUpdater.HelperState.Downloading -> Triple(accent.copy(alpha = 0.18f), accent, "Downloading")
                AppUpdater.HelperState.Installing -> Triple(accent.copy(alpha = 0.18f), accent, "Installing")
                is AppUpdater.HelperState.Error -> Triple(C.Alert.copy(alpha = 0.16f), C.Alert, "Error")
                AppUpdater.HelperState.Unknown -> Triple(C.SurfaceRaised, C.InkSecondary, "Checking")
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DsIcon(Ic.Download, accent, 24.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("Wake helper", 20, FontWeight.SemiBold)
                    T("Reopens SharkOS-CE when the car wakes from sleep", 14, color = C.InkMuted)
                }
                Box(Modifier.clip(Shape10).background(hBg).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    T(hText, 14, FontWeight.SemiBold, hFg)
                }
            }
            when (val h = helperState) {
                AppUpdater.HelperState.Missing, is AppUpdater.HelperState.Error -> {
                    if (h is AppUpdater.HelperState.Error) T(h.message, 15, FontWeight.Medium, C.Alert, maxLines = 3)
                    else T(
                        "Without it, SharkOS-CE won't come back on its own after the car sleeps. Download it from the latest GitHub release and install it.",
                        15, color = C.InkSecondary, maxLines = 3,
                    )
                    DButton(
                        text = "Install the wake helper",
                        onClick = { updater.downloadHelper() },
                        style = BtnStyle.Primary,
                        height = 52.dp,
                        textSize = 16,
                    )
                }
                AppUpdater.HelperState.Downloading, AppUpdater.HelperState.Installing -> ThinBar(null, color = accent, height = 6.dp)
                else -> {}
            }
            val helperCtl by com.sharkhome.launcher.system.WakeHelperControl.status.collectAsState()
            val helperScope = rememberCoroutineScope()
            LaunchedEffect(helperState) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.sharkhome.launcher.system.WakeHelperControl.refresh(ctx)
                }
            }
            Hairline()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("Wake helper", 16, FontWeight.Medium)
                    T(
                        when {
                            !helperCtl.installed -> "Install the helper to use this switch"
                            !helperCtl.supported -> helperCtl.note
                            helperCtl.enabled -> "On — reopens SharkOS-CE after standby"
                            else -> "Off — helper stays installed but does not start on boot"
                        },
                        13, color = C.InkMuted, maxLines = 3,
                    )
                }
                PillSwitch(
                    helperCtl.enabled && helperCtl.installed,
                    { want ->
                        if (!helperCtl.installed) return@PillSwitch
                        helperScope.launch {
                            com.sharkhome.launcher.system.WakeHelperControl.setEnabled(ctx, want, c.adb)
                        }
                    },
                )
            }
            if (helperCtl.installed && !helperCtl.supported) {
                T(helperCtl.note, 13, color = C.Warn, maxLines = 3)
            }
        }

        // GitHub repo & auto-check settings
        Panel(Modifier.fillMaxWidth(), spacing = 14.dp) {
            T("Update source & behaviour", 20, FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("GitHub repository (owner/repo)", 16, FontWeight.Medium)
                    T("Where updates come from", 13, color = C.InkMuted)
                }
                TextBox(p.githubRepo, { p.githubRepo = it }, Modifier.width(360.dp))
                DButton(
                    text = "Reset",
                    onClick = { p.githubRepo = AppUpdater.DEFAULT_REPO },
                    style = BtnStyle.Lightest,
                    height = 52.dp,
                    textSize = 15,
                )
            }
            Hairline()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("Auto-check on startup", 16, FontWeight.Medium)
                    T("At most every 6 hours", 13, color = C.InkMuted)
                }
                PillSwitch(p.autoCheckUpdates, { p.autoCheckUpdates = it })
            }
        }

        com.sharkhome.launcher.ui.components.ReportCard()

        // App info
        Panel(Modifier.fillMaxWidth(), spacing = 12.dp) {
            StatRow("Version", "$version ($versionCode)")
            StatRow("Package", ctx.packageName)
            StatRow("Platform", "BYD DiLink (Shark 6)")
            StatRow("Local ADB", if (adbConnected) "Connected (127.0.0.1:5555)" else "Disconnected", if (adbConnected) C.Ok else C.Text2)
        }
    }
}

@Composable
private fun ReleaseNotesBox(notes: String) {
    Column(
        Modifier.fillMaxWidth().clip(Shape10).background(C.Card2).border(1.dp, C.Line, Shape10).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        T("Release notes", 12, FontWeight.SemiBold, C.InkMuted, spacing = 0.06f)
        T(notes, 14, color = C.InkSecondary, maxLines = 10, lineHeight = 20)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(java.util.Locale.getDefault(), "%.1f MB", mb)
    else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
}
