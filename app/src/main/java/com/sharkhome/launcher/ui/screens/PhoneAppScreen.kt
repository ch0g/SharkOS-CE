package com.sharkhome.launcher.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sharkhome.launcher.container
import com.sharkhome.launcher.ui.C
import com.sharkhome.launcher.ui.LocalAccent
import com.sharkhome.launcher.ui.components.BtnStyle
import com.sharkhome.launcher.ui.components.DButton
import com.sharkhome.launcher.ui.components.DCard
import com.sharkhome.launcher.ui.components.Hairline
import com.sharkhome.launcher.ui.components.PillSwitch
import com.sharkhome.launcher.ui.components.T
import com.sharkhome.launcher.ui.components.prefsTick
import kotlinx.coroutines.launch

/** Settings › Phone app: switch the phone link on, pair a phone, and see which phones are paired. */
@Composable
fun PhoneAppScreen() {
    val c = LocalContext.current.container
    prefsTick()
    val s by c.companion.state.collectAsState()
    val phones by c.companion.phones.list.collectAsState()
    val scope = rememberCoroutineScope()
    val on = c.prefs.companionOn
    // The code is only good while someone is looking at it.
    DisposableEffect(Unit) { onDispose { c.companion.endPairing() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        T("Phone app", 32, FontWeight.Medium, lineHeight = 38)
        DCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("Let phones connect", 20, FontWeight.Medium)
                    T("Watch recordings, send files and places, back up your settings and set up Home Assistant from the SharkOS phone app. The phone has to be on the same Wi-Fi as the car.", 16, color = C.InkMuted, maxLines = 3)
                }
                PillSwitch(on, { c.prefs.companionOn = it; if (!it) c.companion.endPairing() })
            }
            if (on) {
                Hairline()
                T(s.error ?: s.address?.let { "Ready at $it" } ?: if (s.running) "Connect the car to Wi-Fi" else "Starting…", 16, color = C.InkSecondary, maxLines = 2)
                s.lastEvent?.let { T(it, 16, color = C.InkMuted, maxLines = 2) }
            }
        }
        if (on) {
            DCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        T(if (s.code == null) "Pair a phone" else "Type this code on the phone", 20, FontWeight.Medium)
                        T(
                            if (s.code == null) "A paired phone can install apps on the car, so only pair your own."
                            else "Works once, for ${s.codeSecondsLeft / 60}:${"%02d".format(s.codeSecondsLeft % 60)}", 16, color = C.InkMuted, maxLines = 2,
                        )
                    }
                    if (s.code == null) DButton("Pair a phone", { c.companion.startPairing() }, height = 60.dp, style = BtnStyle.Primary)
                    else DButton("Cancel", { c.companion.endPairing() }, height = 60.dp)
                }
                s.code?.let { T(it.chunked(4).joinToString(" "), 64, FontWeight.Medium, LocalAccent.current, lineHeight = 76) }
            }
        }
        if (phones.isNotEmpty()) DCard(Modifier.fillMaxWidth()) {
            T("Paired phones", 20, FontWeight.Medium)
            phones.forEach { p ->
                Hairline()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(p.name, 18, FontWeight.Medium)
                        T("Paired " + java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(p.pairedMs)), 15, color = C.InkMuted)
                    }
                    DButton("Remove", { c.companion.phones.remove(p.id) }, height = 52.dp)
                }
            }
        }
        if (c.companion.wallpaper.isCustom) DCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("Wallpaper from a phone", 20, FontWeight.Medium)
                    T("Shown behind BYD's home screen", 16, color = C.InkMuted)
                }
                DButton("Use BYD's wallpaper", {
                    scope.launch { runCatching { c.companion.wallpaper.restore() }.onFailure { android.util.Log.e("SharkPhone", "restore: $it") }; c.prefs.touch() }
                }, height = 60.dp)
            }
        }
    }
}
