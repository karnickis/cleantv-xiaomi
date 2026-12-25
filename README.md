# CleanXiaomiTV

A clean Apple TV–style home screen for Android TV / Google TV: only your apps, a big clock, rotating
online wallpapers and home icons managed right from the remote. CleanXiaomiTV is a modified fork of the
launcher from [CleanTV](https://github.com/JohnWayneeee/cleantv) (MIT) with the changes listed below.

**Download:** get `CleanXiaomiTV-1.0.1.apk` from
[Releases](../../releases) (SHA-256 is in the release notes, signed with the standard Android debug key
for sideloading).

| Before | After |
|---|---|
| ![Before](docs/screenshots/before.png) | ![After](docs/screenshots/after.png) |

| Home (TV Stick 4K) | Home (1st-gen Mi TV Stick) | Home icons screen | Add an icon |
|---|---|---|---|
| ![Home](docs/screenshots/home-4k-stick.png) | ![Home 1st gen](docs/screenshots/home-1st-gen-stick.png) | ![Icons](docs/screenshots/icon-settings.png) | ![Add](docs/screenshots/icon-settings-add.png) |

## Features

- **Minimal home screen**: only the apps you choose — no recommendations, promo rows or ads.
- **4:3 glass icon tiles**: compact rounded 4:3 tiles with a translucent glass plate behind the app
  icon itself, no banner cards and no dock band, so the wallpaper shows around them. The focused
  app's name appears **under** the icon (20sp); there is no large title above the dock.
- **Manage icons from the remote**: the round 4-squares button in the top bar (between Wi-Fi and the
  gear) opens **Home icons**:
  - **OK** — add an app to Home or remove it;
  - **◀ / ▶** — reorder a home icon (move it left / right);
  - **Back** — return to Home.
  The list and order are saved on the TV (`home_order` in the launcher's SharedPreferences) and survive
  reboots. 1 to 6 icons; the column count adapts automatically so they stay in one centered row.
- **Rotating wallpapers** — changes every 15 seconds by default, with a smooth cross-fade:
  - Online: once an hour the launcher checks Bing's daily wallpapers (8 curated 1920×1080 photos,
    `mkt=ru-RU`), downloads new ones into its cache and keeps up to 16. Requires `INTERNET` (used only
    for wallpapers).
  - Offline fallback: 8 bundled photos in `assets/wallpapers/` are copied on first run; your own
    pictures can be dropped into the app's `files/wallpapers/` folder.
  - `wallpaper_dim` darkens the picture so the clock stays readable.
- **Inputs pill hides itself** on devices without TV inputs (sticks / boxes); only Wi-Fi and the gear
  pill remain.
- **Soft focus animations**: gentle spring for the glass highlight, icon lift, label and glow fade.
- **No ads, analytics or background services**: no telemetry; network is used only to download
  wallpapers.
- **20+ languages**: English by default, with translations for Russian, Spanish, Portuguese, Chinese
  (Simplified/Traditional), Hindi, Arabic, Bengali, French, German, Japanese, Korean, Italian, Turkish,
  Indonesian, Vietnamese, Polish, Ukrainian, Dutch, Persian and Urdu. UI strings follow the device language
  (`values-XX/strings.xml`).

## Install

Requirements: Android 8.0+ (SDK 26+). Tested on Xiaomi MiTV-AYFR0 (Android TV 11) and Xiaomi
MiTV-AESP0 (Android TV 9).

```bash
adb connect <TV_IP>:5555
adb install -r CleanXiaomiTV-1.0.1.apk
adb shell cmd package set-home-activity com.cleantv.launcher/.MainActivity
```

If the TV keeps opening the stock launcher (its HOME priority is higher), disable the stock one
(reversible):

```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
```

To build from source (JDK 17, Android SDK platform 35, build-tools 35.x):

```bash
cd launcher
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

## Configuration (`launcher/app/src/main/res/values/config.xml`)

| Key | Default | What it does |
|---|---|---|
| `dock_apps` | OTT-Play, SmartTube, FreeZona | initial Home icons (until the owner changes the list on the TV) |
| `columns` | 3 | default number of columns |
| `wallpaper_interval_sec` | 15 | wallpaper change interval, seconds (0 = no auto change) |
| `wallpaper_dim` | 140 | wallpaper darkening, 0..255 |
| `online_wallpapers` | true | download daily Bing wallpapers from the internet |
| `tiles_no_background` | true | compact 4:3 glass icon tiles, no dock band |
| `live_tv_package` | empty | Live TV app for the Inputs menu (if the device has inputs) |

The static `hidden_apps` list no longer controls Home: Home is exactly `home_order` (initially
`dock_apps`); every other launchable TV app appears on the **Home icons** screen.

## Changes compared with the original CleanTV launcher

- Online Bing wallpapers with disk cache, bundled fallback photos and 15 s cross-fade rotation.
- 4:3 glass icon tiles instead of wide banner cards; app name only under the focused icon (20sp);
  greeting removed, clock moved up, large title above the dock removed.
- Inputs pill hidden automatically when the device reports no TV inputs.
- **Home icons** screen (`LauncherSettingsActivity`): add / remove / reorder icons from the remote;
  `AppRepository` reads the home list from preferences and provides the full launchable catalog.
- Dynamic column count for 1..6 home icons.
- Softer focus animations (highlight spring, scale, labels, glow, title).
- Layout fix for Android 9 font metrics (hero takes the full height above the dock; no title/date overlap).
- New name, app icon and TV banner, English default strings with Russian localization.

## License and credits

- MIT License — see [LICENSE](LICENSE) (Copyright © 2026 JohnWayneeee; modifications © 2026 CleanXiaomiTV
  contributors).
- Based on the launcher from [CleanTV](https://github.com/JohnWayneeee/cleantv) (MIT), which builds on
  the launcher design and debloat approach of
  [CleanYourTV](https://github.com/Gathin23/cleanyourtv) by Gathin (MIT). See [NOTICE](NOTICE).
- Onest font — SIL Open Font License 1.1 (`launcher/app/src/main/assets/fonts/OFL.txt`).
- Bundled fallback wallpapers — Picsum / Unsplash (Unsplash License), resized and re-encoded.
- Daily online wallpapers are downloaded at runtime from Bing (Microsoft); they are not part of this
  repository.

Not affiliated with Google, Xiaomi or Microsoft. App names and logos belong to their respective owners.
