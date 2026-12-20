<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="README.en.md">English</a>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**Der Startbildschirm, der einfach tut, was er soll.**

Alles, was man von einem guten Launcher kennt · schnell, sparsam, 1,5 MB · kostenlos, ohne Werbung, Konto und Tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Schnellstart](#schnellstart) · [Funktionen](#funktionen) · [Was geht, was nicht](#was-geht-was-nicht) · [Änderungen](CHANGELOG.md)

<sub>Android ab 8 · Handy und Tablet · Deutsch und Englisch</sub>

</div>

<p align="center"><img src="docs/handy.png" width="960" alt="Startbildschirm, App-Übersicht mit Gruppen, Ordner, Einstellungen, Designs der App-Übersicht"></p>

## Highlights

- **Alles Gewohnte, nichts Überflüssiges.** Freies Raster, bis zu 12 Seiten, Dock mit Seiten, Ordner, Widgets als Stapel, Gesten, Icon-Pakete. Keine Pro-Version.
- **Alles anpassbar, überall.** Jedes Symbol umbenennen und frei wählen, Designs für Dock, App-Übersicht und Seitenwechsel mit Vorschau.
- **Benachrichtigungsmarken, die stimmen.** Gezählt nach den Einstellungen von Android, ohne laufende Dienste, und nach einem Abbruch von selbst wieder verbunden.
- **Sparsam.** Kein Hintergrunddienst, Widgets ruhen, wenn man sie nicht sieht, Symbole werden einmal gerendert und zwischengespeichert.
- **Deine Einrichtung zieht mit um.** Tägliche Sicherung, Sichern und Laden von Hand, Umzug aus Nova.

## Schnellstart

1. `Gimbo-Home-….apk` aus [Releases](../../releases/latest) am Handy installieren.
2. Die Home-Taste drücken und **Gimbo Home** wählen oder in der Begrüßung „Als Startbildschirm festlegen“ tippen.
3. Für die Marken den **Benachrichtigungszugriff** erlauben. Alles andere fragt die App erst, wenn du die Funktion einschaltest.

Die Einstellungen öffnet das Symbol „Anpassen“, ein langer Druck auf eine freie Stelle oder zwei Finger auseinanderziehen.

> Play Protect: *Trotzdem installieren*. Ist der Benachrichtigungszugriff ausgegraut (ab Android 13): **App-Info › ⋮ › Eingeschränkte Einstellungen zulassen**.

## Funktionen

| Bereich | Was es tut |
|---|---|
| **Startbildschirm** | Raster 3 × 3 bis 8 × 10, auch in halben Zellen, bis 12 Seiten mit Übersicht, sechs Übergänge, Layout sperren |
| **Ordner** | Vier Darstellungen, drei Öffnungsarten, eigene Farbe, auch im Dock |
| **Dock** | Bis 7 Plätze, 3 Reihen und 3 Seiten, sechs Designs, beim ersten Start schon belegt |
| **Widgets** | Größe frei ändern, Rand je Widget, Stapel zum Durchschalten |
| **App-Übersicht** | Raster, Liste oder Seiten, Gruppen, Sortierung nach Nutzung, Suche auch nach Anfangsbuchstaben, Apps ausblenden |
| **Symbole** | Umbenennen, eingebaute Symbole, eigenes Bild, Icon-Pakete (Nova, ADW, Apex), fünf Formen, Größe und Namen je Bereich |
| **Gesten** | Ein und zwei Finger, Wischen je Symbol, 16 Aktionen oder eine App |
| **Marken** | Punkt oder Zahl, Farbe, Ecke, Größe und Rand einstellbar |
| **Hintergrund** | Abdunkeln, Verläufe hinter Statusleiste und Dock |
| **Sicherung** | Täglich (7 Tage), eigener Ordner, Datei samt eigener Bilder, Umzug aus Nova und Launcher3-Datenbanken |
| **Updates** | Von GitHub, mit einem Tipp, Changelog in der App |

## Was geht, was nicht

- **Geht:** alle Widgets und App-Verknüpfungen, Arbeitsprofil, „Zum Startbildschirm hinzufügen“ aus anderen Apps.
- **Sperren, Letzte Apps, Screenshot und Ein/Aus-Menü per Geste** brauchen die Bedienungshilfe von Gimbo Home. Sie liest keine Bildschirminhalte.
- **Xiaomi, Huawei & Co.:** Bleiben die Marken stehen, unter Einstellungen › Berechtigungen & Akku Autostart erlauben und die Akku-Optimierung ausschalten.
- **Nicht möglich:** die Google-Feed-Seite links, die gibt Google für andere Launcher nicht frei.

## Darauf ist Verlass

- Änderungen werden gebündelt und atomar gespeichert, ein Absturz hinterlässt nichts halb Geschriebenes.
- Vor dem Laden einer Sicherung oder einem Umzug wird der jetzige Stand aufgehoben.
- Updates werden erst nach Prüfung von Prüfsumme und Signatur installiert.
- Kein Konto, keine Telemetrie. Benachrichtigungen werden nur gezählt, nie gelesen oder gesendet. Verbindet sich nur mit GitHub (Updates).

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## Lizenz

[MIT](LICENSE), ohne Gewähr. Enthält AndroidX und Jetpack Compose von Google (Apache-2.0), deren Bedingungen gelten. Namen anderer Launcher stehen nur hier, weil ihre Icon-Pakete und Sicherungen funktionieren; keine Verbindung zu ihnen. Nur für eigene Geräte oder mit Erlaubnis verwenden.

## Bauen

JDK 17 und Android SDK:

```powershell
cd android; ./gradlew assembleRelease
```

Tests und README-Bilder: `./gradlew testDebugUnitTest` und `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Entwickelt von <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT-Lizenz</a></sub></div>
