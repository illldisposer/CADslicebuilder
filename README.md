# CADslicebuilder

<p align="center"><img src="docs/CADslicebuilder_Status.png" width="360" alt="CADslicebuilder"></p>

Android-App zum Bearbeiten, Slicen und Drucken von 3D-Modellen – komplett auf dem Handy, ohne PC. Slicing läuft direkt auf dem Gerät mit der nativen **OrcaSlicer-Engine**.

**Urheber von CADslicebuilder:** Christian Krimmel ([illldisposer](https://github.com/illldisposer))

Fork von [OrkanSlicer](https://github.com/Exa201/OrkanSlicer) 0.8.409 · App-ID `com.illldisposer.cadslicebuilder`

> Der App-Code liegt auf dem Zweig [`native`](https://github.com/illldisposer/CADslicebuilder/tree/native). `main` enthält nur die alte Web-Version.

**Version:** 1.1.0-beta

**Download:** [CADslicebuilder.apk](https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk) (Android 6.0+, 64-bit ARM)

## Installation

1. [CADslicebuilder.apk](https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk) herunterladen (ca. 249 MB)
2. Installation aus unbekannten Quellen erlauben, APK öffnen

Hängt der Download im Browser oder kommt „Problem beim Parsen“, per Termux laden:

```bash
termux-setup-storage; curl -L --retry 5 -o ~/storage/downloads/CADslicebuilder.apk https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk
```

⚠️ Beta – vor dem Druck G-Code-Vorschau und Profil prüfen. Fehler bitte als [Issue](https://github.com/illldisposer/CADslicebuilder/issues) melden.

## Was die App kann

**Import & Bearbeiten**
- Import von STL, OBJ, STEP und 3MF
- Grundkörper mit frei einstellbaren Maßen, Bohrungen
- Objekte platzieren, mehrteilige Modelle zusammenfügen, Boolesche Vereinigung
- 3D-Text
- Mehrfarb-Bemalung (Color Paint) mit Live-Vorschau, Farbzuordnung zu Filament-Slots
- Integrierter Farbmodell-Editor (Kromacut)
- Offline-Maker-Werkzeuge, grafische Werkzeugleiste oben

**Slicen**
- Natives Slicing auf dem Handy (OrcaSlicer / libslic3r)
- OrcaSlicer-Profile für Drucker, Prozess und Filament
- Elegoo **Centauri Carbon 2** als Standardprofil bei der Ersteinrichtung
- Alle Einstellungen frei wählbar (z. B. PETG), eigene Filament-Einstellungen bleiben gespeichert
- 3MF-Projektwerte werden als temporäre Projekteinstellungen übernommen, eigene Profile bleiben getrennt
- G-Code-Vorschau

**Drucken**
- Direktversand an den Centauri Carbon 2 per WLAN (IP und Zugangscode im Druckerprofil, „LAN Only“ am Drucker)
- Direktversand an **Bambu Lab** (z. B. P1S) im „LAN Only“-Modus: im Druckerprofil unter *Physical Printer* die IP als Host und den Zugriffscode als API-Key eintragen
- Upload an weitere Drucker (z. B. Kobra 3 V2, Qidi Q2)

**Sonstiges**
- Deutsche Oberfläche
- Automatische Update-Prüfung auf OrkanSlicer-Releases abgeschaltet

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
