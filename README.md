# ProxDeck für Android

Verwalte **Proxmox VE** vom Smartphone aus. Prüfe den Clusterzustand, ändere die Hardware von VMs und Containern oder öffne eine Shell. Für **Proxmox Backup Server** gibt es einen eigenen Zugang.

**[APK herunterladen](https://github.com/nobodypb/ProxDeck/releases/latest)** · [Erste Schritte](docs/ERSTE-SCHRITTE.md) · [App aktualisieren](docs/ERSTE-SCHRITTE.md#proxdeck-aktualisieren) · [Alle Funktionen](docs/FUNKTIONEN.md)

| Cluster im Blick | Hardware ändern | Backups und Snapshots |
|:---:|:---:|:---:|
| <img src="docs/images/overview.png" width="255" alt="Übersicht mit Quorum, Offline-Knoten, Favoriten und CPU-Verlauf"> | <img src="docs/images/hardware.png" width="255" alt="VM mit aktivem und vorgemerktem Arbeitsspeicher sowie CPU-Auswahl"> | <img src="docs/images/backup.png" width="255" alt="Sicherung einer VM mit Speicherwahl und Snapshot-Aktionen"> |

*ProxDeck 1.8.0 im Android-Emulator mit Beispieldaten.*

## Schnellstart

Ab **Android 10**. Auf den meisten Smartphones passt die APK mit `arm64-v8a` im Namen. Verbinde dich im LAN oder per VPN und vergleiche vor der ersten Anmeldung den SHA-256-Fingerabdruck mit dem Zertifikat auf dem Server. Eine CA-Installation in Android ist dafür nicht nötig.

## Dokumentation

- [Installation und Anmeldung](docs/ERSTE-SCHRITTE.md) · APK auswählen, Zertifikat prüfen, TOTP verwenden
- [Funktionen und weitere Bilder](docs/FUNKTIONEN.md) · Gäste, Shell, Sicherungen und Clusterverwaltung
- [Warnungen verwalten](docs/FUNKTIONEN.md#meldungen-gezielt-ausblenden) · Schwellen ändern und einzelne Meldungen ignorieren
- [Handbuch](docs/HANDBUCH.md) · Bedienung, Voraussetzungen und Änderungen je Version
- [Fehler melden](docs/ERSTE-SCHRITTE.md#fehler-melden) · Diagnoseprotokoll sicher teilen
- [Selbst bauen und Releases prüfen](docs/RELEASE.md) · Tests, Signatur und GitHub Actions

ProxDeck ist ein unabhängiges Projekt. Die App verbindet sich direkt mit deinem Server. Für Spezialfunktionen öffnet sie die originale Proxmox-Weboberfläche.
