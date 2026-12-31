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

## Wenn die Verbindung abbricht

Prüfe zuerst, ob du den Server im selben Netz oder über dein VPN erreichst. Bei einem abgebrochenen Schreibvorgang zuerst den Taskstatus prüfen, damit du den Auftrag nicht zweimal startest.

## Fehler melden

Bitte App-Version, Android-Version, Serverversion und die Schritte zum Nachstellen angeben. Bei Verbindungsfehlern das [Diagnoseprotokoll](HANDBUCH.md#verbindungsfehler-melden) vor dem Teilen selbst prüfen. Zugangsdaten, Tickets, interne Adressen und private Systemnamen gehören in kein öffentliches Issue.

[Fehler auf GitHub melden](https://github.com/nobodypb/ProxDeck/issues/new)
