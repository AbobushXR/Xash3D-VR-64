# Xash3D VR 64-bit (arm64)

Modern 64-bit rebuild of the 2017 Xash3D VR Android app on top of Xash3D FWGS 0.21.

* arm64-v8a only (64-bit), targetSdk 35 (Android 15/16 ready), 16 KB page aligned
* Cardboard split-screen stereo (`vr_stereo 1` by default)
* Gyroscope head tracking (`gyro_enable 1` by default)
* New launcher from Xash3D FWGS 0.21 with Android 11+ all-files storage support

Game data (the `valve` folder from Half-Life) is NOT included. Put it into
`/storage/emulated/0/xash/valve` and pick `/storage/emulated/0/xash` in the launcher.

Built by GitHub Actions (`.github/workflows/build.yml`), APK artifact `xash3d-vr-apk`.
