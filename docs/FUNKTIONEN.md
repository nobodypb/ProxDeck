# ProxDeck im Alltag

[← Zur Übersicht](../README.md) · [Handbuch](HANDBUCH.md)

## Was kann ich direkt erledigen?

| Bereich | Beispiele |
|---|---|
| Übersicht und Inventar | Favoriten anheften, Ressourcen suchen, Verläufe ansehen, freien Platz pro Gast und Dateisystem prüfen |
| VMs und Container | Erstellen, klonen, starten, migrieren, CPU und RAM ändern, vorgemerkte Werte vergleichen |
| Cluster und Knoten | Quorum, HA und Replikation prüfen, Wartung simulieren, Dienste und SMART-Daten ansehen |
| Shell und Konsole | Knoten-Shell, LXC- und serielle VM-Konsole in mehreren Tabs, grafische Konsole per noVNC |
| Sicherungen | Backups erstellen und wiederherstellen, Snapshots verwalten, Aufträge im Taskprotokoll verfolgen |
| Backup Server | Datastores durchsuchen, Löschschutz ändern, Verifizierung starten, Jobs und Prune-Vorschau prüfen |

## Meldungen gezielt ausblenden

**Neu in 1.9.1** · Im **Systemzustand** bei einem bekannten Befund **Meldung ignorieren** wählen und bestätigen. Wenn etwa `/data` auf VM 103 erwartungsgemäß zu 87 % belegt ist, bleibt diese Warnung auch bei 90 % ausgeblendet. Ab der kritischen Schwelle von standardmäßig 95 % meldet sich ProxDeck wieder. Andere Dateisysteme und Gäste bleiben sichtbar.

Unter **Systemzustand → Ignorierte Meldungen → Wieder aktivieren** machst du das rückgängig. Die Regeln gelten im jeweiligen Profil auch für Widget und Hintergrundprüfung. Für einzelne Systeme kannst du die [Warnschwellen anpassen](HANDBUCH.md#änderungen-in-111). Für Benachrichtigungen im Hintergrund benötigst du einen separaten Lesetoken. Android kann die regelmäßige Prüfung verzögern.

## Im Terminal arbeiten

Es sind keine separaten SSH-Zugangsdaten nötig. Tippe **Ctrl** einmal an und dann **C**, um einen Befehl zu unterbrechen. Halte einen Modifikator gedrückt, um ihn festzustellen. Mit dem Pfeil oben oder **⋮ → Sitzung minimieren** kommst du zur Liste zurück. Für lange Arbeiten empfiehlt sich `tmux`, da Android den Prozess beenden kann.

```text
 ESC    /   |   -    HOME    ↑    END    BLDO   FN
 TAB    CTRL  ALT     ←      ↓     →     BLDU   ⌨
```

[Schrift und Zusatztastatur](HANDBUCH.md#zusatztastatur) · [Hintergrundprüfung einrichten](HANDBUCH.md#hintergrundprüfung-einrichten)

## Cluster und Wartung

| Quorum und Knoten | CPU im Zeitverlauf | Knotenausfall simulieren |
|:---:|:---:|:---:|
| <img src="images/cluster.png" width="255" alt="Cluster mit Quorum, Corosync und Quorum-Gerät"> | <img src="images/chart.png" width="255" alt="Vergrößerter CPU-Verlauf einer Stunde mit Mittelwert und Spitze"> | <img src="images/maintenance.png" width="255" alt="Wartungssimulation mit Warnung vor unzureichendem RAM"> |

*ProxDeck 1.8.0 im Android-Emulator mit Beispieldaten.*

Die Simulation unter **Ausfall simulieren** schätzt, ob der Arbeitsspeicher der verbleibenden Knoten für die laufenden Gäste reicht. Die tatsächliche Platzierung hängt unter anderem von HA-Regeln und lokalem Storage ab.

## Voraussetzungen und Grenzen

- Für die Dateisystembelegung einer VM muss der QEMU-Gastagent Daten liefern. LXC zeigt das Root-Dateisystem. Fehlende Messwerte sind kein Nachweis für freien Speicher.
- Die serielle VM-Konsole benötigt einen seriellen Port und eine passende Gastkonfiguration. Konsolenzugriff hängt von den Proxmox-Rechten ab.
- Die integrierte **Web-UI** öffnet die Originaloberfläche für Spezialfunktionen. Externe Hosts und Blob-Downloads sind eingeschränkt. Vollständige Desktop-Parität ist nicht verifiziert.
- Die Ausfallsimulation ist eine Schätzung. Vor Wartungsarbeiten Quorum, HA-Regeln, Storage und Reserven separat prüfen. PBS unterstützt bisher keine Wiederherstellung oder Jobkonfiguration in der App.
