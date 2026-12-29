package com.sharkhome.launcher.settings

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The tabs a driver can leave out (setup wizard, Settings › Tabs). Home and Settings are always there.
 *
 * Leaving a tab out takes it off the menu and stops its background work: every loop that belongs to a tab is started with
 * [whileOn], so it isn't running at all while the tab is off. Parts shared between tabs (the live cameras, the motion
 * sensors, the car readings) belong to no tab and start only when something that is on asks for them.
 *
 * Stored as the ids that are OFF, so a tab added in a later version starts on.
 */
enum class AppTab(val id: String, val label: String, val about: String) {
    CLIMATE("climate", "Climate", "Temperatures, fan, seats and presets"),
    CONTROLS("controls", "Controls", "Car toggles, and settings put back at every start"),
    DRIVE("drive", "Drive", "Trail cameras, towing and gauges"),
    CLUSTER("cluster", "Cluster", "Widgets and side cameras behind the wheel"),
    CAMP("camp", "Camp", "Dark, quiet ute overnight"),
    APPS("apps", "Apps", "Your apps, and installing new ones"),
    CAR("car", "Car", "Battery, fuel, range and tyres"),
    DASHCAM("dashcam", "DashCam", "Records your drives"),
    HOME_ASSISTANT("ha", "Home Assistant", "Smart home controls. Needs your own server"),
    ;

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id }
    }
}

/** True while [tab] is switched on; emits only when that changes. */
fun Prefs.tabFlow(tab: AppTab): Flow<Boolean> = changes.map { tabOn(tab) }.distinctUntilChanged()

/**
 * Runs [block] only while [tab] is on (and [also], such as the feature's own switch, is true). Switching off cancels it and
 * runs [onOff] to put things away. [onOff] always runs to its end (switching back on waits for it), and it also runs once at
 * start if the tab is already off, so it must be safe to repeat.
 */
fun CoroutineScope.whileOn(
    prefs: Prefs,
    tab: AppTab,
    dispatcher: CoroutineDispatcher,
    also: Flow<Boolean>? = null,
    onOff: suspend () -> Unit = {},
    block: suspend CoroutineScope.() -> Unit,
): Job = launch(dispatcher) {
    val on = if (also == null) prefs.tabFlow(tab) else combine(prefs.tabFlow(tab), also) { a, b -> a && b }.distinctUntilChanged()
    on.collectLatest { run -> if (run) kotlinx.coroutines.coroutineScope { block() } else withContext(NonCancellable) {
        // A failed clean-up must not end this watcher, or the tab could never be switched on again.
        runCatching { onOff() }.onFailure { android.util.Log.e("SharkCar", "switching off ${tab.id}: $it") }
    } }
}
