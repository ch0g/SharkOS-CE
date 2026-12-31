package com.sharkhome.launcher.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sharkhome.launcher.StartupService
import com.sharkhome.launcher.container
import com.sharkhome.launcher.settings.AppTab
import com.sharkhome.launcher.settings.Prefs
import com.sharkhome.launcher.ui.AccentChoices
import com.sharkhome.launcher.ui.C
import com.sharkhome.launcher.ui.LocalAccent
import com.sharkhome.launcher.ui.Palette
import com.sharkhome.launcher.ui.SizeLabels
import com.sharkhome.launcher.ui.components.BtnStyle
import com.sharkhome.launcher.ui.components.CarImage
import com.sharkhome.launcher.ui.components.CarPaints
import com.sharkhome.launcher.ui.components.DButton
import com.sharkhome.launcher.ui.components.DsIcon
import com.sharkhome.launcher.ui.components.Ic
import com.sharkhome.launcher.ui.components.LineSegmented
import com.sharkhome.launcher.ui.components.PillSwitch
import com.sharkhome.launcher.ui.components.Radius4
import com.sharkhome.launcher.ui.components.T
import com.sharkhome.launcher.ui.components.prefsTick

val AppTab.icon: Ic
    get() = when (this) {
        AppTab.CLIMATE -> Ic.Fan
        AppTab.CONTROLS -> Ic.Sliders
        AppTab.DRIVE -> Ic.OffRoad
        AppTab.CLUSTER -> Ic.Gauges
        AppTab.CAMP -> Ic.Tent
        AppTab.APPS -> Ic.Apps
        AppTab.CAR -> Ic.Vehicle
        AppTab.DASHCAM -> Ic.DashCam
        AppTab.HOME_ASSISTANT -> Ic.HomeAssistant
    }

/** The tabs in use. Home Assistant only counts once it has been asked for: its tab stays hidden until then. */
fun Prefs.chosenTabs(): Set<AppTab> =
    AppTab.entries.filter { tabOn(it) && (it != AppTab.HOME_ASSISTANT || haTabVisible || haHasDetails) }.toSet()

/** Switches [tab] on or off, with its background work (see AppTab). */
fun Prefs.chooseTab(tab: AppTab, on: Boolean) {
    if (tab == AppTab.HOME_ASSISTANT && on) haTabVisible = true
    if (tabOn(tab) != on) setTab(tab, on)
}

/** The tabs as a grid of on/off cards: the wizard's third step and Settings › Tabs. */
@Composable
fun TabChooser(chosen: Set<AppTab>, onToggle: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AppTab.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { tab ->
                    val on = tab in chosen
                    Row(
                        Modifier.weight(1f).height(124.dp).clip(Radius4).background(if (on) C.SurfaceCard else C.Surface)
                            .border(if (on) 2.dp else 1.dp, if (on) accent else C.Line, Radius4)
                            .clickable(onClickLabel = tab.label) { onToggle(tab) }.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        DsIcon(tab.icon, if (on) accent else C.InkMuted, 34.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            T(tab.label, 20, FontWeight.Medium, if (on) C.Ink else C.InkMuted)
                            T(tab.about, 14, color = C.InkMuted, maxLines = 2)
                        }
                        PillSwitch(on, { onToggle(tab) })
                    }
                }
            }
        }
    }
}

/** What leaving a tab out changes elsewhere; null when there is nothing to say. */
private fun offNote(off: Set<AppTab>): String? = listOfNotNull(
    if (AppTab.CONTROLS in off) "Without Controls, remembered car settings aren't put back at start." else null,
    if (AppTab.CLUSTER in off) "Without Cluster, the side cameras don't show with the indicators." else null,
    if (AppTab.DASHCAM in off) {
        val live = listOf(AppTab.DRIVE, AppTab.CLUSTER).filter { it !in off }.joinToString(" and ") { it.label }
        "Without DashCam, nothing is recorded." + if (live.isEmpty()) "" else " Live cameras still work in $live."
    } else null,
).takeIf { it.isNotEmpty() }?.joinToString(" ")

