package com.sharkhome.launcher.car

/**
 * Read-only getters the ADAS watcher polls. Names come from shark6_codes.json, BYD_SHARK6_REFERENCE.md,
 * and the Shark 6 bydauto probe (SharkHub 2026-09-28). A getter that is missing on this firmware is skipped.
 *
 * Add a row to [ALL] to watch another signal. Keep writes out of this list.
 *
 * Verified on this car (codes / reference), owner logs 2 Jan 2027 firmware SOC_260811_S:
 * - DMS tile state: IDmsSettingsService MASTER (1 = on, 0 = off). DiPilot getDmsSwitchStatus stays 1.
 * - advanced.laneAssist read: getLaneAssistType (0 = off, 1 = warning, 2 = prevention, 3 = all)
 * - ELKA: getEmergencyLaneAssistance32FState (1 = on, 0 = off) follows BYD's lane button.
 * - FCTB: getFrontTrafficBrakeAlertState (1 = on, 0 = off). FCTA stayed 1 while FCTB was toggled.
 *
 * Other FCTA and sibling getters below are listed for data gathering only; encodings are not yet
 * confirmed on this Shark 6.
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

    /**
     * Single watcher table. DMS, lane, and safety-assist siblings (FCTA/FCTB/RCTA/RCTB/AEB/FCW/BSD/DOW/RCW).
     */
    val ALL: List<Getter> = listOf(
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

        g("adas.fcta", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFrontTrafficCrossAlertState"), false, "reference + DiPilot probe; FCTA"),
        g("adas.fcta", "caradapter", "assist", listOf("getFrontTrafficCrossAlertState"), false, "same name as DiPilot, unverified"),
        g("adas.fctb", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFrontTrafficBrakeAlertState"), true, "owner 2 Jan 2027: 1=on, 0=off; FCTB"),
        g("adas.fctb", "caradapter", "assist", listOf("getFrontTrafficBrakeAlertState"), true, "owner 2 Jan 2027: 1=on, 0=off; same as DiPilot"),
        g("adas.fctaFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFrontCrossAlarkFault"), false, "DiPilot probe; BYD spelling Alark"),
        g("adas.fctbFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFrontCrossBrakeFault"), false, "DiPilot probe"),
        g("adas.rcta", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearTrafficCrossAlertState"), false, "reference + DiPilot probe; RCTA"),
        g("adas.rcta", "caradapter", "assist", listOf("getRearTrafficCrossAlertState"), false, "same name as DiPilot, unverified"),
        g("adas.rctb", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearTrafficBrakeAlertState"), false, "reference + DiPilot probe; RCTB"),
        g("adas.rctb", "caradapter", "assist", listOf("getRearTrafficBrakeAlertState"), false, "same name as DiPilot, unverified"),
        g("adas.rctaFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearCrossAlartFault"), false, "DiPilot probe; BYD spelling Alart"),
        g("adas.rctbFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearCrossBrakeFault"), false, "DiPilot probe"),
        g("adas.rctbSupport", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getSupportRearCrossBrake"), false, "DiPilot probe"),
        g("adas.aeb", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getAiEmergencyBrakeState"), false, "DiPilot probe; AEB"),
        g("adas.aeb", "caradapter", "assist", listOf("getAiEmergencyBrakeState"), false, "same name as DiPilot, unverified"),
        g("adas.aeb", "bydauto", "adas.BYDAutoADASDevice", listOf("getAEBState"), false, "ADAS probe"),
        g("adas.aebFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getAEBFaultState", "getAutoEmergencyFault"), false, "DiPilot probe"),
        g("adas.aebActive", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getAebDecActive"), false, "DiPilot probe"),
        g("adas.aebSupport", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getSupportAiEmergencyBrake"), false, "DiPilot probe"),
        g("adas.aebWarn", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getEmergencyBrakeWarningState"), false, "DiPilot probe"),
        g("adas.fcw", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getCollisionWarningState"), false, "DiPilot probe; FCW / collision warning"),
        g("adas.fcw", "caradapter", "assist", listOf("getCollisionWarningState"), false, "same name as DiPilot, unverified"),
        g("adas.fcw", "bydauto", "adas.BYDAutoADASDevice", listOf("getPCWState"), false, "ADAS probe; predictive collision warning"),
        g("adas.fcwFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getFCWFaultState", "getForwardCollisionWarnFault"), false, "DiPilot probe"),
        g("adas.bsd", "caradapter", "assist", listOf("getBlindMonitorState", "getBsdState"), false, "codes + reference; BSD 1=on 2=off"),
        g("adas.bsd", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getBlindMonitorState", "getBsdState"), false, "DiPilot probe"),
        g("adas.bsd", "bydauto", "adas.BYDAutoADASDevice", listOf("getBSDState"), false, "ADAS probe"),
        g("adas.bsdAlt", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getBlindMonitorState1", "getBlindMonitorState2"), false, "DiPilot probe extra BSD reads"),
        g("adas.bsdFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getBlindFault"), false, "DiPilot probe"),
        g("adas.bsdSupport", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getSupportBlindSpotAssist"), false, "DiPilot probe"),
        g("adas.dow", "caradapter", "assist", listOf("getOpenDoorAlertState", "isOpenDoorWarning"), false, "reference; DOW"),
        g("adas.dow", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getOpenDoorAlertState"), false, "DiPilot probe"),
        g("adas.dowFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getDoorOpenFault"), false, "DiPilot probe"),
        g("adas.rcw", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearCrashAlertState"), false, "reference + DiPilot probe; RCW"),
        g("adas.rcw", "caradapter", "assist", listOf("getRearCrashAlertState"), false, "same name as DiPilot, unverified"),
        g("adas.rcwFault", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getRearCollisionWarnFault"), false, "DiPilot probe"),
        g("adas.intersection", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getIntersectionCollisionAlertState"), false, "DiPilot probe"),
        g("adas.online", "bydauto", "dipilot.BYDAutoDiPilotDevice", listOf("getADASOnlineState"), false, "DiPilot probe; 0 while ADAS asleep"),
    )

    private fun g(
        name: String, backend: String, target: String, methods: List<String>, verified: Boolean, note: String,
    ) = Getter(name, backend, target, methods, verified, note)
}
