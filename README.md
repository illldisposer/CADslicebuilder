# CADslicebuilder (STL Workshop)

Android-App (React + Three.js, verpackt mit Capacitor) zum Laden, Bearbeiten, Slicen und Drucken von STL-Dateien direkt vom Handy.

App-ID: `com.stlworkshop.app` · App-Name: **STL Workshop**

## Was die App kann

| Funktion | Beschreibung |
|---|---|
| **STL Import** | STL-Datei vom Gerät öffnen, wird als 3D-Modell angezeigt |
| **3D-Ansicht** | Drehen, Zoomen, Verschieben (OrbitControls), Raster als Druckbett-Referenz |
| **Cut** | Schneidet per CSG (`three-bvh-csg`) eine 2 × 0,1 × 2-Scheibe auf Höhe Y = 0 aus dem Modell |
| **STL Export** | Aktuelles (ggf. geschnittenes) Modell als `model.stl` speichern |
| **Code Export** | Exportiert `model.code.txt` (aktuell nur Platzhalter-Gerüst, keine Geometriedaten) |
| **Slice & Print** | Schickt das Modell mit Schichthöhe + Infill an einen externen Slicer-Server (`POST /slice`), empfängt G-Code |
| **G-Code Vorschau** | Zeigt die ersten 500 Zeichen des G-Codes im Seitenpanel |
| **Netzwerkdruck** | G-Code bzw. STL per OctoPrint-kompatibler API (`/api/files/local`, Header `X-Api-Key`) an den Drucker senden |
| **G-Code Download** | Ohne Drucker-URL wird `model.gcode` lokal gespeichert |

## Einstellungen in der Toolbar

- **Slicer URL** – z. B. `http://192.168.1.100:3000`
- **Layer Height** – Standard `0.2`
- **Infill %** – Standard `20`
- **Printer URL** – z. B. `http://192.168.1.100:5000`
- **API Key** – Schlüssel der Drucker-API

## Slicer-Server

Im Ordner `server/` liegen `package.json` (Express, Multer, CORS) und `package-prusa.json` für einen Prusa-Slicer-Server. Die eigentlichen Server-Skripte (`server.js` / `server-prusa.js`) sind **noch nicht im Repository**.

Erwartete Schnittstelle: `POST /slice` mit Multipart-Feldern `stl`, `layerHeight`, `infill` → Antwort: G-Code als Text.

## Build

```bash
npm ci
npm run dev      # Entwicklung im Browser
npm run build    # Produktions-Build nach dist/
```

**APK:** Jeder Push auf `main` startet die GitHub Action `Build APK` (Node 20, JDK 17, Capacitor Android, `assembleDebug`). Die Debug-APK liegt danach unter *Actions → Artifacts → `stl-workshop-apk`*.

## Technik

React 18 · Vite 5 · three.js 0.160 · @react-three/fiber · @react-three/drei · three-bvh-csg · Capacitor 6 (Android)

## Bekannte Einschränkungen

- Cut-Position/-Größe fest vorgegeben, nicht einstellbar
- Code Export ohne echte Modelldaten
- Slicer-Server-Code fehlt im Repo
- Nur STL (kein 3MF/OBJ/STEP)