/** Settings › Tabs. */
@Composable
fun TabsSettingsScreen() {
    val prefs = LocalContext.current.container.prefs
    prefsTick()
    val chosen = prefs.chosenTabs()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("Tabs", 32, FontWeight.Medium, lineHeight = 38)
                T("A tab that's off leaves the menu and stops working in the background. Its settings and recordings are kept.", 16, color = C.InkMuted, maxLines = 2)
            }
            DButton("Run setup again", { prefs.setupDone = false }, height = 60.dp)
        }
        TabChooser(chosen, { prefs.chooseTab(it, it !in chosen) }, Modifier.fillMaxWidth())
        offNote(AppTab.entries.toSet() - chosen)?.let { T(it, 16, color = C.InkSecondary, maxLines = 3) }
    }
}

private val STEPS = listOf("Look", "Your ute", "Tabs", "Home screen", "Start-up")

/**
 * First-run setup. Look and ute choices apply as they are tapped, so the wizard itself is the preview; tabs and the home
 * layout apply at the end, so nothing starts or stops while the driver is still deciding. Skip keeps everything as it is.
 */
@Composable
fun SetupWizard() {
    val ctx = LocalContext.current
    val c = ctx.container
    val p = c.prefs
    prefsTick()
    var step by rememberSaveable { mutableStateOf(0) }
    var tabs by remember { mutableStateOf(p.chosenTabs()) }
    // null keeps the layout already on the home screen (only offered when there is one).
    val hasLayout = remember { p.homeGrid != null }
    var layout by remember { mutableStateOf(if (hasLayout) null else HOME_LAYOUT_PRESETS.first().second) }

    fun finish() {
        AppTab.entries.forEach { p.chooseTab(it, it in tabs) }
        layout?.let { raw ->
            val g = GridPreset.fromId(p.homeGridSize)
            val s = serializeGrid(rescaleGrid(parseGrid(raw), GRID_COLS, GRID_ROWS, g.cols, g.rows))
            p.homeGrid = s; p.homeGridBase = s; p.homeGridBaseSize = g.id
        }
        p.supportShownBuild = com.sharkhome.launcher.BuildConfig.VERSION_CODE // no "Thanks for updating" right after a first setup
        p.setupDone = true
        Toast.makeText(ctx, "You can change any of this in Settings", Toast.LENGTH_LONG).show()
    }

    BackHandler { if (step > 0) step-- }
    Column(Modifier.fillMaxSize().background(C.Surface).padding(horizontal = 56.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            T(
                when (step) {
                    0 -> "Choose a look"
                    1 -> "What does your Shark look like?"
                    2 -> "Which tabs do you want?"
                    3 -> "Pick a home screen"
                    else -> "When the car starts"
                },
                36, FontWeight.Medium, lineHeight = 44, modifier = Modifier.weight(1f),
            )
            // Where you are; steps already seen can be tapped to go back.
            STEPS.forEachIndexed { i, name ->
                Column(
                    Modifier.width(128.dp).clickable(enabled = i < step) { step = i }.padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(Radius4).background(if (i <= step) LocalAccent.current else C.ControlOff))
                    T(name, 14, if (i == step) FontWeight.Medium else FontWeight.Normal, if (i == step) C.Ink else C.InkMuted)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            when (step) {
                0 -> LookStep(p)
                1 -> UteStep(p)
                2 -> {
                    TabChooser(tabs, { tabs = if (it in tabs) tabs - it else tabs + it }, Modifier.fillMaxWidth())
                    T(offNote(AppTab.entries.toSet() - tabs) ?: "Tabs you leave out don't run in the background.", 17, color = C.InkSecondary, maxLines = 3)
                }
                3 -> HomeStep(p, layout, hasLayout) { layout = it }
                else -> StartStep(p)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DButton("Skip setup", { p.supportShownBuild = com.sharkhome.launcher.BuildConfig.VERSION_CODE; p.setupDone = true }, height = 68.dp)
            Box(Modifier.weight(1f))
            if (step > 0) DButton("Back", { step-- }, height = 68.dp, minWidth = 180.dp)
            DButton(if (step == STEPS.lastIndex) "Finish" else "Next", { if (step == STEPS.lastIndex) finish() else step++ },
                style = BtnStyle.Primary, height = 68.dp, minWidth = 240.dp, textSize = 20)
        }
    }
}

@Composable
private fun LookStep(p: Prefs) {
    prefsTick()   // each step redraws on its own when a choice is stored
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for ((id, name, note) in listOf(
            Triple("auto", "Auto", "Follows the car's day and night"), Triple("light", "Light", "Best in full sun"),
            Triple("dark", "Dark", "Easy on the eyes"), Triple("shark", "Shark blue", "Dark, in deep-sea blue"),
        )) {
            val sel = p.themeMode == id
            Column(
                Modifier.weight(1f).clip(Radius4).border(if (sel) 3.dp else 1.dp, if (sel) accent else C.Line, Radius4)
                    .clickable { p.themeMode = id },
            ) {
                // Auto shows half of each.
                Row(Modifier.fillMaxWidth().height(230.dp)) {
                    if (id == "auto") {
                        ThemeSample(Palette.Light, accent, Modifier.weight(1f)); ThemeSample(Palette.Dark, accent, Modifier.weight(1f))
                    } else ThemeSample(when (id) { "light" -> Palette.Light; "dark" -> Palette.Dark; else -> Palette.Shark }, accent, Modifier.weight(1f))
                }
                Column(Modifier.fillMaxWidth().background(C.SurfaceCard).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T(name, 20, FontWeight.Medium)
                    T(note, 14, color = C.InkMuted)
                }
            }
        }
    }
    WizardRow("Accent colour") {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            AccentChoices.forEach { (argb, name) ->
                Box(
                    Modifier.size(64.dp).clip(CircleShape).border(4.dp, if (p.accent == argb) C.Ink else Color.Transparent, CircleShape)
                        .padding(7.dp).clip(CircleShape).background(Color(argb)).clickable(onClickLabel = name) { p.accent = argb },
                )
            }
        }
    }
    WizardRow("Seat colours") {
        val modes = listOf("classic", "cyberpunk")
        LineSegmented(
            listOf("Classic", "Cyberpunk"),
            modes.indexOf(p.seatColours).coerceAtLeast(0),
            { p.seatColours = modes[it] },
            Modifier.width(420.dp),
            height = 64.dp,
        )
    }
    WizardRow("Seat button style") {
        val modes = listOf("fill", "outline", "dashes")
        LineSegmented(
            listOf("Fill", "Outline", "Dashes"),
            modes.indexOf(p.seatButtonStyle).coerceAtLeast(0),
            { p.seatButtonStyle = modes[it] },
            Modifier.width(620.dp),
            height = 64.dp,
        )
    }
    WizardRow("Weather icons") {
        val modes = listOf("colour", "cyberpunk", "mono")
        LineSegmented(
            listOf("Colour", "Cyberpunk", "Mono"),
            modes.indexOf(p.weatherIcons).coerceAtLeast(0),
            { p.weatherIcons = modes[it] },
            Modifier.width(620.dp),
            height = 64.dp,
        )
    }
    WizardRow("Text size") { LineSegmented(SizeLabels, p.fontSize, { p.fontSize = it }, Modifier.width(760.dp), height = 64.dp) }
}

