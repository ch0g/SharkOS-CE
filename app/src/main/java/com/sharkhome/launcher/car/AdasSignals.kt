package com.sharkhome.launcher.car

/**
 * Read-only getters the ADAS watcher polls. Names come from shark6_codes.json, BYD_SHARK6_REFERENCE.md,
 * and the Shark 6 bydauto probe (SharkHub 2026-09-28). A getter that is missing on this firmware is skipped.
 *
 * Verified on this car (codes / reference), owner logs 2 Jan 2027 firmware SOC_260811_S:
 * - DMS tile state: IDmsSettingsService MASTER (1 = on, 0 = off). DiPilot getDmsSwitchStatus stays 1.
 * - advanced.laneAssist read: getLaneAssistType (0 = off, 1 = warning, 2 = prevention, 3 = all)
 * - ELKA: getEmergencyLaneAssistance32FState (1 = on, 0 = off) follows BYD's lane button.
 *
 * Listed in codes but not confirmed as live reads: getDriverStatusWarningState
 * Present on the Shark 6 DiPilot class list: fatigue/attention aid getters, LDW/LKS/lane-centering getters.
 * IDmsSettingsService getters are callback-only (DiLink 5 docs).
 * BYDAutoDmsDevice has no numeric switch getters (query methods are void).
 */
object AdasSignals {
    data class Getter(
        val name: String,
        val backend: String,
        val target: String,
        val methods: List<String>,
        val verified: Boolean,
        val note: String,
    )

    val ALL: List<Getter> = dms() + lane()

    private fun dms(): List<Getter> = listOf(
        g("dms.master", "caradapter", "assist", listOf("getDmsSwitchStatus"), true, "owner 2 Jan 2027: stays 1; does not track IDmsSettingsService MASTER"),
        g("dms.master", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getDmsSwitchStatus"), true, "owner 2 Jan 2027: stays 1; does not track IDmsSettingsService MASTER"),
        g("dms.driverStatus", "caradapter", "assist", listOf("getDriverStatusWarningState"), false, "listed in shark6_codes.json, not confirmed"),
        g("dms.driverStatus", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getDriverStatusWarningState"), false, "listed in shark6_codes.json, not confirmed"),
        g("dms.fatigueAid", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFatigueDetectionAidState", "getFatigueMonitoringStatus"), false, "DiPilot probe; encoding unverified"),
        g("dms.fatigueAid", "caradapter", "assist", listOf("getFatigueDetectionAidState", "getFatigueMonitoringStatus"), false, "same names as DiPilot, unverified"),
        g("dms.attention", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getAttentionDetectionState", "getDistractionMonitoringAttention"), false, "DiPilot probe; encoding unverified"),
        g("dms.attention", "caradapter", "assist", listOf("getAttentionDetectionState", "getDistractionMonitoringAttention"), false, "same names as DiPilot, unverified"),
        g("dms.distractionAid", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getDistractionDetectionAidState"), false, "DiPilot probe; encoding unverified"),
        g("dms.distractionAid", "caradapter", "assist", listOf("getDistractionDetectionAidState"), false, "unverified"),
        g("dms.relieveFatigue", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRelieveFatigueState"), false, "DiPilot probe"),
        g("dms.gaze", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getGazePerceptionState"), false, "DiPilot probe"),
        g("dms.dangerousAction", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getDangerousActionDetectionState"), false, "DiPilot probe"),
        g("dms.trafficAttentionFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getTrafficAttentionFault"), false, "DiPilot probe"),
        g("dms.tempWhileFatigue", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getTemperatureWhileFatigue"), false, "DiPilot probe"),
        g("dms.deviceType", "bydauto", "dms.BYDAutoDmsDevice", listOf("getDevicetype", "getType"), false, "DMS device has no numeric switch getter"),
    )

    private fun lane(): List<Getter> = listOf(
        g("lane.type", "caradapter", "assist", listOf("getLaneAssistType"), true, "codes: 0=off, 1=warning, 2=prevention, 3=all"),
        g("lane.type", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLaneAssistType"), true, "codes: 0=off, 1=warning, 2=prevention, 3=all"),
        g("lane.lksMode", "bydauto", "adas.BYDAutoADASDevice", listOf("getLKSMode"), false, "codes fallback; encoding unverified"),
        g("lane.ldswType", "bydauto", "adas.BYDAutoADASDevice", listOf("getLDSWType"), false, "codes fallback; encoding unverified"),
        g("lane.lksSensitivity", "bydauto", "adas.BYDAutoADASDevice", listOf("getLKSSensitivity"), false, "ADAS probe"),
        g("lane.ldwSensitivity", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLDWSensitivity"), false, "DiPilot probe"),
        g("lane.ldwSensitivity", "caradapter", "assist", listOf("getLDWSensitivity"), false, "unverified"),
        g("lane.ldwFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLDWFaultState", "getLaneDepartureWarnFault"), false, "DiPilot probe"),
        g("lane.lksFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLKSFaultState", "getLaneKeepFault"), false, "DiPilot probe"),
        g("lane.ldpFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLaneDeparturePreventionFault"), false, "DiPilot probe"),
        g("lane.elka", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getEmergencyLaneAssistanceState"), false, "DiPilot probe"),
        g("lane.elka", "caradapter", "assist", listOf("getEmergencyLaneAssistanceState"), false, "unverified"),
        g("lane.elka2F0", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getEmergencyLaneAssistance2F0State"), false, "DiPilot probe"),
        g("lane.elka32F", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getEmergencyLaneAssistance32FState"), true, "owner 2 Jan 2027: 1=on, 0=off; follows BYD lane button"),
        g("lane.elkTakeOver", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getELKTakeOverState"), false, "DiPilot probe"),
        g("lane.centeringFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getLaneCenteringControlFault"), false, "DiPilot probe"),
        g("lane.supportMode", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getSupportLaneAssistMode"), false, "DiPilot probe"),
        g("lane.offset", "bydauto", "adas.BYDAutoADASDevice", listOf("getLaneOffsetState"), false, "ADAS probe"),
        g("lane.tja", "bydauto", "adas.BYDAutoADASDevice", listOf("getTJAState"), false, "ADAS probe; traffic-jam / centering related"),
        g("lane.ilca", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getInteractiveLaneChangeAssistanceState"), false, "DiPilot probe"),
        g("lane.elkaFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getEmergencyLaneKeepFault"), false, "DiPilot probe"),
    )

    private fun g(
        name: String, backend: String, target: String, methods: List<String>, verified: Boolean, note: String,
    ) = Getter(name, backend, target, methods, verified, note)
}
