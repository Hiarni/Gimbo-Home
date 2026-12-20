<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**The home screen that simply does its job.**

Everything you expect from a good launcher · fast, frugal, 1.4 MB · free, no ads, no account, no tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Fast and frugal](#fast-and-frugal) · [Features](#features) · [Setup](#setup) · [Building](#building) · [Changelog](CHANGELOG.en.md)

<sub>Android 8 and newer · phone and tablet · English and German</sub>

</div>

<p align="center"><img src="docs/en/handy.png" width="960" alt="Home screen, app drawer with groups, folder, settings, drawer designs"></p>

## Highlights

- **Everything familiar, nothing superfluous.** Any grid size, also fine in half cells, up to 12 home screens, dock with pages, folders, widgets in any size and as stacks, app drawer with search and groups, gestures, icon packs, icon shapes, hidden apps, app shortcuts on long press. No pro version, no ads, no account.
- **Everything customizable, everywhere.** Rename any icon and give it a built-in Gimbo icon, another app's icon, your own image or an icon from an icon pack: on the home screen, in the dock, in folders and in the drawer. Dock, drawer, page transition and page indicator come with designs to flip through, with preview.
- **One- and two-finger gestures.** Swipe, double tap, pinch and spread, plus a swipe gesture of its own on each icon. Choose from 16 actions, from the page overview to the torch, or any app.
- **Notification dots you can trust.** Gimbo Home counts through Android's official interface and respects what you set in the system: channels without "app icon badge", ongoing services (music, navigation) and group summaries don't count. If the connection drops, Gimbo Home gets it back by itself. Dot or number, separately per app and work profile; colour, corner, size and ring as you like.
- **Your setup is safe, and it moves with you.** Every day Gimbo Home keeps the state before the first change (the last 7 days), optionally also in a folder of your choice that survives a reinstall. Plus manual save and load as a single file. From your previous launcher, Gimbo Home takes over pages, dock, folders, widgets and shortcuts straight from the Nova backup.
- **Icon packs for Nova, ADW and Apex** work out of the box, plus five shapes for modern icons.
- **Keeps itself up to date.** New versions come straight from GitHub and are only installed after checking their signature with the Gimbo key.

## Fast and frugal

A launcher is always running. So Gimbo Home is built to do nothing while nothing happens:

- **No background service, no polling.** Android reports new, removed and updated apps itself. For the dots Gimbo Home only records the one notification that just arrived or left, in the background, and several in quick succession in one go. A timer ticking every second or a running navigation cost practically nothing.
- **Widgets rest when you don't see them.** As soon as an app is in front, widgets get no more updates; they catch up when you return.
- **Icons once, in the right size.** Each icon is rendered once with icon pack, shape and work profile badge, kept in memory and also cached on the device, so it's there right away after a reboot. Loading happens in the background, at most four at a time, so the drawer scrolls smoothly. When memory runs low, Gimbo Home frees half first.
- **Compiled ahead.** A startup profile lets Android compile Gimbo Home's code at install time: faster first start, smooth scrolling from the beginning.
- **Saving without stutter.** Changes are bundled and written in the background, atomically, so even a crash leaves nothing half-written.
- **Small.** The whole app is 1.4 MB, with no third-party libraries besides AndroidX.
- **Internet only for updates.** At most every 3 hours when opened, can be turned off. Otherwise no connection, no telemetry.

## Features

| Area | What it does |
|---|---|
| **Home screen** | Grid from 3 × 3 to 8 × 10, icon size 60 to 150 %, labels in white or dark, adjustable size, with or without shadow. Margin around the grid adjustable, fine grid for icons and widgets in half cells. Search bar at the top or below the dock. Long press and drag to move; drag to the edge to change page, and if a page is full the icon moves to the next free spot. Drag up onto "Remove", "App info" or "Uninstall". "Lock layout" prevents accidental moves |
| **Pages** | Up to 12 home screens, default page of your choice, endless scrolling, keep empty pages or close them by themselves. Six transitions (slide, depth, zoom, cube, fade, stack), page indicator as dots, line or number. Pinch with two fingers for the page overview: add, move, remove pages and set the default one |
| **Folders** | Drag one icon onto another, done. Rename, own colour; as a 2 × 2 or 3 × 3 grid, stack or folder sign, with its own shape, background and size. Opens as a window, from below or full screen, with the background, opacity, columns and icon size you like. Drag items out, dissolve; a folder with only one app dissolves itself. Also in the dock. Optionally a tap starts the first app and a swipe opens the folder. The dot shows the sum of its contents |
| **Dock** | 3 to 7 slots in up to 3 rows and on up to 3 swipeable pages, six designs (glass, solid, floating, bar, line, none), opacity, icon size, labels, can be turned off. On first start filled with phone, messages, app drawer, browser and camera; the first page already holds gallery, Play Store, system settings and "Customize" |
| **Widgets** | All widgets of the system, grouped by app with preview. Resize with handles, optionally freely beyond what the widget allows; margin for all or per widget, reconfigure where the widget offers it. Stacks: several widgets in one spot, switched by tapping the dots or on their own. Other apps can put widgets and shortcuts on the home screen ("Add to home screen") |
| **App drawer** | Swipe up or tap its icon in the dock. As grid, list or horizontal pages; background like the theme, light, dark, black or glass, opacity, blur behind (Android 12+). 3 to 7 columns, icon size, spacing. Sorted A–Z, newest first or most used, "Recently used" on top, your own groups as tabs or as folders and a tab for the work profile. Search field at the top or bottom; search ignores accents, matches initials ("gm" finds "Google Maps"), Enter starts the first hit, otherwise web search. Letter index to jump, hide apps |
| **Edit** | Long press › Edit, on the home screen, in the dock, in a folder and in the drawer: name, over 70 built-in Gimbo icons in ten colours and three styles, another app's icon, your own image (cropped square), an icon from an icon pack with search, swipe up and down gestures on exactly this icon or folder. An app's name and icon apply everywhere |
| **Actions** | Launcher functions as icons of their own, anywhere on the home screen and in the dock: app drawer, search, page overview, widgets, wallpaper, torch, camera, assistant, lock, screenshot and more. Long press an empty spot › Add action |
| **Long press** | The app's shortcuts (e.g. "New message"), app info, edit, groups, remove, uninstall. Long press a shortcut and drag it where you want it. On an empty spot: widgets, add action, pages, wallpaper, lock layout, settings |
| **Gestures** | One finger: swipe up and down, double tap. Two fingers: swipe up and down, pinch and spread. Plus the home button on the home screen and swipe gestures per icon and folder. Each one of the 16 actions (app drawer, search, notifications, quick settings, page overview, lock, recent apps, screenshot, power menu, split screen, torch …), any app or nothing |
| **Icons** | Icon packs (Nova, ADW, Apex and compatible), shape like the system, circle, squircle, rounded or square, custom icons per app. Icon size everywhere at once or per area (home screen, dock, folders, drawer), labels on or off per area, in five fonts and three weights. Work profile apps with badge |
| **Dots** | Dot or number in the app's colour, red, orange, blue, green, purple or white; in any of the four corners, 60 to 160 % in size, with or without ring. Can be turned off separately for dock, drawer and folders, with a preview in settings. Reliable after reboot and after updates |
| **Wallpaper** | Choose an image, dim it up to 70 %, shades behind status bar and dock for better legibility, light or dark status bar icons, scroll with pages |
| **Appearance** | Light, dark or system; status bar on or off; landscape (always on tablets) |
| **Backup** | Automatic daily (7 days), optionally to a folder of your choice; save and load manually as a file. Your own icon images travel inside the file, so moving to a new phone loses nothing. Widgets reconnect after loading where Android allows it. Move over from Nova (.novabackup) and launchers with a Launcher3 database: pages, dock, folders, widgets and shortcuts; the current state is backed up first |
| **Permissions** | Only what's needed, each with an explanation and only when you want the feature: default home app, notification access (dots), accessibility (only lock, recent apps, screenshot, power menu and split screen), notifications (update notice). On makers that kill apps in the background (Xiaomi, Huawei, Samsung, OnePlus …) Gimbo Home leads you straight to battery and autostart |
| **Updates** | Checks GitHub, shows what's new and installs with one tap, only with a valid signature. The full changelog is also in the app under "About › Changelog" |

## Setup

1. Open `Gimbo-Home-….apk` from [Releases](../../releases/latest) on your phone and install it (the first time, allow installing from this source).
2. Press the home button and choose **Gimbo Home**, or tap "Set" in the welcome screen.
3. The welcome screen also offers **notification access** for the dots. Everything else Gimbo Home only asks for when you turn the feature on.

Settings open with the "Customize" icon on the first page, a long press on an empty spot, a two-finger spread, or from the app entry "Gimbo Home settings".

> If Play Protect warns: *Install anyway*. Gimbo Home is open source and not distributed through the Play Store, so Google doesn't know it yet. The checksum (SHA-256) is in the release notes, signed with the Gimbo key.

**Notification access or accessibility greyed out (Android 13+)?** Android restricts these for apps not installed from the Play Store. Allow them under **App info › ⋮ › Allow restricted settings**, then turn them on again; Gimbo Home shows the way in the right place.

**Xiaomi, Redmi, Poco, Huawei & co.:** If the dots stop updating after a while, turn off battery optimization and allow autostart under **Settings › Permissions & battery**. This costs practically no battery, because Gimbo Home only works when a notification arrives.

**Switching from another launcher:** Gimbo Home sets up a tidy dock on first start; folders and pages are rebuilt in a few minutes. Layouts from other launchers can't be imported, because each stores them differently.

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## License and legal

- **License:** Gimbo Home is released under the [MIT license](LICENSE). You may use, modify and share it as long as the copyright notice is kept. The software is provided without warranty.
- **Third parties:** AndroidX and Jetpack Compose by Google (Apache-2.0).
- **Privacy:** No telemetry, no account, no cloud. Notifications are only counted, never read, stored or sent. The accessibility service reads no screen content. Gimbo Home is not affiliated with any other launcher; other launchers are named here only because their icon packs work and their backups can be imported.

## Building

JDK 17 and Android SDK (path in `android/local.properties`):

```powershell
cd android; ./gradlew assembleRelease
```

Result: `android/app/build/outputs/apk/release/app-release.apk`. Tests and README images: `./gradlew testDebugUnitTest` and `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Made by <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT license</a></sub></div>