/** A few cards and a button drawn in [pal], so a theme can be judged before choosing it. */
@Composable
private fun ThemeSample(pal: Palette, accent: Color, modifier: Modifier) {
    Column(modifier.fillMaxHeight().background(pal.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("22°", 34, FontWeight.Light, pal.ink)
        Box(Modifier.fillMaxWidth().height(58.dp).clip(Radius4).background(pal.surfaceCard).border(1.dp, pal.line, Radius4).padding(12.dp)) {
            Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(Radius4).background(pal.inkMuted))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(44.dp).clip(Radius4).background(accent))
            Box(Modifier.weight(1f).height(44.dp).clip(Radius4).background(pal.btnLightest).border(1.dp, pal.line, Radius4))
        }
    }
}

@Composable
private fun UteStep(p: Prefs) {
    prefsTick()
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
        CarImage(Modifier.weight(1f).height(400.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CarPaints.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { paint ->
                        val sel = (p.carColor ?: CarPaints[0].id) == paint.id
                        Row(
                            Modifier.weight(1f).height(92.dp).clip(Radius4).background(C.SurfaceCard)
                                .border(if (sel) 3.dp else 1.dp, if (sel) accent else C.Line, Radius4)
                                .clickable { p.carColor = paint.id }.padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Box(Modifier.size(48.dp).clip(CircleShape).background(paint.swatch).border(1.dp, C.Line, CircleShape))
                            Column {
                                T(paint.name, 18, FontWeight.Medium)
                                T(paint.market, 14, color = C.InkMuted)
                            }
                        }
                    }
                }
            }
        }
    }
    WizardRow("Driver sits on the") {
        LineSegmented(listOf("Left", "Right"), if (p.driverOnRight) 1 else 0, { p.driverOnRight = it == 1 }, Modifier.width(420.dp), height = 64.dp)
    }
}

