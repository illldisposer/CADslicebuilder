# Eigener Server für die Verbindung zu Claude

Damit Claude deinen Centauri Carbon 2 sehen, pausieren und abbrechen kann, braucht die App einen kleinen Server. Jeder nutzt seinen eigenen. Das kostenlose Vercel-Konto (Hobby) reicht dafür.

1. In CADslicebuilder im Druckfenster „Claude darf den Drucker sehen“ einschalten und „Kennung kopieren“ antippen.
2. [Server bei Vercel anlegen](https://vercel.com/new/clone?repository-url=https%3A%2F%2Fgithub.com%2Fillldisposer%2FCADslicebuilder%2Ftree%2Fnative%2Fclaude-bruecke&project-name=claude-bruecke&repository-name=claude-bruecke&env=BRUECKE_KENNUNG&envDescription=Kennung%20aus%20der%20App). Im Feld `BRUECKE_KENNUNG` die Kennung einfügen.
3. Im Vercel-Projekt unter *Settings → Deployment Protection* die *Vercel Authentication* so einstellen, dass die normale Projektadresse (Production Domain) ohne Anmeldung erreichbar ist. Sonst kommen App und Claude nicht durch.
4. Die Projektadresse, zum Beispiel `https://claude-bruecke-xyz.vercel.app`, in der App unter „Adresse deines Servers“ eintragen.
5. In der App „Adresse für Claude kopieren“ antippen und in Claude unter *Anpassen → Konnektoren* als eigenen Konnektor hinzufügen.

Die Kennung ist nicht geheim, sie ist nur der Fingerabdruck (SHA-256) des Schlüssels. Die Adresse für Claude enthält den Schlüssel selbst: nicht weitergeben. Nach „Neuer Schlüssel“ in der App muss die neue Kennung bei Vercel eingetragen, neu bereitgestellt und die neue Adresse in Claude eingetragen werden.

Ohne passende Kennung lehnt der Server alles ab. Starten und Fortsetzen von Drucken ist nicht möglich. Der Server merkt sich nur den letzten Stand im Vercel-Zwischenspeicher, längstens sieben Tage.
