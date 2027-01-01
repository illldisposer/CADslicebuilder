# CADslicebuilder

<p align="center"><img src="docs/CADslicebuilder_Status.png" width="360" alt="CADslicebuilder"></p>

Android-App zum Bearbeiten, Slicen und Drucken von 3D-Modellen – komplett auf dem Handy, ohne PC. Slicing läuft direkt auf dem Gerät mit der nativen **OrcaSlicer-Engine**.

**Urheber von CADslicebuilder:** Christian Krimmel ([illldisposer](https://github.com/illldisposer))

Fork von [OrkanSlicer](https://github.com/Exa201/OrkanSlicer) 0.8.409 · App-ID `com.illldisposer.cadslicebuilder`

**Version:** 1.6.27-beta

**Download:** [CADslicebuilder.apk](https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk) (Android 7.0+, 64-bit ARM)

## Installation

1. [CADslicebuilder.apk](https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk) herunterladen (ca. 180 MB)
2. Installation aus unbekannten Quellen erlauben, APK öffnen

Hängt der Download im Browser oder kommt „Problem beim Parsen“, per Termux laden:

```bash
termux-setup-storage; curl -L --retry 5 -o ~/storage/downloads/CADslicebuilder.apk https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk
```

⚠️ Beta – vor dem Druck G-Code-Vorschau und Profil prüfen. Fehler bitte als [Issue](https://github.com/illldisposer/CADslicebuilder/issues) melden.

## Was die App kann

**Import & Bearbeiten**
- Import von STL, OBJ, STEP, 3MF und SVG
- Grundkörper mit frei einstellbaren Maßen, Bohrungen
- Objekte platzieren, mehrteilige Modelle zusammenfügen, Boolesche Vereinigung
- Verschieben, Skalieren, Zentrieren und Ablegen auf die Bauplatte – auch bei 3MF-Projekten aus Bambu Studio oder von MakerWorld
- Seriendruck: Objekte duplizieren (Anzahl wählbar), Druckplatte mit Kopien füllen, automatisch anordnen und ausrichten, mehrere Druckplatten
- 3D-Text
- Mehrfarb-Bemalung (Color Paint) mit Live-Vorschau, Farbzuordnung zu Filament-Slots
- Integrierter Farbmodell-Editor (Kromacut)
- Offline-Maker-Werkzeuge: Schrauben und Muttern, Halter, Organizer, Schilder, Lithophanien aus Fotos
- Grafische Werkzeugleiste oben

**Slicen**
- Natives Slicing auf dem Handy (OrcaSlicer / libslic3r)
- OrcaSlicer-Profile für Drucker, Prozess und Filament
- Bei der Ersteinrichtung wählst du deinen Drucker selbst aus, nichts ist vorausgewählt
- Alle Einstellungen frei wählbar (z. B. PETG), eigene Filament-Einstellungen bleiben gespeichert
- 3MF-Projektwerte werden als temporäre Projekteinstellungen übernommen, eigene Profile bleiben getrennt
- Stützen und Naht direkt auf das Modell malen, variable Schichthöhe
- Kalibrierdrucke (Pressure Advance, Retraktion) und Testmodelle
- G-Code-Vorschau

**Drucken**
- Direktversand an den Centauri Carbon 2 per WLAN (IP und Zugangscode im Druckerprofil, „LAN Only“ am Drucker)
- Centauri Carbon 2: Druck aus der App starten, Druckfenster mit Kamerabild, Fortschritt, Temperaturen, Pause und Abbrechen
- Centauri Carbon 2: Meldung aufs Handy bei Druckende, Pause oder Fehler, Zeitraffer-Video aus dem Kamerabild
- Centauri Carbon 2: Claude kann den Drucker auf Wunsch sehen, pausieren und abbrechen (Schalter im Druckfenster, jeder nutzt dafür einen eigenen kostenlosen Server, [Anleitung](claude-bruecke/LIESMICH.md))
- Centauri Carbon 2: Datei-Explorer für internen Speicher, USB-Stick und Handy
- Direktversand an **Bambu Lab** (z. B. P1S) im „LAN Only“-Modus: im Druckerprofil unter *Physical Printer* die IP als Host und den Zugriffscode als API-Key eintragen
- Upload an weitere Drucker (z. B. Kobra 3 V2, Qidi Q2)

**Sonstiges**
- Letzte Projekte werden automatisch gesichert (Projekt → Letzte Projekte), beim Start wird das letzte Projekt angeboten
- Oberfläche in Deutsch, Englisch, Russisch und Türkisch (Cadi nur Deutsch, Farbmodell-Editor nur Deutsch und Englisch)
- Neue Versionen meldet die App beim Start und lädt sie auf Wunsch direkt von GitHub

## Extra: Cadi, die KI in der App

Cadi ist nach der Installation **ausgeschaltet**. Einschalten: App → Benutzeroberfläche → **Cadi (KI)**.

**„Hey Cadi, mach das Teil 10 mm höher und bohr in die Mitte ein 5-mm-Loch.“**

Cadi ist eine KI, die direkt auf dem Handy läuft – per Text oder Sprache, auf Wunsch komplett freihändig wie ein Telefonat.

- **Modell ändern:** Größe (mm, %, Schichten, je Achse), Drehen, Verschieben, Spiegeln, Löcher mit Randabstand, Tiefe und Seite, Lochreihen, Abschneiden, Aussparungen, Strecken
- **Farben:** einzelne Schichten („letzte Schicht rot“) oder eine Seite („färbe nur diese Seite“) – nutzt die geladenen Filamentplätze
- **Modell erkennen:** misst Form, Öffnungen und Überhänge; mit Gemini erkennt sie das Teil auch am Bild
- **Eigene Modelle:** baut Teile nach Beschreibung aus mehreren Formen und zeigt vorher ein Bild
- **Blender:** baut über die Blender-App runde Kanten, Text und freie Formen ([Add-on](https://raw.githubusercontent.com/illldisposer/CADslicebuilder/native/blender/cadi_blender.py) in Blender installieren, Zugangscode in Cadi → Einstellungen eintragen)
- **Recherche:** sucht fehlende Maße und nennt die Quelle
- **Einstellungen:** „Düse auf 245 Grad“, „erste Schicht 5 Grad heißer“, „Brim aus“, „Füllung 20 %“ – mit Vorschau alt → neu und Warnung, wenn der Wert nicht zum Filament passt (Grenzen: 350 °C Düse, 110 °C Bett)
- **Menüs öffnen:** „Öffne die Druckereinstellungen“, „Zeig mir die Filament-Temperatur“
- **Druckfehler:** kennt Ursachen und passende Einstellungen für Fäden, Verzug, Elefantenfuß, Haftung, Brücken u. v. m.
- **Gespräch:** antwortet mit Stimme, versteht „ja“/„nein“, macht auch Smalltalk
- **„Hey Cadi“** startet sie, solange die App offen ist (extra einschalten)
- Jede Änderung erst nach Bestätigung, ein Tipp auf Rückgängig nimmt sie zurück
- Offline: klare Befehle sofort; für freie Sätze einmalig ein Sprachmodell laden (empfohlen Qwen3 4B, ca. 2,5 GB). Am besten versteht Cadi mit Gemini (online, eigener Schlüssel)

Öffnen: Ist Cadi eingeschaltet, im Schritt **Anpassen** unter **Objekte** → **Cadi fragen**. Reiter **Modell**: GGUF-Modelle von Hugging Face laden oder eigene Datei wählen (llama.cpp), optional online mit Gemini. Für Sprache ohne Internet das deutsche Offline-Sprachpaket von Google installieren.

## Build

Der Workflow **Build Native APK** baut bei jedem Push auf den Zweig `native` die APK und veröffentlicht sie als Release `latest`. Die nativen Engine-Binärdateien (libslic3r, OCCT …) werden aus dem Upstream-Release OrkanSlicer v0.8.409 übernommen.

Lokaler Build (JDK 17, Android SDK 36, NDK 23.1.7779620, CMake):

```bash
./gradlew assembleDebug
```

Für den Build aus Quellcode werden die ARM64-Abhängigkeiten (Boost, oneTBB, OCCT, GMP, MPFR) unter `app/src/main/jniImports/` und `app/src/main/occt/` benötigt. Prüfen mit `python scripts/check-native-prebuilts.py arm64-v8a`.

Änderungen: [CHANGELOG.md](CHANGELOG.md)

## Credits und Lizenz

CADslicebuilder (Fork-Anpassungen) © 2026 Christian Krimmel. Basiert auf:

- [OrkanSlicer](https://github.com/Exa201/OrkanSlicer) by Exa201 – Basis dieses Forks
- [OrcaSlicer Mobile](https://github.com/CodeMasterCody3D/OrcaSlicer-Mobile) by CodeMasterCody3D – Android-Port von OrcaSlicer
- [Slice Beam](https://github.com/utkabobr/SliceBeam) by utkabobr – App-Grundlage, Rendering/JNI
- [OrcaSlicer](https://github.com/SoftFever/OrcaSlicer) by SoftFever, basierend auf [Bambu Studio](https://github.com/bambulab/BambuStudio) und [PrusaSlicer](https://github.com/prusa3d/PrusaSlicer) – Slicing-Engine und Profile
- [Kromacut](https://github.com/vycdev/Kromacut) by vycdev (Commit `d5d8c490`, AGPL-3.0-only) – Farbmodell-Editor; Integrations-Patches in [`third_party/kromacut-patches`](third_party/kromacut-patches/README.md)

Lizenz: [AGPL-3.0](LICENSE). Lizenzen der Komponenten verbleiben bei ihren Quellen.

⭐ Gefällt dir die App? Lass einen Stern da!
