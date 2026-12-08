# ClearDial – SIM dialer with noise cancellation & USB mic selection (Android 15+)

## Build the APK
**Option A – Android Studio:** File > Open this folder > Build > Build APK(s).
**Option B – GitHub (no install):** push to a GitHub repo; the *Build APK* action produces
`ClearDial-apk` under the run's Artifacts.
**Option C – CLI:** with Android SDK 35 + Gradle 8.10: `gradle :app:assembleRelease`

Output: `app/build/outputs/apk/release/app-release.apk` (debug-signed, sideloadable). minSdk = 35, so it won't install below Android 15.

## First run
1. Install, open, grant Phone + Microphone permissions.
2. Tap **Set as default phone app** (required to place/handle SIM calls with its own UI).
3. Pick SIM, dial, call.

## Features
- SIM dialer + in-call screen (answer/end/mute/hold/speaker), dual-SIM picker.
- Live USB mic detection (plug/unplug, even mid-call) with auto-switch.
- Voice engine: platform AEC/NS/AGC → 80 Hz high-pass → 4-band adaptive noise gate →
  presence EQ → compressor → limiter. Adjustable strength; live test in Voice Lab.

## Important platform limitation
On SIM (cellular) calls, the microphone audio goes directly from the audio DSP to the modem.
Android does **not** let third-party apps process or replace that uplink stream (no root / OEM
privileges). So during SIM calls ClearDial can choose *which* mic carries the call (USB headset,
phone mic, etc.) and the phone's built-in call noise suppression stays active, but the custom
DSP chain runs on app-owned audio (Voice Lab preview; reusable for VoIP/recording).
Some phones only allow USB *headsets* (mic+speaker), not USB mic-only devices, for SIM calls –
the app reports this in the in-call screen.
