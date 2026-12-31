# ProxDeck bauen und veröffentlichen

[Zur Übersicht](../README.md) · [Android-Gerätetests](HANDBUCH.md#build-und-tests) · [Workflow](../.github/workflows/android.yml)

## Selbst bauen

JDK 21, Android SDK Platform 36 und Build Tools 35.0.0 installieren. `ANDROID_HOME` setzen oder `sdk.dir` in `local.properties` angeben.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Die Debug-APKs liegen unter `app/build/outputs/apk/debug/` und lassen sich parallel zur Release-App installieren. [Gerätetests und Testumfang](HANDBUCH.md#build-und-tests)

## Lokale Prüfung

JDK 21 und Android SDK Command-line Tools einrichten. Die SDK-Lizenzen müssen akzeptiert sein. Vom Projektverzeichnis aus ausführen.

```bash
sdkmanager "platforms;android-36" "build-tools;35.0.0"
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest :app:assembleRelease
```

Die letzte Aufgabe erzeugt unsignierte Release-APKs. Für eine eigene installierbare Testversion `./gradlew :app:assembleDebug` verwenden. Die Test-APK wird im Workflow gebaut. Die Ausführung auf einem Gerät und Tests gegen Proxmox erfolgen separat.

## GitHub Actions einrichten

Der [Workflow](../.github/workflows/android.yml) prüft Pull Requests sowie Pushes auf `main` und `master`. Der Build benötigt keine Signierdaten. Nur Versionstags im Repository `nobodypb/ProxDeck` können die Signatur und Veröffentlichung starten. Der Tag muss auf einen Commit in der Historie des Standardbranches zeigen.

1. GitHub Actions erlauben. Änderungen an Workflows und Signierskript sowie das Erstellen von `v*`-Tags auf vertrauenswürdige Maintainer beschränken. Wer Workflow-Code ändern kann, könnte auf Repository-Secrets zugreifen.
2. Unter **Settings → Secrets and variables → Actions** zwei Repository-Secrets hinterlegen. `PROXDECK_KEYSTORE_BASE64` enthält die Base64-Darstellung des bisherigen PKCS#12-Keystores. `PROXDECK_KEYSTORE_PASSWORD` enthält das gemeinsame Passwort für Keystore und Schlüssel. Base64 allein bietet keinen Schutz. Schlüssel und Passwort niemals einchecken oder in Issues, Logs oder Artefakten ablegen.
3. Der Signierjob entpackt den Schlüssel temporär auf einem eigenen Runner. Er prüft Paketnamen, Version, APK-Signatur, Zertifikat und Ausrichtung. Nur der getrennte Veröffentlichungsjob erhält Schreibrechte für Releases.

Alternativ beide Werte direkt aus lokalen Dateien an die angemeldete GitHub CLI übergeben, ohne sie im Terminal auszugeben. Dafür sind die Originaldateien und Berechtigungen für Actions-Secrets erforderlich.

```bash
base64 -w0 .signing/release.p12 | gh secret set PROXDECK_KEYSTORE_BASE64 -R nobodypb/ProxDeck
gh secret set PROXDECK_KEYSTORE_PASSWORD -R nobodypb/ProxDeck < .signing/pass
```

## Version freigeben

In `app/build.gradle` die `versionCode` erhöhen und `versionName` im Format `X.Y.Z` setzen. Änderungen samt Dokumentation prüfen und in den Standardbranch übernehmen. Den geprüften Commit mit `vX.Y.Z` markieren und diesen einzelnen Tag pushen. Ein Branch-Push allein veröffentlicht keine APK.

Der Workflow erzeugt fünf APKs, ein ARM64-ZIP mit zusätzlichen Teilstücken, ein Quellcodearchiv und eine SHA-256-Liste. Bei einem Fehler kann der Lauf für denselben Tag erneut gestartet werden. Ein bereits veröffentlichtes Release wird nicht überschrieben.

## Kompatibilität mit der Updateprüfung

Die App liest `https://api.github.com/repos/nobodypb/ProxDeck/releases/latest` und erwartet stabile Tags im Format `vX.Y.Z`. Die APKs heißen `ProxDeck-X.Y.Z-<ABI>.apk`. GitHub muss Dateigröße und SHA-256-Digest für das jeweilige Asset ausliefern. Für eine Installation müssen App-ID und Signatur übereinstimmen und der Versionscode steigen. Die Debug-Variante verwendet eine andere App-ID und installiert keine Release-APKs.

## Download prüfen

Für das komplette Release die Dateien in dasselbe Verzeichnis laden und `sha256sum -c ProxDeck-1.10.0-SHA256.txt` ausführen. Für eine einzelne APK deren SHA-256-Wert mit der passenden Zeile vergleichen. Bei begrenzter Downloadgröße alle Teile `.001`, `.002` usw. nebeneinander speichern und mit 7-Zip den ersten Teil öffnen. Alternativ unter Linux zusammensetzen.

```bash
cat ProxDeck-1.10.0-ARM64.zip.[0-9][0-9][0-9] > ProxDeck-1.10.0-ARM64.zip
unzip ProxDeck-1.10.0-ARM64.zip
apksigner verify --print-certs ProxDeck-1.10.0-arm64-v8a.apk
```

Der SHA-256-Fingerabdruck des **Android-Signierzertifikats** lautet `40fc0192d870b20e4522aad411f8796494976de55a23a61f94a319963fc49a43`. Für die Verbindung zum Proxmox-Server zählt dessen eigenes TLS-Zertifikat.