@Composable
private fun HomeStep(p: Prefs, layout: String?, hasLayout: Boolean, onPick: (String?) -> Unit) {
    prefsTick()
    val g = GridPreset.fromId(p.homeGridSize)
    val options = buildList {
        if (hasLayout) add(Triple("Keep mine", null as String?, parseGrid(p.homeGrid.orEmpty(), g.cols, g.rows) to g))
        HOME_LAYOUT_PRESETS.forEach { (n, raw) -> add(Triple(n, raw, parseGrid(raw) to GridPreset.STANDARD)) }
    }
    options.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            row.forEach { (name, raw, shape) -> LayoutCard(name, shape.first, shape.second, layout == raw, Modifier.weight(1f)) { onPick(raw) } }
            repeat(3 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
    WizardRow("Menu position") {
        val pos = listOf("left", "right", "top", "bottom")
        LineSegmented(listOf("Left", "Right", "Top", "Bottom"), pos.indexOf(p.navPosition).coerceAtLeast(0), { p.navPosition = pos[it] }, Modifier.width(620.dp), height = 64.dp)
    }
    T("Hold any widget on the home screen to move, resize or swap it.", 17, color = C.InkSecondary)
}

/** A small plan of a home layout, with the widgets that need the internet marked. */
@Composable
private fun LayoutCard(name: String, widgets: List<WidgetSpec>, grid: GridPreset, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val data = widgets.mapNotNull { widgetType(it.type) }.filter { it.data != null }.map { it.title }.distinct()
    Column(
        modifier.clip(Radius4).background(C.SurfaceCard).border(if (selected) 3.dp else 1.dp, if (selected) LocalAccent.current else C.Line, Radius4)
            .clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(170.dp)) {
            val cw = maxWidth / grid.cols
            val ch = maxHeight / grid.rows
            widgets.forEach { w ->
                Box(
                    Modifier.offset(cw * w.x, ch * w.y).size(cw * w.w - 5.dp, ch * w.h - 5.dp).clip(Radius4)
                        .background(C.P.btnLightest).border(1.dp, C.Line, Radius4).padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) { T(widgetType(w.type)?.title ?: "", 12, color = C.InkSecondary) }
            }
        }
        T(name, 20, FontWeight.Medium)
        T(if (data.isEmpty()) "Works without internet" else "Uses data: ${data.joinToString(", ")}", 14, color = C.InkMuted)
    }
}

@Composable
private fun StartStep(p: Prefs) {
    prefsTick()
    val ctx = LocalContext.current
    SwitchRow("Start SharkOS-CE with the car", "Needed for remembered settings and anything that works behind other apps", p.autoStart) {
        p.autoStart = it
        if (it) StartupService.start(ctx)
    }
    SwitchRow("Open it on the screen", "Shows SharkOS-CE instead of BYD's home screen after start-up", p.openOnStart) { p.openOnStart = it }
    SwitchRow("Full screen", "Hides BYD's bar at the bottom. Back and Home move to the menu", p.fullScreenMode) { p.fullScreenMode = it }
    SwitchRow("Look for updates", "Checks GitHub now and then. Uses a little data", p.autoCheckUpdates) { p.autoCheckUpdates = it }
    T(
        "Next, Android asks for permissions: location is for the map, weather and tilt. If it asks \"Allow USB debugging?\", tick Always allow. The cameras, brightness and one-tap installs need it.",
        17, color = C.InkSecondary, maxLines = 3, modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, note: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(100.dp).clip(Radius4).background(C.SurfaceCard).border(1.dp, C.Line, Radius4)
            .clickable { onChange(!on) }.padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            T(title, 20, FontWeight.Medium)
            T(note, 15, color = C.InkMuted)
        }
        PillSwitch(on, onChange)
    }
}

@Composable
private fun WizardRow(title: String, control: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(title, 20, FontWeight.Medium, modifier = Modifier.width(260.dp))
        control()
    }
}
