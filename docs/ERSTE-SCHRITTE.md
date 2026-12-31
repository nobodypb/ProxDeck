# Installation und erste Anmeldung

[← Zur Übersicht](../README.md) · [Handbuch](HANDBUCH.md)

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

Bei einem Reverse Proxy zählt das dort ausgelieferte Zertifikat. Nach einer Erneuerung sperrt ProxDeck die Anmeldung, bis du das neue Zertifikat unabhängig geprüft und den alten Eintrag entfernt hast. [Details zu TLS und WebView](HANDBUCH.md#serververtrauen)

### Welche APK passt?

| Dateiende | Gerät |
|---|---|
| `arm64-v8a.apk` | Die meisten aktuellen Android-Smartphones und Tablets |
| `armeabi-v7a.apk` | Ältere ARM-Geräte mit 32-Bit-Android |
| `x86_64.apk` oder `x86.apk` | Android auf Intel- oder AMD-Systemen, etwa im Emulator |
| `universal.apk` | Alle unterstützten Architekturen in einer größeren Datei |

[Zum aktuellen Release](https://github.com/nobodypb/ProxDeck/releases/latest) · [Prüfsumme, Signatur und geteilte Downloads](RELEASE.md#download-prüfen)

## ProxDeck aktualisieren

Ab **1.10.0** prüft ProxDeck beim Öffnen, ob es auf GitHub eine neuere stabile Version gibt. Wenn du noch eine ältere Version verwendest, installiere einmal die [aktuelle APK](https://github.com/nobodypb/ProxDeck/releases/latest) über die vorhandene App.

1. Auf der Anmeldeseite **Updates** oder nach der VE-Anmeldung **Mehr → App-Updates** öffnen. **Jetzt prüfen** funktioniert auch ohne Proxmox-Verbindung. Über **Änderungen auf GitHub** gelangst du zu den Versionshinweisen.
2. **APK herunterladen** wählen. ProxDeck wählt die passende Prozessorarchitektur oder die Universal-APK. Über die Fortschrittsanzeige kannst du den Download verfolgen und bei Bedarf abbrechen.
3. Falls Android danach fragt, **Installation erlauben** antippen und die Freigabe für ProxDeck in **Unbekannte Apps installieren** erteilen. Zurück zu ProxDeck wechseln. Die Freigabe lässt sich nach dem Update in den Android-Einstellungen widerrufen.
4. Offene Arbeiten sichern. Beim Aktualisieren kann Android laufende Shell-Sitzungen beenden. **Installieren** wählen und den Android-Dialog bestätigen.

Die automatische Prüfung ist in der Release-App standardmäßig aktiviert. Sie läuft beim Wechsel in den Vordergrund frühestens 24 Stunden nach einer erfolgreichen Prüfung. Bei einem Fehler versucht es die App beim nächsten Öffnen nach mindestens 30 Minuten erneut. Mit **Automatisch prüfen** kannst du sie abschalten. Das **×** am Hinweis blendet nur die betreffende Version aus. Unter **App-Updates** bleibt sie erreichbar.

Für die Prüfung fragt die App über HTTPS die öffentliche GitHub-API für `nobodypb/ProxDeck` ab. GitHub erhält dabei deine IP-Adresse und die Client-Kennung. Proxmox-Zugangsdaten, Servernamen und Messwerte werden nicht übertragen. Ein Fehler bei GitHub hat keinen Einfluss auf deine Clusterverbindung.

Vor der Übergabe an Android prüft ProxDeck die Dateigröße, die SHA-256-Prüfsumme von GitHub, den Paketnamen, die Versionsnummer, einen höheren Android-Versionscode und die Übereinstimmung mit dem Signierzertifikat der installierten App. Bei einer Abweichung wird die Datei verworfen. Die App installiert keine Updates ohne Bestätigung.

## Wenn die Verbindung abbricht

Prüfe zuerst, ob du den Server im selben Netz oder über dein VPN erreichst. Bei einem abgebrochenen Schreibvorgang zuerst den Taskstatus prüfen, damit du den Auftrag nicht zweimal startest.

## Fehler melden

Bitte App-Version, Android-Version, Serverversion und die Schritte zum Nachstellen angeben. Bei Verbindungsfehlern das [Diagnoseprotokoll](HANDBUCH.md#verbindungsfehler-melden) vor dem Teilen selbst prüfen. Zugangsdaten, Tickets, interne Adressen und private Systemnamen gehören in kein öffentliches Issue.

[Fehler auf GitHub melden](https://github.com/nobodypb/ProxDeck/issues/new)
