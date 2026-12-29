# ProxDeck für Android

Lokaler Android-Client für Proxmox VE. Testversion 0.1.0, Android 10 oder neuer. Keine Cloud, kein zusätzlicher Dienst auf dem Cluster und keine SSH-Zugangsdaten. Die App verbindet sich direkt per HTTPS und WebSocket mit dem ausgewählten Host. Mehrere Profile sind möglich, jeweils eines ist aktiv.

## Erste Anmeldung

1. Im LAN oder über ein eigenes VPN die Erreichbarkeit des Hosts prüfen. Der Standardport ist 8006. Bei abweichendem Port beispielsweise `pve.example.net:8443` verwenden.
2. Beim Proxmox-Standardzertifikat die öffentliche Cluster-CA aus `/etc/pve/pve-root-ca.pem` über einen vertrauenswürdigen Weg beziehen und den SHA-256-Fingerabdruck unabhängig vergleichen. Nur das öffentliche Zertifikat als CA unter Android installieren. Niemals einen privaten Schlüssel übertragen. Eine Android-Benutzer-CA kann auch für andere Apps gelten. Alternativ ein bereits vertrauenswürdiges Serverzertifikat nutzen.
3. Den im Zertifikat eingetragenen DNS-Namen verwenden. Die App akzeptiert keine ungültigen Zertifikate. Sie vertraut den System- und Benutzer-CAs von Android.
4. Zum ersten Test ein Konto mit Leserechten verwenden, etwa `monitor@pve`. Benutzername einschließlich Realm, Passwort und bei aktivierter Zwei-Faktor-Anmeldung den aktuellen TOTP-Code eingeben. Die Serverrechte gelten auch in der App. Angezeigte Aktionen können wegen fehlender Rechte abgelehnt werden.
5. Unter **Mehr** bei Bedarf die App-Sperre aktivieren. Entsperren ist per Biometrie oder Gerätesperre möglich. Beim Abmelden werden aktive Terminals geschlossen. Lokale Einstellungen und Profile liegen verschlüsselt in DataStore, der AES-Schlüssel im Android Keystore. Passwort und TOTP werden nicht gespeichert. Die integrierte Webansicht verwendet ein Sitzungscookie.

## Bedienung

- **Übersicht** zeigt Cluster, Nodes, Favoriten, Backup-Zeitpläne und Trends der letzten 60 Abrufe. Gäste-I/O schätzt den Netzwerkverkehr aus den Zählerdifferenzen aller sichtbaren Gäste. Neustarts und Migrationen können den Wert verfälschen.
- **Inventar** durchsucht Ressourcen. Zum Anlegen eines Gastes den Ziel-Node öffnen. Storage-Namen, IDs, ISO-Pfade und Netzwerkkonfiguration an die eigene Umgebung anpassen. Beispielwerte sind keine automatische Erkennung. Die Hardwaremasken verwenden teilweise das Proxmox-Format. Backups unter dem jeweiligen Storage lassen sich als neuer Gast wiederherstellen.
- **Shell** startet die Proxmox-Node-Shell, LXC-Konsole oder serielle VM-Konsole. Letztere benötigt einen seriellen Port und eine Gastkonfiguration mit serieller Ausgabe. Für grafische VMs unter Inventar die VM und noVNC wählen. Für Node-Shells kann Proxmox zusätzliche Berechtigungen oder ein PAM-Konto verlangen.
- **Terminal** unterstützt mehrere Tabs, Zoom, Sondertasten und einrastende Modifikatoren für die nächste Eingabe. Über die drei Punkte Auswahl, Zwischenablage, Farben und Bausteine öffnen. Der Plusknopf öffnet die Zielauswahl. Die App hält Sitzungen während der Navigation im Speicher. Android kann den Prozess trotzdem beenden. Nach einem Verbindungsabbruch öffnet „Neu verbinden“ eine neue Sitzung. Für dauerhafte Arbeiten z. B. tmux auf dem Ziel verwenden.
- **Tasks** zeigt die letzten Cluster-Aufträge und bis zu 1.000 Protokollzeilen pro Task. Eine positive API-Antwort bedeutet bei asynchronen Aktionen nur die Annahme. Den Abschluss im Taskprotokoll prüfen.
- **Web-UI** öffnet die Desktopoberfläche des angemeldeten Hosts mit `?mobile=0`. Die Ansicht erlaubt Zoom, Dateiauswahl, direkte Downloads und vom Nutzer geöffnete Zusatzfenster. Fremde Hosts, Browser-Erweiterungen, externe SPICE-Clients und Blob-Downloads sind nicht abgedeckt. Bei externer Dateiauswahl kann die App-Sperre die Webansicht neu aufbauen.

