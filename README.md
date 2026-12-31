# ProxDeck für Android

**Deinen Proxmox-Cluster vom Handy aus verwalten.** Prüfe, welcher Knoten ausgefallen ist, öffne die Konsole einer VM oder erstelle vor einem Update einen Snapshot. ProxDeck verbindet sich direkt per HTTPS und WebSocket mit Proxmox VE. Für Proxmox Backup Server gibt es einen eigenen Zugang.

[APK & Releases](https://github.com/nobodypb/ProxDeck/releases/latest) · [Handbuch](docs/HANDBUCH.md) · [Build & Signatur](docs/RELEASE.md) · [Fehler melden](#fehler-melden)

**Android 10+** · **Kotlin und Jetpack Compose** · **Unabhängiges Projekt** · Kein zusätzlicher Dienst auf dem Cluster erforderlich

| Cluster im Blick | Hardware ändern | Backups und Snapshots |
|:---:|:---:|:---:|
| <img src="docs/images/overview.png" width="255" alt="Übersicht mit Quorum, Offline-Knoten, Favoriten und CPU-Verlauf"> | <img src="docs/images/hardware.png" width="255" alt="VM mit aktivem und vorgemerktem Arbeitsspeicher sowie CPU-Auswahl"> | <img src="docs/images/backup.png" width="255" alt="Sicherung einer VM mit Speicherwahl und Snapshot-Aktionen"> |

<details>
<summary>Weitere Ansichten aus der Clusterverwaltung</summary>

| Quorum und Knoten | CPU im Zeitverlauf | Knotenausfall simulieren |
|:---:|:---:|:---:|
| <img src="docs/images/cluster.png" width="255" alt="Cluster mit Quorum, Corosync und Quorum-Gerät"> | <img src="docs/images/chart.png" width="255" alt="Vergrößerter CPU-Verlauf einer Stunde mit Mittelwert und Spitze"> | <img src="docs/images/maintenance.png" width="255" alt="Wartungssimulation mit Warnung vor unzureichendem RAM"> |

</details>

*Aufnahmen aus ProxDeck 1.8.0 im Android-Emulator mit Beispieldaten.*

## In wenigen Minuten verbinden

1. **APK auswählen.** Für die meisten aktuellen Smartphones passt `arm64-v8a.apk`. Bei unbekannter Architektur die größere `universal.apk` auswählen. Prüfsummen stehen im jeweiligen Release. Für ein Update die neue APK über die vorhandene App installieren.
2. **Server erreichen.** Im LAN oder über ein eigenes VPN den Hostnamen aus dem Zertifikat eingeben, etwa `pve.example.net:8006`. Für Backup Server ist der Standardport `8007`.
3. **Zertifikat bestätigen.** Den vollständigen SHA-256-Fingerabdruck mit dem Wert an einer vertrauenswürdigen Serverkonsole vergleichen. Erst bei Übereinstimmung **Geprüft und verbinden** wählen. Das funktioniert auch mit der Proxmox-Standard-CA ohne Installation in Android.
4. **Anmelden.** Mit `Benutzer@Realm`, Passwort und gegebenenfalls TOTP beginnen. Ein Konto mit Leserechten reicht zum Erkunden. Für Web-UI und noVNC ist eine Passwortsitzung erforderlich.

Den Fingerabdruck direkt auf dem VE-Knoten prüfen, wenn die App diesen ohne vorgeschalteten Proxy erreicht.

```sh
openssl s_client -connect 127.0.0.1:8006 -servername "$(hostname -f)" </dev/null 2>/dev/null |
  openssl x509 -noout -fingerprint -sha256
```

Bei einem Reverse Proxy zählt das dort ausgelieferte Zertifikat. Nach einer Erneuerung sperrt ProxDeck die Anmeldung, bis du das neue Zertifikat unabhängig geprüft und den alten Eintrag entfernt hast. [Details zu TLS und WebView](docs/HANDBUCH.md#serververtrauen)

## Was kann ich direkt erledigen?

| Bereich | Beispiele |
|---|---|
| Übersicht und Inventar | Favoriten anheften, Ressourcen suchen, Verläufe ansehen, freien Platz pro Gast und Dateisystem prüfen |
| VMs und Container | Erstellen, klonen, starten, migrieren, CPU und RAM ändern, vorgemerkte Werte vergleichen |
| Cluster und Knoten | Quorum, HA und Replikation prüfen, Wartung simulieren, Dienste und SMART-Daten ansehen |
| Shell und Konsole | Knoten-Shell, LXC- und serielle VM-Konsole in mehreren Tabs, grafische Konsole per noVNC |
| Sicherungen | Backups erstellen und wiederherstellen, Snapshots verwalten, Aufträge im Taskprotokoll verfolgen |
| Backup Server | Datastores durchsuchen, Löschschutz ändern, Verifizierung starten, Jobs und Prune-Vorschau prüfen |

### Meldungen gezielt ausblenden

**Neu in 1.9.1** · Im **Systemzustand** bei einem bekannten Befund **Meldung ignorieren** wählen und bestätigen. Wenn etwa `/data` auf VM 103 erwartungsgemäß zu 87 % belegt ist, bleibt diese Warnung auch bei 90 % ausgeblendet. Ab der kritischen Schwelle von standardmäßig 95 % meldet sich ProxDeck wieder. Andere Dateisysteme und Gäste bleiben sichtbar.

Unter **Systemzustand → Ignorierte Meldungen → Wieder aktivieren** machst du das rückgängig. Die Regeln gelten im jeweiligen Profil auch für Widget und Hintergrundprüfung. Für einzelne Systeme kannst du die [Warnschwellen anpassen](docs/HANDBUCH.md#änderungen-in-111). Für Benachrichtigungen im Hintergrund benötigst du einen separaten Lesetoken. Android kann die regelmäßige Prüfung verzögern.

### Im Terminal arbeiten

Es sind keine separaten SSH-Zugangsdaten nötig. Tippe **Ctrl** einmal an und dann **C**, um einen Befehl zu unterbrechen. Halte einen Modifikator gedrückt, um ihn festzustellen. Mit dem Pfeil oben oder **⋮ → Sitzung minimieren** kommst du zur Liste zurück. Für lange Arbeiten empfiehlt sich `tmux`, da Android den Prozess beenden kann.

```text
 ESC    /   |   -    HOME    ↑    END    BLDO   FN
 TAB    CTRL  ALT     ←      ↓     →     BLDU   ⌨
```

[Schrift und Zusatztastatur](docs/HANDBUCH.md#zusatztastatur) · [Hintergrundprüfung einrichten](docs/HANDBUCH.md#hintergrundprüfung-einrichten)

## Voraussetzungen und Grenzen

- Für die Dateisystembelegung einer VM muss der QEMU-Gastagent Daten liefern. LXC zeigt das Root-Dateisystem. Fehlende Messwerte sind kein Nachweis für freien Speicher.
- Die serielle VM-Konsole benötigt einen seriellen Port und eine passende Gastkonfiguration. Konsolenzugriff hängt von den Proxmox-Rechten ab.
- Die integrierte **Web-UI** öffnet die Originaloberfläche für Spezialfunktionen. Externe Hosts und Blob-Downloads sind eingeschränkt. Vollständige Desktop-Parität ist nicht verifiziert.
- Die Ausfallsimulation ist eine Schätzung. Vor Wartungsarbeiten Quorum, HA-Regeln, Storage und Reserven separat prüfen. PBS unterstützt bisher keine Wiederherstellung oder Jobkonfiguration in der App.

## Selbst bauen

JDK 21, Android SDK Platform 36 und Build Tools 35.0.0 installieren. `ANDROID_HOME` setzen oder `sdk.dir` in `local.properties` angeben.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Die Debug-APKs liegen unter `app/build/outputs/apk/debug/` und lassen sich parallel zur Release-App installieren. [Gerätetests und Testumfang](docs/HANDBUCH.md#build-und-tests) · [GitHub Actions und Releases](docs/RELEASE.md)

## Fehler melden

Bitte App-Version, Android-Version, Serverversion und die Schritte zum Nachstellen angeben. Bei Verbindungsfehlern das [Diagnoseprotokoll](docs/HANDBUCH.md#verbindungsfehler-melden) vor dem Teilen selbst prüfen. Zugangsdaten, Tickets, interne Adressen und private Systemnamen gehören in kein öffentliches Issue.
