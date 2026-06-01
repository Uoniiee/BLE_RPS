# BLE_RPS

BLE_RPS is an Android BLE rock-paper-scissors sample built on top of the BLE Chinese API.

The Android project lives in [`android/`](android/).

## Current Version

- Accepted test version: `v1.0.30`
- Demo app: `rock_paper_scissors`
- BLE library module: `ble_chinese_api`

## What This Demo Verifies

- Two Android devices can discover and connect to each other over BLE.
- Both devices can exchange small application messages for a rock-paper-scissors round.
- Disconnect and reconnect states are handled in the game UI.

## Verified Tests

The `v1.0.30` build has passed local two-device testing:

- Rock / scissors / paper `3 x 3` outcome matrix, 9 rounds total
- Disconnect before either player chooses
- Disconnect after one player chooses
- Disconnect after both players choose and the result is shown
- Reconnect after disconnect and start a new round
- Local game buttons hide immediately after tapping disconnect

## Build

From the repository root:

```powershell
cd android
.\gradlew.bat :rock_paper_scissors:renameApk
```

The debug APK is generated under:

```text
android/rock_paper_scissors/build/outputs/apk/debug/
```

For more details, see [`android/README.md`](android/README.md).