## Build und Tests

JDK 21, Android SDK Platform 36 und Build Tools 35.0.0 installieren. ANDROID_HOME setzen oder sdk.dir in local.properties angeben. Im Projektordner ausführen.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Debug-Ausgabe unter `app/build/outputs/apk/debug/app-debug.apk`. Die Release-Ausgabe ist zunächst unsigniert. Über Android Studio oder apksigner mit eigenem Schlüssel signieren. Die bereitgestellte APK ist lokal signiert. Für Updates wird derselbe Schlüssel benötigt. Im ursprünglichen Arbeitsbereich liegen Schlüssel und Passwort in `.signing/` außerhalb der Versionsverwaltung und des Quellarchivs. Beide Dateien sicher und getrennt vom Quellcode aufbewahren. Ein Wechsel des Schlüssels erfordert eine Deinstallation und löscht lokale Einstellungen.

## Prüfumfang und offene Abnahme

Automatisierte JVM-Tests verwenden simulierte Antworten und prüfen keine produktiven Systeme. Die folgende Matrix ist die Checkliste für eine Testinstallation mit VE 8 und 9. Sämtliche Gerätetests und Live-Vergleiche sind offen. Keine Garantie vollständiger Funktionsparität.

| Bereich | App | Prüfung im Testcluster |
|---|---|---|
| Anmeldung | PAM, PVE, TOTP, Zertifikatsprüfung | Gültige und falsche CA, abgelaufenes Ticket, erneute Anmeldung, Profilwechsel |
| Cluster | Quorum, Ressourcen, HA und Replikationsdaten | Einzelnode, Cluster, Ausfall, eingeschränkte Rollen |
| Nodes | Status, Logs, Update-Suche, Dienste, Stromsteuerung | Berechtigungen und Fehlermeldungen, nur entbehrliche Testnodes ändern |
| QEMU und LXC | Anlegen, Steuerung, Klon, Migration, Hardware, Templates | Neue Testgäste mit lokalen und geteilten Disks, laufende und gestoppte Gäste |
| Storage | Inhalte, ISO-Upload, URL-Import | Große Datei, Abbruch, Speicher voll, Storage ohne ISO-Unterstützung |
| Sicherung | Zeitpläne, Backup, Restore, Snapshots | Testdaten zurücklesen, Rollback und Löschen nur an Testgästen |
| Terminal | ConnectBot Terminal über termproxy | nano, vim, htop, tmux, UTF-8, Strg+C, Rotation, mehrere Tabs, Netzwechsel |
| Grafik | Proxmox noVNC in Android WebView | Tastatur, Maus, Zoom und Strg+Alt+Entf über noVNC-Menü |
| Weboberfläche | Originalansicht für Ceph, SDN, ACL, HA-Konfiguration, Firewall und weitere Spezialfunktionen | Jede benötigte Maske gegen Desktopbrowser vergleichen, insbesondere Dialoge, Popups und Dateitransfers |

## Komponenten

Kotlin, AndroidX Compose Material 3, DataStore, OkHttp und [ConnectBot Terminal](https://github.com/connectbot/termlib). Die Weboberfläche und noVNC werden vom eigenen Proxmox-Host geladen. Für die verwendeten Schnittstellen siehe [Proxmox API Viewer](https://pve.proxmox.com/pve-docs/api-viewer/) und [Proxmox xterm.js](https://github.com/proxmox/pve-xtermjs/blob/master/xterm.js/src/main.js).
