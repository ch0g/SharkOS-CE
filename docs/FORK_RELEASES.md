# Fork releases (ch0g/SharkOS-CE)

This fork publishes its own signed APKs so the in-app updater can install them. Fresh installs check `ch0g/SharkOS-CE` by default.

`:app` and `:wakehelper` must be signed with the **same** release key. The helper uses a signature-protected permission, and the app bundles `wakehelper.apk`. Both modules read `keystore.properties` at the repo root.

Never commit the `.jks` file or `keystore.properties`. Both are git-ignored.

## 1. Generate the release keystore

Keep this keystore backed up. Updates only install over an existing copy when the new APK is signed with the same key.

```bash
keytool -genkeypair -v \
  -keystore sharkos-ce-release.jks \
  -alias sharkos-ce \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

Encode it for GitHub:

```bash
base64 -w 0 sharkos-ce-release.jks > keystore.b64
```

On macOS use `base64 -i sharkos-ce-release.jks | tr -d '\n'` instead of `base64 -w 0`.

## 2. Add the four GitHub Secrets

In the fork: **Settings → Secrets and variables → Actions → New repository secret**.

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | Contents of `keystore.b64` |
| `KEYSTORE_PASSWORD` | Keystore password from `keytool` |
| `KEY_ALIAS` | Alias, for example `sharkos-ce` |
| `KEY_PASSWORD` | Key password from `keytool` |

Tag builds fail immediately if any of these four secrets is missing, so a debug-signed APK is never published.

## 3. Cut a release tag

Bump `versionCode` and `versionName` in `app/build.gradle.kts` first. `AppUpdater.isNewerVersion()` compares dotted version names, so `0.7.1` is newer than upstream `0.7`.

```bash
git checkout fresh-upstream-baseline   # or the branch you release from
git pull
git tag v0.7.1
git push origin v0.7.1
```

Pushing a `v*` tag runs `.github/workflows/release.yml`. The workflow:

1. Installs JDK 17, the Android SDK, NDK and CMake 3.22.1
2. Runs `./gradlew :app:testDebugUnitTest`
3. Decodes the keystore and writes `keystore.properties`
4. Builds `:app:assembleRelease` and `:wakehelper:assembleRelease`
5. Publishes a GitHub Release with `SharkOS-CE-<tag>.apk` and `SharkOS-CE-wakehelper-<tag>.apk`
6. Deletes the keystore files from the runner

You can also start the same workflow from **Actions → Signed release → Run workflow**. A manual run on a branch builds APKs; only a `v*` tag publishes a release.

The in-app updater looks for a `.apk` asset whose name contains `SharkOS` (and a helper APK whose name contains `helper`), so those filenames are discovered automatically.

## 4. One-time switch from the upstream signing key

Android will not update an installed app with an APK signed by a different key. The first time you move from an upstream (`xopticghostx`) build to this fork, uninstall both packages, then install the fork APK.

Park the car, enable ADB, then from a PC on the same Wi-Fi:

```bash
adb connect <car-ip>:5555
adb uninstall com.sharkhome.launcher
adb uninstall tunein.player
adb install SharkOS-CE-v0.7.1.apk
```

SharkOS-CE installs the bundled wake helper on first launch when local ADB is available. If the helper is missing, install `SharkOS-CE-wakehelper-v0.7.1.apk` as well. After this one-time switch, later fork releases signed with the same key can update in place.

## 5. Merge future upstream releases

Keep this fork's signing, updater default, version and workflow when you take a new upstream tag.

```bash
git remote add upstream https://github.com/xopticghostx/SharkOS-CE.git   # once
git fetch upstream --tags
git checkout fresh-upstream-baseline
git merge v0.8   # replace with the upstream release tag
```

Resolve conflicts, then re-apply any fork-only items that upstream does not have:

- `AppUpdater.DEFAULT_REPO` stays `ch0g/SharkOS-CE`
- `versionCode` / `versionName` stay ahead of the last published fork release
- `.github/workflows/release.yml` and this document stay in place
- Fan-speed `args: [0]` and the accent-colour picker, if upstream has not taken them

Bump the version, push the branch, then push a new `v*` tag to publish the signed APKs.
