# Text und Bild zum Update

`info.json` gehört zu genau einer Version und muss bei jeder neuen Version neu geschrieben werden, sonst bricht der Bau ab.

- `version`: gleich wie `versionName` in `app/build.gradle`
- `title` und `text`: worum es im Update geht, je Sprache (de, en, ru, tr)
- `bild`: leer lassen oder Dateiname eines JPG/PNG in diesem Ordner, z. B. ein Ostergruß. Die App zeigt es über dem Text.
