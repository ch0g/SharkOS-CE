# Shark 6 widget compatibility work

Based on upstream v0.6.783 (f125a40). The mapping changes here are specific
to one tested head unit, not established for all Shark 6 firmware. No changes
to safety-control writes have been made.

## Changes in this branch

- Drive mode: the driving card and Car detail previously read terrain
  mode (drive.roadMode). They now read drive.mode. The current owner
  reports the previous Power field displaying EV priority (raw 1), Mode 3,
  and Hybrid (raw 2) in Eco, Normal, and Sport respectively. This branch
  therefore uses energy.getOperationMode for drive.mode with those codes.
- Power mode: body.getOperationMode is a documented candidate but has not
  been verified against the owner's EV/HEV switch. No labels are assigned
  until it is verified; the app shows an unknown value, not misleading EV/HEV.
- Engine RPM: 8191 is observed in EV mode on this car. Normalise the
  displayed numeric value to zero while preserving the raw diagnostic value.
  This also prevents the energy-flow animation from falsely showing an
  engine running. This is not a general EV/HEV detector.
- HVAC fan: add the documented fixed argument 0 to the BYDAuto setter.
  The existing one-argument caradapter setter stays as the first option.
  The fan-only override was tested successfully by ch0g on a real Shark 6.
- HVAC SYNC: confirmed both states on the same head unit. Read 1 = SYNC,
  2 = Dual; BYDAutoAcDevice.setAcTemperatureControlMode(0,0) enables SYNC,
  and (0,1) disables it. Use explicit writeLabels; the read codes differ.

## Planned appearance enhancement

- Add more accent-colour presets (cyan, ice blue, magenta, pink, gold, lime,
  deep purple and copper) and a custom HEX colour picker. The app already
  stores ARGB values; update the appearance UI to accommodate the larger
  selection. This is an APK change, not a vehicle mapping change.

## Read-only diagnostics before further changes

Park safely. Do not operate the centre screen while driving. Open
Settings > Diagnostics / Car explorer (the naming may vary by build).
Enable indexed getters in Live values if available; press Record. Leave
time between each action for the polling loop to capture the change.
Use the EV mode / HEV mode / Eco / Sport marks as appropriate.

1. Hold the driving mode constant, switch EV -> HEV -> EV with the
   factory control. Then hold the power mode constant and switch Eco ->
   Normal -> Sport -> Normal. Identify getters changing independently.
2. HVAC fan and SYNC have been verified on this head unit. For other
   firmware, confirm the values against the factory climate UI before use.
3. With the vehicle safely stationary, observe brake pedal released and
   pressed, then exterior lights off and on. The current widget uses
   body.getStopLightState (on=1, off=3/0/2) for brake lights and
   getLightLowBeamStatus or getLightHighBeam for tail lamps. Compare these
   readings to the real lights. Do not substitute pedal position for true
   lamp state (regen and auto-hold can differ).
4. Rear motor torque is cloud.getDriverMotorTorque(2); the reference
   observed 0 at rest and never verified it while moving. Check the
   indexed torque getters. If a moving log is needed, start recording
   while parked, drive normally without touching the screen, and stop
   recording after parking; a passenger may make notes if available.
   Don't guess offsets or substitute front torque for rear torque.

Stop recording and Export. The app writes a shark-explorer-*.txt file to
Downloads and its external files directory. Review/redact VIN, location,
network credentials and personal data before sharing; the useful sections
are changes, current values and method signatures.

Alternative targeted ADB read (for builds supporting the ADB_TEST receiver;
does not issue writes):
```
adb shell am broadcast -a com.sharkhome.launcher.ADB_TEST -n com.sharkhome.launcher/.car.AdbTestReceiver --es cmd read --es keys drive.mode,drive.roadMode,vehicle.powerMode,engine.rpm,motor.frontTorque,motor.rearTorque,light.brakeLamp,light.lowBeam,light.highBeam,vehicle.brake,pedal.brake,climate.fan,climate.dualSync
adb logcat -d -s SharkCar:E
```

## Installation

The fan fix alone is a JSON override and can be tested without an APK
rebuild; the card binding and RPM normalisation require a new APK. A
custom APK must match the installed app's signing certificate for an
in-place update, and the wake helper must use the same key. Do not install
or publish an APK signed with the debug key as an official release.
