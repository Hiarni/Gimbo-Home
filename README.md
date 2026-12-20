<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="README.en.md">English</a>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**Der Startbildschirm, der einfach tut, was er soll.**

Alles, was man von einem guten Launcher kennt · schnell, sparsam, 1,3 MB · kostenlos, ohne Werbung, Konto und Tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Schnell und sparsam](#schnell-und-sparsam) · [Funktionen](#funktionen) · [Einrichten](#einrichten) · [Bauen](#bauen) · [Änderungen](CHANGELOG.md)

<sub>Android ab 8 · Handy und Tablet · Deutsch und Englisch</sub>

</div>

<p align="center"><img src="docs/handy.png" width="900" alt="Startbildschirm, App-Schublade, Ordner, Einstellungen"></p>

## Highlights

- **Alles Gewohnte, nichts Überflüssiges.** Raster frei wählbar, Dock, Ordner, Widgets in jeder Größe, App-Schublade mit Suche, Gesten, Icon-Pakete, Symbolformen, ausgeblendete Apps, App-Verknüpfungen per langem Druck. Keine Pro-Version, keine Werbung, kein Konto.
- **Benachrichtigungsmarken, die stimmen.** Gimbo Home zählt mit der offiziellen Schnittstelle von Android und hält sich an das, was du im System eingestellt hast: Kanäle ohne „App-Symbol-Marke“, laufende Dienste (Musik, Navigation) und Gruppen-Zusammenfassungen zählen nicht. Reißt die Verbindung ab, holt sie sich Gimbo Home von selbst zurück. Punkt oder Zahl, je App und Arbeitsprofil getrennt.
- **Deine Einrichtung ist sicher.** Jeden Tag hebt Gimbo Home den Stand vor der ersten Änderung auf (die letzten 7 Tage), auf Wunsch zusätzlich in einem eigenen Ordner, der auch eine Neuinstallation übersteht. Dazu Sichern und Laden von Hand, als eine Datei.
- **Icon-Pakete von Nova, ADW und Apex** funktionieren ohne Umweg, dazu fünf Symbolformen für moderne Symbole.
- **Selbst aktuell.** Neue Versionen kommen direkt von GitHub und werden erst nach Prüfung der Signatur mit dem Gimbo-Schlüssel installiert.

## Schnell und sparsam

Ein Launcher läuft immer. Darum ist Gimbo Home so gebaut, dass er nichts tut, solange nichts passiert:

- **Kein Hintergrunddienst, kein Abfragen im Takt.** Neue, entfernte und aktualisierte Apps meldet Android selbst. Für die Marken trägt Gimbo Home nur die eine Meldung nach, die gerade kommt oder geht, im Hintergrund und mehrere kurz hintereinander in einem Rutsch. Ein sekündlich tickender Timer oder eine laufende Navigation kosten so praktisch nichts.
- **Widgets ruhen, wenn du sie nicht siehst.** Sobald eine App im Vordergrund ist, bekommen die Widgets keine Updates mehr; beim Zurückkehren holen sie nach.
- **Symbole einmal, in der richtigen Größe.** Jedes Symbol wird einmal mit Icon-Paket, Form und Arbeitsprofil-Abzeichen gerendert und im Speicher gehalten. Geladen wird im Hintergrund, höchstens vier gleichzeitig, damit die Schublade beim Scrollen flüssig bleibt. Wird der Speicher knapp, gibt Gimbo Home zuerst die Hälfte frei.
- **Speichern ohne Ruckeln.** Änderungen werden gebündelt und im Hintergrund geschrieben, atomar, damit auch ein Absturz nichts halb Geschriebenes hinterlässt.
- **Klein.** Die ganze App sind 1,3 MB, ohne Bibliotheken von Drittanbietern außer AndroidX.
- **Internet nur für Updates.** Höchstens alle 3 Stunden beim Öffnen, abschaltbar. Sonst keine Verbindung, keine Telemetrie.

## Funktionen

| Bereich | Was es tut |
|---|---|
| **Startbildschirm** | Raster von 3 × 3 bis 8 × 10, beliebig viele Seiten, Symbolgröße von 60 bis 150 %, Namen ein- oder ausblenden. Lang drücken und ziehen zum Verschieben; an den Rand ziehen blättert um, ist eine Seite voll, rückt das Symbol an den nächsten freien Platz. Oben auf „Entfernen“, „App-Info“ oder „Deinstallieren“ ziehen. Leere Seiten verschwinden von selbst. „Layout sperren“ schützt vor versehentlichem Verschieben |
| **Ordner** | Ein Symbol auf ein anderes ziehen, fertig. Umbenennen, Inhalt herausziehen, auflösen; ein Ordner mit nur einer App löst sich selbst auf. Auch im Dock. Die Marke zeigt die Summe des Inhalts |
| **Dock** | 3 bis 7 Plätze, mit oder ohne Hintergrund, abschaltbar. Beim ersten Start schon mit Telefon, Nachrichten, Browser, Kamera und Galerie belegt |
| **Widgets** | Alle Widgets des Systems, nach App gruppiert mit Vorschau. Größe ändern mit Griffen, neu einstellen, wo das Widget es anbietet. Andere Apps können Widgets und Verknüpfungen auf den Startbildschirm legen („Zum Startbildschirm hinzufügen“) |
| **App-Schublade** | Nach oben wischen. 3 bis 7 Spalten, Deckkraft einstellbar, Buchstabenleiste zum Springen. Suche ohne Rücksicht auf Umlaute und Akzente, auch nach Anfangsbuchstaben („gm“ findet „Google Maps“), Enter startet den ersten Treffer, sonst Websuche. Apps umbenennen oder ausblenden |
| **Langer Druck** | Die App-Verknüpfungen (z. B. „Neue Nachricht“), App-Info, Umbenennen, Entfernen, Deinstallieren. Eine Verknüpfung lang drücken legt sie auf den Startbildschirm |
| **Gesten** | Nach oben und unten wischen, doppelt tippen, zwei Finger zusammenziehen und die Home-Taste auf dem Startbildschirm: jeweils App-Schublade, Suche, Benachrichtigungen, Schnelleinstellungen, Bildschirm sperren, Letzte Apps, Einstellungen, eine beliebige App oder nichts |
| **Symbole** | Icon-Pakete (Nova, ADW, Apex und kompatible), Form wie das System, Kreis, Squircle, abgerundet oder Quadrat. Arbeitsprofil-Apps mit Abzeichen |
| **Marken** | Punkt in der Farbe der App oder Zahl, abschaltbar. Zuverlässig nach Neustart und nach Updates |
| **Darstellung** | Hell, dunkel oder wie das System; Statusleiste ein oder aus; Hintergrund mitbewegen; Querformat (auf Tablets immer) |
| **Sicherung** | Täglich automatisch (7 Tage), optional in einen eigenen Ordner; von Hand als Datei sichern und laden. Widgets verbinden sich nach dem Laden neu, wo Android es erlaubt |
| **Berechtigungen** | Nur das Nötige, jede mit Erklärung und erst, wenn du die Funktion willst: Standard-Startbildschirm, Benachrichtigungszugriff (Marken), Bedienungshilfe (nur Sperren und Letzte Apps), Benachrichtigungen (Update-Hinweis). Bei Herstellern, die Apps im Hintergrund beenden (Xiaomi, Huawei, Samsung, OnePlus …), führt Gimbo Home direkt zu Akku und Autostart |
| **Updates** | Prüft bei GitHub, zeigt die Neuerungen und installiert mit einem Tipp, nur mit gültiger Signatur. Alle Änderungen auch in der App unter „Über › Änderungen“ |

## Einrichten

1. `Gimbo-Home-….apk` aus [Releases](../../releases/latest) am Handy öffnen und installieren (beim ersten Mal das Installieren aus dieser Quelle erlauben).
2. Die Home-Taste drücken und **Gimbo Home** wählen, oder in der Begrüßung auf „Festlegen“ tippen.
3. Die Begrüßung bietet noch den **Benachrichtigungszugriff** für die Marken an. Alles andere fragt Gimbo Home erst, wenn du die Funktion einschaltest.

Die Einstellungen öffnen sich über einen langen Druck auf eine freie Stelle, mit zwei Fingern zusammenziehen oder aus dem App-Eintrag „Gimbo-Home-Einstellungen“.

> Warnt Play Protect: *Trotzdem installieren*. Gimbo Home ist quelloffen und nicht über den Play Store verteilt, darum kennt Google es noch nicht. Die Prüfsumme (SHA-256) steht in den Release-Notizen, signiert mit dem Gimbo-Schlüssel.

**Benachrichtigungszugriff oder Bedienungshilfe ausgegraut (ab Android 13)?** Android sperrt diese Rechte bei Apps, die nicht aus dem Play Store kommen. Freigeben unter **App-Info › ⋮ › Eingeschränkte Einstellungen zulassen**, dann erneut einschalten; Gimbo Home zeigt den Weg an der passenden Stelle.

**Xiaomi, Redmi, Poco, Huawei & Co.:** Bleiben die Marken nach einer Weile stehen, unter **Einstellungen › Berechtigungen & Akku** die Akku-Optimierung ausschalten und den Autostart erlauben. Das kostet praktisch keinen Akku, weil Gimbo Home nur arbeitet, wenn eine Meldung kommt.

**Von einem anderen Launcher wechseln:** Gimbo Home legt beim ersten Start ein aufgeräumtes Dock an; Ordner und Seiten baust du in wenigen Minuten nach. Layouts anderer Launcher lassen sich nicht übernehmen, weil jeder sie anders speichert.

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## Lizenz und Rechtliches

- **Lizenz:** Gimbo Home steht unter der [MIT-Lizenz](LICENSE). Nutzen, ändern und weitergeben ist erlaubt, solange der Copyright-Hinweis erhalten bleibt. Die Software wird ohne Gewähr bereitgestellt.
- **Drittanbieter:** AndroidX und Jetpack Compose von Google (Apache-2.0).
- **Datenschutz:** Keine Telemetrie, kein Konto, keine Cloud. Benachrichtigungen werden nur gezählt, nie gelesen, gespeichert oder gesendet. Die Bedienungshilfe liest keine Bildschirminhalte. Gimbo Home ist mit keinem anderen Launcher verbunden; Namen anderer Launcher stehen hier nur, weil ihre Icon-Pakete funktionieren.

## Bauen

JDK 17 und Android SDK (Pfad in `android/local.properties`):

```powershell
cd android; ./gradlew assembleRelease
```

Ergebnis: `android/app/build/outputs/apk/release/app-release.apk`. Tests und README-Bilder: `./gradlew testDebugUnitTest` bzw. `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Entwickelt von <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT-Lizenz</a></sub></div>
