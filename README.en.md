<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**The home screen that simply does its job.**

Everything you expect from a good launcher · fast, frugal, 1.3 MB · free, no ads, no account, no tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Fast and frugal](#fast-and-frugal) · [Features](#features) · [Setup](#setup) · [Building](#building) · [Changelog](CHANGELOG.en.md)

<sub>Android 8 and newer · phone and tablet · English and German</sub>

</div>

<p align="center"><img src="docs/en/handy.png" width="900" alt="Home screen, app drawer, folder, settings"></p>

## Highlights

- **Everything familiar, nothing superfluous.** Any grid size, dock, folders, widgets in any size, app drawer with search, gestures, icon packs, icon shapes, hidden apps, app shortcuts on long press. No pro version, no ads, no account.
- **Notification dots you can trust.** Gimbo Home counts through Android's official interface and respects what you set in the system: channels without "app icon badge", ongoing services (music, navigation) and group summaries don't count. If the connection drops, Gimbo Home gets it back by itself. Dot or number, separately per app and work profile.
- **Your setup is safe.** Every day Gimbo Home keeps the state before the first change (the last 7 days), optionally also in a folder of your choice that survives a reinstall. Plus manual save and load as a single file.
- **Icon packs for Nova, ADW and Apex** work out of the box, plus five shapes for modern icons.
- **Keeps itself up to date.** New versions come straight from GitHub and are only installed after checking their signature with the Gimbo key.

## Fast and frugal

A launcher is always running. So Gimbo Home is built to do nothing while nothing happens:

- **No background service, no polling.** Android reports new, removed and updated apps itself. For the dots Gimbo Home only records the one notification that just arrived or left, in the background, and several in quick succession in one go. A timer ticking every second or a running navigation cost practically nothing.
- **Widgets rest when you don't see them.** As soon as an app is in front, widgets get no more updates; they catch up when you return.
- **Icons once, in the right size.** Each icon is rendered once with icon pack, shape and work profile badge and kept in memory. Loading happens in the background, at most four at a time, so the drawer scrolls smoothly. When memory runs low, Gimbo Home frees half first.
- **Saving without stutter.** Changes are bundled and written in the background, atomically, so even a crash leaves nothing half-written.
- **Small.** The whole app is 1.3 MB, with no third-party libraries besides AndroidX.
- **Internet only for updates.** At most every 3 hours when opened, can be turned off. Otherwise no connection, no telemetry.

## Features

| Area | What it does |
|---|---|
| **Home screen** | Grid from 3 × 3 to 8 × 10, as many pages as you like, icon size 60 to 150 %, labels on or off. Long press and drag to move; drag to the edge to change page, and if a page is full the icon moves to the next free spot. Drag up onto "Remove", "App info" or "Uninstall". Empty pages disappear by themselves. "Lock layout" prevents accidental moves |
| **Folders** | Drag one icon onto another, done. Rename, drag items out, dissolve; a folder with only one app dissolves itself. Also in the dock. The dot shows the sum of its contents |
| **Dock** | 3 to 7 slots, with or without background, can be turned off. On first start already filled with phone, messages, browser, camera and gallery |
| **Widgets** | All widgets of the system, grouped by app with preview. Resize with handles, reconfigure where the widget offers it. Other apps can put widgets and shortcuts on the home screen ("Add to home screen") |
| **App drawer** | Swipe up. 3 to 7 columns, adjustable opacity, letter index to jump. Search ignores accents, also matches initials ("gm" finds "Google Maps"), Enter starts the first hit, otherwise web search. Rename or hide apps |
| **Long press** | The app's shortcuts (e.g. "New message"), app info, rename, remove, uninstall. Long press a shortcut to put it on the home screen |
| **Gestures** | Swipe up and down, double tap, pinch and the home button on the home screen: each can open the app drawer, search, notifications, quick settings, lock the screen, recent apps, settings, any app or nothing |
| **Icons** | Icon packs (Nova, ADW, Apex and compatible), shape like the system, circle, squircle, rounded or square. Work profile apps with badge |
| **Dots** | Dot in the app's colour or number, can be turned off. Reliable after reboot and after updates |
| **Appearance** | Light, dark or system; status bar on or off; scrolling wallpaper; landscape (always on tablets) |
| **Backup** | Automatic daily (7 days), optionally to a folder of your choice; save and load manually as a file. Widgets reconnect after loading where Android allows it |
| **Permissions** | Only what's needed, each with an explanation and only when you want the feature: default home app, notification access (dots), accessibility (only lock and recent apps), notifications (update notice). On makers that kill apps in the background (Xiaomi, Huawei, Samsung, OnePlus …) Gimbo Home leads you straight to battery and autostart |
| **Updates** | Checks GitHub, shows what's new and installs with one tap, only with a valid signature. The full changelog is also in the app under "About › Changelog" |

## Setup

1. Open `Gimbo-Home-….apk` from [Releases](../../releases/latest) on your phone and install it (the first time, allow installing from this source).
2. Press the home button and choose **Gimbo Home**, or tap "Set" in the welcome screen.
3. The welcome screen also offers **notification access** for the dots. Everything else Gimbo Home only asks for when you turn the feature on.

Settings open with a long press on an empty spot, a pinch, or from the app entry "Gimbo Home settings".

> If Play Protect warns: *Install anyway*. Gimbo Home is open source and not distributed through the Play Store, so Google doesn't know it yet. The checksum (SHA-256) is in the release notes, signed with the Gimbo key.

**Notification access or accessibility greyed out (Android 13+)?** Android restricts these for apps not installed from the Play Store. Allow them under **App info › ⋮ › Allow restricted settings**, then turn them on again; Gimbo Home shows the way in the right place.

**Xiaomi, Redmi, Poco, Huawei & co.:** If the dots stop updating after a while, turn off battery optimization and allow autostart under **Settings › Permissions & battery**. This costs practically no battery, because Gimbo Home only works when a notification arrives.

**Switching from another launcher:** Gimbo Home sets up a tidy dock on first start; folders and pages are rebuilt in a few minutes. Layouts from other launchers can't be imported, because each stores them differently.

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## License and legal

- **License:** Gimbo Home is released under the [MIT license](LICENSE). You may use, modify and share it as long as the copyright notice is kept. The software is provided without warranty.
- **Third parties:** AndroidX and Jetpack Compose by Google (Apache-2.0).
- **Privacy:** No telemetry, no account, no cloud. Notifications are only counted, never read, stored or sent. The accessibility service reads no screen content. Gimbo Home is not affiliated with any other launcher; other launchers are named here only because their icon packs work.

## Building

JDK 17 and Android SDK (path in `android/local.properties`):

```powershell
cd android; ./gradlew assembleRelease
```

Result: `android/app/build/outputs/apk/release/app-release.apk`. Tests and README images: `./gradlew testDebugUnitTest` and `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Made by <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT license</a></sub></div>
