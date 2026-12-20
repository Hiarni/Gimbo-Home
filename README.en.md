<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**The home screen that simply does what it should.**

Everything you expect from a good launcher · fast, frugal, 1.5 MB · free, no ads, no account, no tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Quick start](#quick-start) · [Features](#features) · [What works, what doesn't](#what-works-what-doesnt) · [Changelog](CHANGELOG.en.md)

<sub>Android 8 or newer · phone and tablet · German and English</sub>

</div>

<p align="center"><img src="docs/en/handy.png" width="960" alt="Home screen, app drawer with groups, folder, settings, app drawer designs"></p>

## Highlights

- **Everything familiar, nothing superfluous.** Free grid, up to 12 pages, dock with pages, folders, widget stacks, gestures, icon packs. No pro version.
- **Everything customizable, everywhere.** Rename any icon and pick it freely, designs for dock, app drawer and page transition with preview.
- **Notification dots that are right.** Counted by Android's own settings, without ongoing services, and reconnected by itself after a drop.
- **Frugal.** No background service, widgets rest while you don't see them, icons are rendered once and cached.
- **Your setup moves with you.** Daily backup, manual backup and restore, import from Nova.

## Quick start

1. Install `Gimbo-Home-….apk` from [Releases](../../releases/latest) on your phone.
2. Press the home button and choose **Gimbo Home**, or tap "Set as home screen" in the welcome screen.
3. Allow **notification access** for the dots. Everything else is asked only when you turn the feature on.

Settings open from the "Customize" icon, a long press on an empty spot, or spreading two fingers.

> Play Protect: *Install anyway*. Notification access greyed out (Android 13+): **App info › ⋮ › Allow restricted settings**.

## Features

| Area | What it does |
|---|---|
| **Home screen** | Grid 3 × 3 to 8 × 10, also in half cells, up to 12 pages with overview, six transitions, lock layout |
| **Folders** | Four styles, three ways to open, own color, also in the dock |
| **Dock** | Up to 7 slots, 3 rows and 3 pages, six designs, filled on first start |
| **Widgets** | Free resizing, margin per widget, stacks to cycle through |
| **App drawer** | Grid, list or pages, groups, sort by usage, search by initials too, hide apps |
| **Icons** | Rename, built-in icons, own picture, icon packs (Nova, ADW, Apex), five shapes, size and labels per area |
| **Gestures** | One and two fingers, swipe per icon, 16 actions or an app |
| **Dots** | Dot or number, color, corner, size and ring adjustable |
| **Wallpaper** | Dim, gradients behind status bar and dock |
| **Backup** | Daily (7 days), own folder, file including own pictures, import from Nova and Launcher3 databases |
| **Updates** | From GitHub, one tap, changelog in the app |

## What works, what doesn't

- **Works:** all widgets and app shortcuts, work profile, "Add to home screen" from other apps.
- **Lock, recent apps, screenshot and power menu by gesture** need Gimbo Home's accessibility service. It reads no screen content.
- **Xiaomi, Huawei & co.:** If the dots stop, allow autostart and turn off battery optimization under Settings › Permissions & battery.
- **Not possible:** the Google feed page on the left, Google does not allow it for other launchers.

## You can rely on

- Changes are saved in batches and atomically, a crash leaves nothing half written.
- Before loading a backup or importing, the current state is kept.
- Updates are installed only after checking checksum and signature.
- No account, no telemetry. Notifications are only counted, never read or sent. Connects only to GitHub (updates).

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## License

[MIT](LICENSE), without warranty. Contains AndroidX and Jetpack Compose by Google (Apache-2.0), whose terms apply. Other launchers are named only because their icon packs and backups work; no affiliation. Use only on your own devices or with permission.

## Building

JDK 17 and Android SDK:

```powershell
cd android; ./gradlew assembleRelease
```

Tests and README images: `./gradlew testDebugUnitTest` and `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Made by <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT license</a></sub></div>
