# Xash3D VR 64-bit (arm64)
Modern 64-bit rebuild of the 2017 Xash3D VR Android app on top of Xash3D FWGS 0.21.
* arm64-v8a only (64-bit), targetSdk 35, 16 KB page aligned
* Cardboard split-screen stereo VR (`vr_stereo 1` by default)
* Gyroscope head tracking (`gyro_enable 1` by default)
* Analog touch joystick + look stick and bindable buttons (analog preset enabled by default)
* In-app menu:
  * **Download Half-Life** — official free demos (Uplink, Day One, Deathmatch) unpacked into the game folder
  * **VR & Controls** — toggles for VR, gyro, joystick and binding of the main buttons
* In-game binding: gear icon → layout editor; Menu → Touch → Touch buttons → pick a button → Command
The free Half-Life demo packs (Uplink, Day One, Deathmatch) are bundled with the app,
so no download step is needed. If you already have a full Half-Life copy, you can import
it via **Import Archive** (zip with a `valve/` folder).
Built by GitHub Actions (`.github/workflows/build.yml`), APK artifact `xash3d-vr-apk`.

## Загрузки

Релиз [v1.7](https://github.com/AbobushXR/Xash3D-VR-64/releases/tag/v1.7) содержит **два APK**:

| APK | Движок | Игры | Требования |
|---|---|---|---|
| **Xash3D-VR-64-arm64.apk** (~200 МБ) | GoldSrc (Xash3D FWGS) | Half-Life, CS 1.6 и др. | arm64-v8a |
| **Source-Engine-v1.17.0025-arm64.apk** (~76 МБ) | Source (nillerusr) | Half-Life 2, CS:S, GMod, Stanley Parable и др. | arm64-v8a, свои игровые файлы Steam |

Обе версии **ставятся параллельно** — GoldSrc и Source игры на одном устройстве.
Source-версия не включает игровые файлы; скопируйте папку игры в `/sdcard/srceng/` и укажите путь в лаунчере.

Для GMod на Android существует отдельный лаунчер: [GDroid](https://github.com/3802385715q/GDroid/releases).

> ⚠️ Source-движок — модифицированный Valve Source 2017 (leak 2020), только некоммерческое использование.
