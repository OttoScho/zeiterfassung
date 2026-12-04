# Zeiterfassung – Open-Source Android-App

Einfache Arbeitszeiterfassung zum Ein- und Auschecken, mit PDF-Export.
Lizenz: MIT (frei verwendbar, veränderbar, weitergebbar).

## Funktionen

- **Einchecken / Auschecken** mit einem großen Knopf, laufende Uhr während der Arbeit
- Alle Zeiten werden **mit Datum dauerhaft gespeichert** (lokale Room-Datenbank, keine Cloud, kein Internet nötig)
- **Verlauf** aller Tage; Einträge antippen zum **Bearbeiten oder Löschen**
- **Nachtragen**, falls du vergessen hast einzuchecken
- **Übersicht**: Arbeitszeit und Saldo für heute, die aktuelle Kalenderwoche und den aktuellen Monat
- Verlauf gegliedert nach **Monat → Kalenderwoche → Tag**, jeweils mit Summen
- **PDF-Export** jederzeit – **alle Daten oder ein bestimmter Monat**: „PDF speichern“ (Speicherort wählen) oder „PDF teilen“ (E-Mail, WhatsApp, Drive …)

## Rechenregeln

| Regel | Wert |
|---|---|
| Pause | 30 Minuten, wenn die Arbeitszeit eines Tages **mehr als 6 Stunden** beträgt |
| Arbeitszeit | Arbeitsende − Arbeitsanfang − Pause |
| Saldo | Arbeitszeit − **7:42 h Soll** pro Arbeitstag: **+** = Überstunden, **−** = Minusstunden (rot) |

Beispiele: 07:30 – 17:00 = 9:30 h − 0:30 Pause = 9:00 h → **+1:18**.
08:00 – 14:00 = 6:00 h (keine Pause) → **−1:42**.
Nur Tage mit Einträgen zählen als Arbeitstage (Wochenende/Urlaub ohne Eintrag = kein Minus).

Mehrere Check-ins am selben Tag werden zusammengezählt. Die Regeln lassen sich in
`app/src/main/java/io/github/zeiterfassung/logic/WorkCalculator.kt` (Objekt `WorkRules`) ändern.

## Aufbau des PDFs

```
Jahr 2026
  Dezember 2026
  Datum            Arbeitsanfang – Arbeitsende   Pause   Arbeitszeit   Über-/Minusstd.
  Mi. 02.12.2026   08:00 – 14:00                    –         6:00          -1:42
  Fr. 04.12.2026   07:30 – 17:00                  0:30        9:00          +1:18
                   KW 49 (2 Tage)                 0:30       15:00          -0:24
  ...
  Summe Dezember 2026 (n Tage)                    ...         ...           ...
Summe Jahr 2026
```

## App bauen und aufs Handy bringen (Windows)

1. **Android Studio** installieren: https://developer.android.com/studio
2. ZIP entpacken → in Android Studio **File › Open** → den Ordner `Zeiterfassung` wählen.
   Beim ersten Öffnen lädt Android Studio alles Nötige herunter (dauert ein paar Minuten).
3. Handy per USB anschließen, am Handy **Entwickleroptionen → USB-Debugging** einschalten
   (Entwickleroptionen: *Einstellungen › Über das Telefon › 7× auf „Build-Nummer“ tippen*).
4. Oben in Android Studio dein Handy auswählen und auf **▶ Run** klicken – fertig.

**Ohne Kabel:** *Build › Build App Bundle(s) / APK(s) › Build APK(s)* → die Datei
`app/build/outputs/apk/debug/app-debug.apk` aufs Handy kopieren und öffnen
(Installation aus unbekannten Quellen erlauben).

**Ohne Android Studio:** Projekt auf GitHub hochladen – die mitgelieferte GitHub Action
(`.github/workflows/build.yml`) baut die APK automatisch; du findest sie unter *Actions › Artifacts*.

## Projektstruktur

```
app/src/main/java/io/github/zeiterfassung/
├── MainActivity.kt          Startpunkt der App
├── data/WorkEntry.kt        Datenbank (Tabelle, Abfragen, Room-Datenbank)
├── logic/WorkCalculator.kt  Pausen- und Überstundenberechnung
├── pdf/PdfExporter.kt       PDF-Erstellung (Android PdfDocument, keine Zusatzbibliothek)
└── ui/
    ├── WorkViewModel.kt     Verbindet Oberfläche und Datenbank
    └── MainScreen.kt        Oberfläche (Jetpack Compose)
```

Technik: Kotlin, Jetpack Compose (Material 3), Room, ViewModel · minSdk 26 (Android 8.0+).
