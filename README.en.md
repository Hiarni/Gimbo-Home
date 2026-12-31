<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**The home screen that simply does what it should.**

Everything you expect from a good launcher · fast, frugal, 2 MB · free, no ads, no account, no tracking

![Version](https://img.shields.io/github/v/release/Hiarni/Gimbo-Home?label=Version&color=5b6cff)
![Android](https://img.shields.io/badge/Android-8%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7f52ff?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0-f5a623)

[**Download APK**](../../releases/latest) · [**All versions**](../../releases) · [**Changelog**](CHANGELOG.en.md)

<sub>Android 8 or newer · phone and tablet, portrait and landscape · German and English</sub>

</div>

<p align="center"><img src="docs/en/handy.png" width="960" alt="Home screen, app drawer with groups, search with sections, folder, settings, icon styles"></p>

## Highlights

- **Everything familiar, nothing superfluous.** Free grid, up to 12 pages, dock with pages, folders, widget stacks, gestures, icon packs. No pro version.
- **Everything customizable, everywhere.** Five own icon styles without an icon pack, among them "Dusk" and "Floating" with hand-drawn symbols for the most common apps, optionally per dock and folder. Pick every icon individually. Designs for dock, app drawer and page transition with preview.
- **One search for everything.** Apps, contacts, events, files, settings, calculator and units, offline and sorted by kind. A name brings up number, address and directions, and "timer 10 min" or "navi graz" is done right away. Typos are fine.
- **Notification dots that are right.** Counted by Android's own settings, without ongoing services, reconnected by itself after a drop. The latest notifications show in the icon's menu.
- **Frugal.** No always-on service, widgets rest while you don't see them, icons are rendered once and cached.
- **Your setup moves with you.** Daily backup, manual backup and restore, import from other launchers.
- **Usable by everyone.** TalkBack announces icons, pages, colors and buttons by name, large touch targets, large fonts, landscape, tablets and foldables fit. On long settings pages a line at the edge shows where you are.

## What it looks like

<p align="center"><img src="docs/en/karten/stile.png" width="960" alt="The same home screen in Dusk, Floating, Pastel, Mono and Black &amp; White"><br><b>Five own icon styles</b><br><sub>switched with one tap, no icon pack needed</sub></p>

<p align="center"><img src="docs/en/karten/symbole.png" width="960" alt="Editing an app with original, styles, shape and background, a mixed home screen, changing several apps at once"><br><b>Every icon on its own</b><br><sub>original, style or icon pack per app, with its own shape, color and size, also for several at once</sub></p>

<p align="center"><img src="docs/en/karten/suchen.png" width="960" alt="Searching a name with number, address and directions, an event with its place, a timer by typing"><br><b>Search and get it done</b><br><sub>contact with directions, event with its place, timer, alarm and navigation right from the search field</sub></p>

<p align="center"><img src="docs/en/karten/kuerzel.png" width="960" alt="Shortcut for YouTube, suggestion for a typo, recent searches below the search field"><br><b>Get there faster</b><br><sub>shortcuts like "yt cats", "Did you mean" for typos, recent searches to tap</sub></p>

<table>
<tr>
<td width="50%" align="center"><img src="docs/en/karten/suche.png" alt="Calculator in search and results from contacts and files"><br><b>Search and calculate</b><br><sub>percent, units, contacts and files in the same field</sub></td>
<td width="50%" align="center"><img src="docs/en/karten/einstellungen.png" alt="Settings for dock and folders, light and dark"><br><b>Settings with preview</b><br><sub>light or dark, the line at the edge shows where you are</sub></td>
</tr>
<tr>
<td width="50%" align="center"><img src="docs/en/karten/menue.png" alt="App menu with the latest notifications, menu of an empty spot with icon styles"><br><b>One long press</b><br><sub>latest notifications on the icon, icon style on an empty spot</sub></td>
<td width="50%" align="center"><img src="docs/en/karten/ordner.png" alt="Folder as a window and opening from below"><br><b>Folders your way</b><br><sub>as a window, from below or full screen</sub></td>
</tr>
</table>

<table>
<tr>
<td width="50%" align="center"><img src="docs/en/karten/sperre.png" alt="Locked layout: app menu with latest notifications, app info and uninstall, menu of an empty spot with pages, unlock and settings"><br><b>Layout locked</b><br><sub>everything usual works, nothing can be edited</sub></td>
<td width="50%" align="center"><img src="docs/en/karten/seiten.png" alt="Locked layout: page overview without edit buttons, settings for pages with a note about the lock"><br><b>Pages stay as they are</b><br><sub>when locked just look and jump there, the settings change nothing either</sub></td>
</tr>
</table>

<p align="center"><img src="docs/en/karten/tablet.png" width="960" alt="Tablet in landscape: home screen and app drawer"><br><b>Tablet and landscape</b><br><sub>more columns, dock and search bar centered</sub></p>

## Quick start

1. Install `Gimbo-Home-….apk` from [Releases](../../releases/latest) on your phone.
2. Press the home button and choose **Gimbo Home**, or tap "Set as home screen" in the welcome screen.
3. Allow **notification access** for the dots. Everything else is asked only when you turn the feature on.

Settings open from the "Customize" icon, a long press on an empty spot, or spreading two fingers. Landscape on a phone: Settings › Grid and labels › **Allow landscape**, on tablets it is always on.

> Play Protect: *Install anyway*. Notification access greyed out (Android 13+): **App info › ⋮ › Allow restricted settings**.

## Features

| Area | What it does |
|---|---|
| **Home screen** | Grid 3 × 3 to 8 × 10, also in half cells<br>Up to 12 pages with overview, six transitions, endless scrolling<br>Labels in six fonts<br>Lock layout: nothing can be moved, changed or removed any more, including folders, groups and app drawer; pages, grid and dock stay locked in the settings too<br>New apps placed automatically if you like, status bar can be hidden, theme light, dark or like the system |
| **Search bar** | Freely placed, also above the dock, adjustable width, height and opacity, optionally with date<br>Up to four buttons with their own symbols, also as a filter for search |
| **Folders** | Seven styles, three ways to open, own color or own icon, also in the dock<br>Pick apps by long-pressing (hidden ones too), reorder by dragging<br>Optionally a tap starts the first app right away<br>Window placed freely (vertical, horizontal, width, margin) with border, corners, title and dimming |
| **Dock** | Up to 7 slots, 3 rows and 3 pages, six designs, filled on first start, at the edge on a phone in landscape |
| **Widgets** | Picker per app, also from the work profile, free resizing, margin per widget<br>Stacks to cycle through, by themselves too<br>Reconnect by themselves after updates, unfreezing or SD card |
| **App drawer** | Grid, list or pages, letter index, mark for new apps<br>Recently or most used apps on top, sort by usage or your own order by dragging<br>Own and automatic groups as tabs or folders, work profile as its own tab<br>Search field with own buttons, style, opacity and height |
| **Hidden apps** | Hidden apps protected by fingerprint<br>Private space (Android 15 and later) as its own section |
| **Search** | Apps also by initials and with typos, folders, app shortcuts, files, Android and own settings<br>Contacts also by place, company or number: call, write, directions, birthday; addresses straight to map or directions<br>Events from the calendars on the phone (turn on in settings), from Gimbo Calendar once its version supports it<br>Commands: "timer 10 min", "alarm 6:30", "call anna", "navi graz", "time in tokyo", "days until easter", "calendar week 12"<br>Shortcuts: "yt cats", "wiki vienna", plus maps, app store, Spotify, Amazon, eBay and translator<br>Calculator, percent and units, web search and app store, recent searches (can be turned off)<br>Results in sections with the search term highlighted, filter button in the search field |
| **Icons** | Five built-in styles: Dusk, Floating, Mono (six colors), Pastel, Black & White (five tones)<br>Well-known apps with a hand-drawn symbol, all others adapted automatically<br>Icon packs for other launchers incl. calendar icon, eleven shapes, own style for dock and folders |
| **Single icons** | Per app the original, a style, an icon pack, another app's icon or your own picture<br>Plus shape, background, size and name, everywhere or in one place only<br>Also for several apps at once, with undo |
| **Long press** | App shortcuts (drag them out too), latest notifications, edit, app info, hide, uninstall<br>On an empty spot widgets, actions, pages, wallpaper and icon style<br>With a locked layout only app info, shortcuts, latest notifications and uninstall, on an empty spot pages, settings and unlock |
| **Gestures** | Swipes, double tap, four two-finger gestures, the home button and swipes per icon<br>Assignable to 19 actions, an app or an app shortcut (e.g. a private browser window) |
| **Dots** | Dot or number, four fills, three shapes, twelve colors<br>Corner, edge position and size adjustable, latest notifications in the icon's menu |
| **Wallpaper** | Crop and dim a photo from the gallery, optionally moves along when changing pages, live wallpapers too<br>Gradients behind status bar, dock and navigation bar |
| **Backup** | Daily (7 days, deletable), own folder, file including own pictures<br>On the new phone the home screen stays as it was, even when apps arrive later<br>Import from other launchers (backup, layout export, database) |
| **Updates** | From GitHub, one tap, from the notification too, changelog in the app |

## What works, what doesn't

- **Works:** all widgets and app shortcuts, work profile, "Add to home screen" from other apps (only with an unlocked layout).
- **Private space (Android 15 and later):** sits below the app list, as a tab in the “Pages” layout. Nothing in it shows while it is locked. On Android 15, or when Android is set to hide the entry, open it by searching for “Private space”.
- **Lock, recent apps, screenshot and power menu by gesture** need Gimbo Home's accessibility service. It reads no screen content.
- **Xiaomi, Huawei & co.:** If the dots stop, allow autostart and turn off battery optimization under Settings › Permissions and battery.
- **Not possible:** the Google feed page on the left, Google does not allow it for other launchers.

## You can rely on

- Changes are saved in batches and atomically, a crash leaves nothing half written.
- Before loading a backup or importing, the current state is kept.
- If the saved data is damaged, the latest automatic backup steps in.
- Updates are installed only after checking checksum and signature.
- Protected hidden apps stay hidden everywhere: in search, gestures, widgets, pickers, previews and screenshots. Only gestures and buttons you assign to such an app yourself open it without unlocking.
- No account, no telemetry. Notifications, contacts and events are only read, never stored or sent. Recent searches stay on the device and are in no backup. Gimbo Home itself connects only to GitHub (updates); maps, web and shortcuts open in their app or the browser only when you tap.

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## License

[GPL-3.0](LICENSE), without warranty: anyone who passes on a modified Gimbo Home must publish the source under the same license. Versions up to 1.3.0 are under MIT. Contains AndroidX and Jetpack Compose by Google (Apache-2.0), whose terms apply. Icon packs and backups of other launchers work, there is no affiliation with their makers. Use only on your own devices or with permission.

## Building

JDK 17 and Android SDK:

```powershell
cd android; ./gradlew assembleRelease
```

Tests and README images (JDK 21 or newer): `./gradlew testDebugUnitTest` and `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots.deutsch'` (likewise `.english` and `*CardShots`, one at a time).

---

<div align="center"><sub>Made by <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">GPL-3.0</a></sub></div>
