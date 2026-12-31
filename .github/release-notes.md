## CADslicebuilder – 3D-Druck komplett auf dem Handy

Modelle bearbeiten, mit der nativen **OrcaSlicer-Engine** direkt auf dem Gerät slicen und an den Drucker senden – ohne PC.

**Funktionen**
- Import: STL, OBJ, STEP, 3MF
- Grundkörper mit Maßen, Bohrungen, 3D-Text, Boolesche Vereinigung
- Mehrfarb-Bemalung mit Live-Vorschau
- Natives Slicing mit OrcaSlicer-Profilen, G-Code-Vorschau
- Druckerprofil bei der Ersteinrichtung frei wählbar, Direktversand per WLAN an den Elegoo Centauri Carbon 2
- Direktversand an Bambu Lab (z. B. P1S) im „LAN Only“-Modus
- Alle Filament-Einstellungen frei wählbar und dauerhaft gespeichert, Filamente aus dem Centauri Carbon 2 übernehmen
- Alle Einstellungen als Textdatei sichern und wieder einlesen
- Oberfläche in Deutsch, Englisch, Russisch und Türkisch
- Druckfenster für den Centauri Carbon 2: Druckstart, Livebild, Temperaturen, Pause
- Datei-Explorer für Drucker (Centauri Carbon 2) und Handy
- Meldung aufs Handy, wenn eine neue Version da ist (abschaltbar)
- Extra: **Cadi**, die KI in der App (standardmäßig aus, einschalten unter App → Benutzeroberfläche): ändert Modelle nach Beschreibung, färbt Schichten und Seiten, erkennt das Teil, baut eigene Modelle (auf Wunsch mit der Blender-App, [Add-on](https://raw.githubusercontent.com/illldisposer/CADslicebuilder/native/blender/cadi_blender.py)), recherchiert Maße

**Installation**

> Einmalig: Wer eine Version vor 1.6.1 hat, muss sie vorher deinstallieren (Projekte vorher sichern). Danach sind neue Versionen normale Updates.

1. `CADslicebuilder.apk` unten herunterladen (Android 6.0+, 64-bit ARM, ca. 180 MB)
2. Installation aus unbekannten Quellen erlauben
3. APK öffnen und installieren

Bricht der Download im Browser ab oder kommt „Problem beim Parsen“, per Termux laden:
```
termux-setup-storage; curl -L --retry 5 -o ~/storage/downloads/CADslicebuilder.apk https://github.com/illldisposer/CADslicebuilder/releases/download/latest/CADslicebuilder.apk
```

⚠️ Beta – vor dem Druck G-Code-Vorschau und Profil prüfen. Fehler bitte als [Issue](https://github.com/illldisposer/CADslicebuilder/issues) melden.

⭐ Gefällt dir die App? Lass einen Stern da!
