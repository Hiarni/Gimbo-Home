<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <b>Deutsch</b> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <a href="README.en.md">English</a>

<img src="docs/icon.png" width="112" alt="Gimbo Home">

# Gimbo Home

**Der Startbildschirm, der einfach tut, was er soll.**

Alles, was man von einem guten Launcher kennt · schnell, sparsam, 1,4 MB · kostenlos, ohne Werbung, Konto und Tracking

[Download](../../releases/latest) · [Highlights](#highlights) · [Schnell und sparsam](#schnell-und-sparsam) · [Funktionen](#funktionen) · [Einrichten](#einrichten) · [Bauen](#bauen) · [Änderungen](CHANGELOG.md)

<sub>Android ab 8 · Handy und Tablet · Deutsch und Englisch</sub>

</div>

<p align="center"><img src="docs/handy.png" width="960" alt="Startbildschirm, App-Übersicht mit Gruppen, Ordner, Einstellungen, Designs der App-Übersicht"></p>

## Highlights

- **Alles Gewohnte, nichts Überflüssiges.** Raster frei wählbar, auch fein in halben Zellen, bis zu 12 Startbildschirme, Dock mit Seiten, Ordner, Widgets in jeder Größe und als Stapel, App-Übersicht mit Suche und Gruppen, Gesten, Icon-Pakete, Symbolformen, ausgeblendete Apps, App-Verknüpfungen per langem Druck. Keine Pro-Version, keine Werbung, kein Konto.
- **Alles anpassbar, überall.** Jedes Symbol lässt sich umbenennen und mit einem eingebauten Gimbo-Symbol, dem Symbol einer anderen App, eigenem Bild oder einem Symbol aus einem Icon-Paket versehen: auf dem Startbildschirm, im Dock, in Ordnern und in der App-Übersicht. Dock, App-Übersicht, Seitenübergang und Seitenanzeige haben Designs zum Durchblättern, mit Vorschau.
- **Gesten mit einem und zwei Fingern.** Wischen, doppelt tippen, zusammen- und auseinanderziehen, dazu eine eigene Wischgeste je Symbol. Zur Wahl stehen 16 Aktionen von der Seitenübersicht bis zur Taschenlampe oder eine beliebige App.
- **Benachrichtigungsmarken, die stimmen.** Gimbo Home zählt mit der offiziellen Schnittstelle von Android und hält sich an das, was du im System eingestellt hast: Kanäle ohne „App-Symbol-Marke“, laufende Dienste (Musik, Navigation) und Gruppen-Zusammenfassungen zählen nicht. Reißt die Verbindung ab, holt sie sich Gimbo Home von selbst zurück. Punkt oder Zahl, je App und Arbeitsprofil getrennt; Farbe, Ecke, Größe und Rand nach Wunsch.
- **Deine Einrichtung ist sicher, und sie zieht mit um.** Jeden Tag hebt Gimbo Home den Stand vor der ersten Änderung auf (die letzten 7 Tage), auf Wunsch zusätzlich in einem eigenen Ordner, der auch eine Neuinstallation übersteht. Dazu Sichern und Laden von Hand, als eine Datei. Vom bisherigen Launcher übernimmt Gimbo Home Seiten, Dock, Ordner, Widgets und Verknüpfungen direkt aus der Nova-Sicherung.
- **Icon-Pakete von Nova, ADW und Apex** funktionieren ohne Umweg, dazu fünf Symbolformen für moderne Symbole.
- **Selbst aktuell.** Neue Versionen kommen direkt von GitHub und werden erst nach Prüfung der Signatur mit dem Gimbo-Schlüssel installiert.

## Schnell und sparsam

Ein Launcher läuft immer. Darum ist Gimbo Home so gebaut, dass er nichts tut, solange nichts passiert:

- **Kein Hintergrunddienst, kein Abfragen im Takt.** Neue, entfernte und aktualisierte Apps meldet Android selbst. Für die Marken trägt Gimbo Home nur die eine Meldung nach, die gerade kommt oder geht, im Hintergrund und mehrere kurz hintereinander in einem Rutsch. Ein sekündlich tickender Timer oder eine laufende Navigation kosten so praktisch nichts.
- **Widgets ruhen, wenn du sie nicht siehst.** Sobald eine App im Vordergrund ist, bekommen die Widgets keine Updates mehr; beim Zurückkehren holen sie nach.
- **Symbole einmal, in der richtigen Größe.** Jedes Symbol wird einmal mit Icon-Paket, Form und Arbeitsprofil-Abzeichen gerendert, im Speicher gehalten und zusätzlich auf dem Gerät zwischengespeichert, damit es nach einem Neustart sofort da ist. Geladen wird im Hintergrund, höchstens vier gleichzeitig, damit die App-Übersicht beim Scrollen flüssig bleibt. Wird der Speicher knapp, gibt Gimbo Home zuerst die Hälfte frei.
- **Vorab übersetzt.** Ein Startprofil lässt Android den Code von Gimbo Home schon bei der Installation übersetzen: schneller erster Start, flüssiges Blättern von Anfang an.
- **Speichern ohne Ruckeln.** Änderungen werden gebündelt und im Hintergrund geschrieben, atomar, damit auch ein Absturz nichts halb Geschriebenes hinterlässt.
- **Klein.** Die ganze App sind 1,4 MB, ohne Bibliotheken von Drittanbietern außer AndroidX.
- **Internet nur für Updates.** Höchstens alle 3 Stunden beim Öffnen, abschaltbar. Sonst keine Verbindung, keine Telemetrie.

## Funktionen

| Bereich | Was es tut |
|---|---|
| **Startbildschirm** | Raster von 3 × 3 bis 8 × 10, Symbolgröße von 60 bis 150 %, Namen in Weiß oder Dunkel, in der Größe einstellbar, mit oder ohne Schatten. Rand um das Raster einstellbar, feines Raster für Symbole und Widgets in halben Zellen. Suchleiste oben oder unter dem Dock. Lang drücken und ziehen zum Verschieben; an den Rand ziehen blättert um, ist eine Seite voll, rückt das Symbol an den nächsten freien Platz. Oben auf „Entfernen“, „App-Info“ oder „Deinstallieren“ ziehen. „Layout sperren“ schützt vor versehentlichem Verschieben |
| **Seiten** | Bis 12 Startbildschirme, Startseite wählbar, endlos blättern, leere Seiten behalten oder von selbst schließen. Sechs Übergänge (Schieben, Tiefe, Zoom, Würfel, Überblenden, Stapel), Seitenanzeige als Punkte, Strich oder Zahl. Seitenübersicht mit zwei Fingern zusammenziehen: Seiten anlegen, verschieben, entfernen und als Startseite festlegen |
| **Ordner** | Ein Symbol auf ein anderes ziehen, fertig. Umbenennen, eigene Farbe; als Raster 2 × 2 oder 3 × 3, Stapel oder Ordnerzeichen, mit eigener Form, Fläche und Größe. Geöffnet als Fenster, von unten oder über den ganzen Bildschirm, mit Hintergrund, Deckkraft, Spalten und Symbolgröße nach Wunsch. Inhalt herausziehen, auflösen; ein Ordner mit nur einer App löst sich selbst auf. Auch im Dock. Auf Wunsch startet Antippen die erste App und Wischen öffnet den Ordner. Die Marke zeigt die Summe des Inhalts |
| **Dock** | 3 bis 7 Plätze in bis zu 3 Reihen und auf bis zu 3 Seiten zum Wischen, sechs Designs (Glas, Fläche, schwebend, Leiste, Linie, ohne), Deckkraft, Symbolgröße, Namen, abschaltbar. Beim ersten Start mit Telefon, Nachrichten, App-Übersicht, Browser und Kamera belegt; auf der ersten Seite liegen schon Galerie, Play Store, System-Einstellungen und „Anpassen“ |
| **Widgets** | Alle Widgets des Systems, nach App gruppiert mit Vorschau. Größe ändern mit Griffen, auf Wunsch frei über die Vorgaben des Widgets hinaus; Rand für alle oder je Widget, neu einstellen, wo das Widget es anbietet. Stapel: mehrere Widgets auf einem Platz, per Tipp auf die Punkte oder von selbst durchgeschaltet. Andere Apps können Widgets und Verknüpfungen auf den Startbildschirm legen („Zum Startbildschirm hinzufügen“) |
| **App-Übersicht** | Nach oben wischen oder das Symbol im Dock. Als Raster, Liste oder waagrechte Seiten; Hintergrund wie das Design, hell, dunkel, schwarz oder Glas, Deckkraft, Unschärfe dahinter (ab Android 12). 3 bis 7 Spalten, Symbolgröße, Abstand. Sortiert A–Z, neueste zuerst oder meistgenutzt, „Zuletzt benutzt“ oben, eigene Gruppen als Tabs oder als Ordner und ein Tab fürs Arbeitsprofil. Suchfeld oben oder unten; die Suche übersieht Umlaute und Akzente, findet auch Anfangsbuchstaben („gm“ findet „Google Maps“), Enter startet den ersten Treffer, sonst Websuche. Buchstabenleiste zum Springen, Apps ausblenden |
| **Bearbeiten** | Lang drücken › Bearbeiten, auf dem Startbildschirm, im Dock, im Ordner und in der App-Übersicht: Name, über 70 eingebaute Gimbo-Symbole in zehn Farben und drei Stilen, das Symbol einer anderen App, eigenes Bild (wird quadratisch zugeschnitten), Symbol aus einem Icon-Paket mit Suche, Wischgesten nach oben und unten auf genau diesem Symbol oder Ordner. Name und Symbol einer App gelten überall |
| **Aktionen** | Launcher-Funktionen als eigene Symbole, frei auf dem Startbildschirm und im Dock: App-Übersicht, Suche, Seitenübersicht, Widgets, Hintergrundbild, Taschenlampe, Kamera, Assistent, Sperren, Screenshot und mehr. Lang auf eine freie Stelle drücken › Aktion hinzufügen |
| **Langer Druck** | Die App-Verknüpfungen (z. B. „Neue Nachricht“), App-Info, Bearbeiten, Gruppen, Entfernen, Deinstallieren. Eine Verknüpfung lang drücken und an die gewünschte Stelle ziehen. Auf einer freien Stelle: Widgets, Aktion hinzufügen, Seiten, Hintergrundbild, Layout sperren, Einstellungen |
| **Gesten** | Ein Finger: nach oben und unten wischen, doppelt tippen. Zwei Finger: nach oben und unten wischen, zusammen- und auseinanderziehen. Dazu die Home-Taste auf dem Startbildschirm und Wischgesten je Symbol und Ordner. Jeweils eine der 16 Aktionen (App-Übersicht, Suche, Benachrichtigungen, Schnelleinstellungen, Seitenübersicht, Sperren, Letzte Apps, Screenshot, Ein/Aus-Menü, geteilter Bildschirm, Taschenlampe …), eine beliebige App oder nichts |
| **Symbole** | Icon-Pakete (Nova, ADW, Apex und kompatible), Form wie das System, Kreis, Squircle, abgerundet oder Quadrat, eigene Symbole je App. Symbolgröße überall auf einmal oder je Bereich (Startbildschirm, Dock, Ordner, App-Übersicht), Namen je Bereich ein- und ausblenden, in fünf Schriftarten und drei Stärken. Arbeitsprofil-Apps mit Abzeichen |
| **Marken** | Punkt oder Zahl in der Farbe der App, Rot, Orange, Blau, Grün, Lila oder Weiß; in jeder der vier Ecken, 60 bis 160 % groß, mit oder ohne Rand. Einzeln für Dock, App-Übersicht und Ordner abschaltbar, mit Vorschau in den Einstellungen. Zuverlässig nach Neustart und nach Updates |
| **Hintergrundbild** | Bild wählen, bis 70 % abdunkeln, Verläufe hinter Statusleiste und Dock für bessere Lesbarkeit, helle oder dunkle Symbole in der Statusleiste, beim Blättern mitbewegen |
| **Darstellung** | Hell, dunkel oder wie das System; Statusleiste ein oder aus; Querformat (auf Tablets immer) |
| **Sicherung** | Täglich automatisch (7 Tage), optional in einen eigenen Ordner; von Hand als Datei sichern und laden. Eigene Symbol-Bilder reisen in der Datei mit, ein Umzug aufs neue Handy verliert nichts. Widgets verbinden sich nach dem Laden neu, wo Android es erlaubt. Umzug aus Nova (.novabackup) und Launchern mit Launcher3-Datenbank: Seiten, Dock, Ordner, Widgets und Verknüpfungen; vorher wird der jetzige Stand gesichert |
| **Berechtigungen** | Nur das Nötige, jede mit Erklärung und erst, wenn du die Funktion willst: Standard-Startbildschirm, Benachrichtigungszugriff (Marken), Bedienungshilfe (nur Sperren, Letzte Apps, Screenshot, Ein/Aus-Menü und geteilter Bildschirm), Benachrichtigungen (Update-Hinweis). Bei Herstellern, die Apps im Hintergrund beenden (Xiaomi, Huawei, Samsung, OnePlus …), führt Gimbo Home direkt zu Akku und Autostart |
| **Updates** | Prüft bei GitHub, zeigt die Neuerungen und installiert mit einem Tipp, nur mit gültiger Signatur. Alle Änderungen auch in der App unter „Über › Änderungen“ |

## Einrichten

1. `Gimbo-Home-….apk` aus [Releases](../../releases/latest) am Handy öffnen und installieren (beim ersten Mal das Installieren aus dieser Quelle erlauben).
2. Die Home-Taste drücken und **Gimbo Home** wählen, oder in der Begrüßung auf „Festlegen“ tippen.
3. Die Begrüßung bietet noch den **Benachrichtigungszugriff** für die Marken an. Alles andere fragt Gimbo Home erst, wenn du die Funktion einschaltest.

Die Einstellungen öffnen sich über das Symbol „Anpassen“ auf der ersten Seite, einen langen Druck auf eine freie Stelle, mit zwei Fingern auseinanderziehen oder aus dem App-Eintrag „Gimbo-Home-Einstellungen“.

> Warnt Play Protect: *Trotzdem installieren*. Gimbo Home ist quelloffen und nicht über den Play Store verteilt, darum kennt Google es noch nicht. Die Prüfsumme (SHA-256) steht in den Release-Notizen, signiert mit dem Gimbo-Schlüssel.

**Benachrichtigungszugriff oder Bedienungshilfe ausgegraut (ab Android 13)?** Android sperrt diese Rechte bei Apps, die nicht aus dem Play Store kommen. Freigeben unter **App-Info › ⋮ › Eingeschränkte Einstellungen zulassen**, dann erneut einschalten; Gimbo Home zeigt den Weg an der passenden Stelle.

**Xiaomi, Redmi, Poco, Huawei & Co.:** Bleiben die Marken nach einer Weile stehen, unter **Einstellungen › Berechtigungen & Akku** die Akku-Optimierung ausschalten und den Autostart erlauben. Das kostet praktisch keinen Akku, weil Gimbo Home nur arbeitet, wenn eine Meldung kommt.

**Von einem anderen Launcher wechseln:** Gimbo Home legt beim ersten Start ein aufgeräumtes Dock an; Ordner und Seiten baust du in wenigen Minuten nach. Layouts anderer Launcher lassen sich nicht übernehmen, weil jeder sie anders speichert.

<p align="center"><img src="docs/banner.png" width="760" alt="Gimbo Home"></p>

## Lizenz und Rechtliches

- **Lizenz:** Gimbo Home steht unter der [MIT-Lizenz](LICENSE). Nutzen, ändern und weitergeben ist erlaubt, solange der Copyright-Hinweis erhalten bleibt. Die Software wird ohne Gewähr bereitgestellt.
- **Drittanbieter:** AndroidX und Jetpack Compose von Google (Apache-2.0).
- **Datenschutz:** Keine Telemetrie, kein Konto, keine Cloud. Benachrichtigungen werden nur gezählt, nie gelesen, gespeichert oder gesendet. Die Bedienungshilfe liest keine Bildschirminhalte. Gimbo Home ist mit keinem anderen Launcher verbunden; Namen anderer Launcher stehen hier nur, weil ihre Icon-Pakete funktionieren und ihre Sicherungen übernommen werden können.

## Bauen

JDK 17 und Android SDK (Pfad in `android/local.properties`):

```powershell
cd android; ./gradlew assembleRelease
```

Ergebnis: `android/app/build/outputs/apk/release/app-release.apk`. Tests und README-Bilder: `./gradlew testDebugUnitTest` bzw. `./gradlew :app:recordPaparazziDebug --tests '*PhoneShots*'`.

---

<div align="center"><sub>Entwickelt von <a href="https://github.com/Hiarni">Hiarni</a> · <a href="LICENSE">MIT-Lizenz</a></sub></div>
