# ProxDeck · Handbuch

[← Zur Übersicht](../README.md) · [Erste Schritte](ERSTE-SCHRITTE.md) · [Funktionen](FUNKTIONEN.md) · [Build und Releases](RELEASE.md)

[Anmeldung](#erste-anmeldung) · [Zertifikate](#serververtrauen) · [Diagnose](#verbindungsfehler-melden) · [Bedienung](#bedienung) · [Terminal](#zusatztastatur) · [Tests](#build-und-tests)

Lokaler Android-Client für Proxmox VE und Proxmox Backup Server. Version 1.10.0, Android 10 oder neuer. Der Zugriff auf Proxmox erfordert keinen zusätzlichen Dienst auf dem Cluster und keine separaten SSH-Zugangsdaten. Die App verbindet sich direkt per HTTPS und WebSocket mit dem ausgewählten Host. Mehrere Profile sind möglich, jeweils eines ist aktiv.

## Änderungen in 1.10.0

ProxDeck prüft beim Öffnen einmal täglich über GitHub auf neue stabile Versionen. Unter **Updates** auf der Anmeldeseite oder **Mehr → App-Updates** kannst du die Prüfung abschalten, manuell starten und ein Update herunterladen. Android fragt vor der Installation nach. [Anleitung und Datenschutz](ERSTE-SCHRITTE.md#proxdeck-aktualisieren)

## Änderungen in 1.9.1

Mit **Meldung ignorieren** blendest du nach Bestätigung einen Befund im aktuellen Profil aus. Eine Warnung wegen Platzmangels auf `/data` bleibt auch bei wechselnder Belegung stumm. Kritischer Platzmangel wird separat gemeldet. Die Regel für ein einzelnes Dateisystem betrifft keine weiteren Mounts. Fehlgeschlagene Tasks werden einzeln behandelt. Die Ausnahme läuft 24 Stunden nach Taskende ab.

Die Regeln gelten lokal für die Anzeige, das Widget und die passende Hintergrundprüfung. Unter **Systemzustand → Ignorierte Meldungen** siehst du die ursprünglichen Titel und kannst jede Regel über **Wieder aktivieren** entfernen. Bei Wiederverwendung einer Gast-ID die Regeln überprüfen. Am Proxmox-Server ändern sich weder Grenzwerte noch Benachrichtigungen.

## Änderungen in 1.9.0

Am Anmeldebildschirm öffnet **Proxmox Backup Server** einen eigenständigen Zugang. Der Standardport ist 8007. Den SHA-256-Fingerabdruck mit dem Wert direkt am Backup Server vergleichen. Bei einem Wechsel sperrt die App den Login, bis der gespeicherte Server nach unabhängiger Prüfung vergessen und das neue Zertifikat bestätigt wird. Profile speichern verschlüsselt Adresse, Benutzerkennung und Fingerabdruck. Passwort, optionaler TOTP-Code oder Token-Geheimnis gelten nur für diese Sitzung. Bei einem API-Token lautet die Kennung etwa `monitor@pbs!android`. Nur die für die jeweiligen Aufgaben benötigten Rechte vergeben.

- **Datastores** zeigt die vom Server gemeldete Belegung und den verfügbaren Platz. Über Namespace, Gruppe und Sicherungszeit gelangst du zu den Dateien, dem Löschschutz und den Notizen. Änderungen am Löschschutz und das Starten der Verifizierung müssen bestätigt werden.
- **Prune-Vorschau** simuliert pro Gruppe die Regel „Letzte N behalten“. Das ist eine eigene Simulation, kein Abbild aller bestehenden Aufbewahrungsregeln. Es gibt keinen Löschauftrag.
- **Jobs** zeigt Zeitplan und letzten Zustand für Verifizierung, Sync, Prune und Garbage Collection. **Tasks** zeigt die letzten 50 Einträge mit Status und den ersten 200 Protokollzeilen. „Aktualisieren“ liest den aktuellen Zustand erneut.
- Diese erste PBS-Version umfasst keine Wiederherstellung, Jobkonfiguration oder PBS-Hintergrundüberwachung. Die Gastwarnungen im VE-Profil arbeiten unabhängig davon. Zum Wechsel zwischen VE und PBS zuerst abmelden.

## Änderungen in 1.8.1

- **Shell**. Der Pfeil führt direkt zur Sitzungsliste. Er bleibt auch im Vollbild sichtbar. Unter den drei Punkten gibt es zusätzlich **Sitzung minimieren**. Die Android-Zurück-Taste wechselt aus dem Terminal zur Sitzungsliste, sobald die Tastatur die Geste an die App weitergibt. Die Netzwerkverbindung bleibt geöffnet. Erneutes Antippen nimmt die Sitzung wieder auf. Abmelden, Verbindungsabbruch und das Beenden des Prozesses können die Sitzung weiterhin beenden.
- **SSD-Verschleiß**. Version 1.8.0 interpretierte das PVE-Feld `wearout` als verbrauchten Anteil. Der installierte Proxmox-Code berechnet bei NVMe und SAS den Restwert aus der prozentualen Abnutzung. Auf dem Testcluster zeigte der Renderer der Originaloberfläche `100 - wearout`. ProxDeck verwendet diese Rechnung nun für Anzeige, Meldungen und die Hintergrundprüfung. 98 ergibt 2 % Verschleiß. Unbekannte Werte werden nicht als null interpretiert. Beim ersten Start nach dem Update wird der alte Prüfbericht verworfen. Die eingestellten Schwellen bleiben erhalten.
- **Inventar → Speicherplatz · alle Gäste**. Ein eigener Bildschirm zeigt belegten, freien und gesamten Platz mit Suche und Sortierung nach höchster Belegung. Ein Gast lässt sich auch in seiner Übersicht einzeln abfragen. Die Angaben beziehen sich bei LXC auf das Root-Dateisystem und bei VMs auf vom QEMU-Gastagenten gemeldete Dateisysteme. Frei ist die rechnerische Differenz zwischen Gesamtgröße und Belegung, einschließlich reservierter Blöcke. Die App summiert Mounts nicht doppelt zu einer Gastkapazität. Ausgeschaltete Gäste haben keine aktuelle Messung.
- **Warnungen**. Im Profil oder pro Gast die Speichergrenzen setzen. Standardmäßig gibt es ab 85 % eine Warnung und ab 95 % eine kritische Meldung. Die VM-Grenzen gelten für jedes gemeldete Dateisystem. Bei laufenden VMs erscheinen fehlende Messungen als ungeklärt. Beide Stufen eines Gasts leeren, um die Prüfung abzuschalten. Die angemeldete Sitzung prüft VM-Dateisysteme separat etwa eine Minute nach dem letzten abgeschlossenen Durchlauf. Die optionale Hintergrundprüfung wertet sie auch mit dem eingerichteten Lesetoken aus. Dieser braucht die für die jeweiligen Endpunkte nötigen Rechte.
- **Laufwerke und Ceph**. Bei einem SMART-Timeout versucht die App eine Laufwerksliste ohne SMART zu laden. Wenn Proxmox fehlende Ceph-Programme meldet, erklärt die Ansicht die Ursache und bietet keine OSD-Aktionen an.

## Änderungen von 1.2.0 bis 1.8.0

| Version | Wo finde ich die Funktion? | Was ist neu? |
|---|---|---|
| 1.2.0 | Zahnrad auf der Übersicht, Lupe in der App, Inventar | Module ausblenden und sortieren, Ressourcen und Tasks suchen, Treffer direkt öffnen. Tags, Status, Verbrauch und Zeitpunkt der Abfrage sind sichtbar. |
| 1.3.0 | Mehr → Hintergrundprüfung | Lokale Android-Benachrichtigungen bei Änderungen, Ruhezeiten, SMART und Prüfung des Backup-Alters. |
| 1.4.0 | Anmeldung und Mehr → Verbindung und Offline-Daten | API-Token, Ausweichadresse mit VPN-Präferenz und optionale verschlüsselte Offline-Übersicht. |
| 1.5.0 | Inventar → Sammelaktion, Gast → Hardware | Gäste nacheinander starten, herunterfahren, neu starten oder sichern. Aktive und vorgemerkte Werte mit dem Entwurf vergleichen, Tags und Notizen bearbeiten, IP-Adressen kopieren. |
| 1.6.0 | Android-Widgets, Verlauf, Laufwerke | Widget für den letzten Prüflauf. Im Diagramm tippen oder ziehen, um einzelne Zeitpunkte zu lesen. Vergrößerung und SMART-Temperatur, sofern gemeldet. Im Knoten-Terminal bereitet das Menü den Befehl `sensors` vor. |
| 1.7.0 | Knoten → Ceph und ZFS sowie Wartung | Pools, Ceph-Gesundheit, OSD-Scrub und Deep Scrub, ZFS-Status, Ausfallsimulation und Migrationsvorschläge für laufende Gäste. |
| 1.8.0 | VM → Grafische Konsole, Zugriff, Storage | noVNC-Touchpad, SPICE-Übergabe, Dateivorschau für Linux-VMs und Suche in Storage-Inhalten. |

### Hintergrundprüfung einrichten

1. Einen separaten Proxmox-API-Token mit möglichst wenigen Rechten anlegen. Konto und Token benötigen Leserechte auf den zu prüfenden Ressourcen. ProxDeck prüft die Sichtbarkeit beim Einrichten. Es kann nicht garantieren, dass der Token ausschließlich Leserechte besitzt.
2. Unter **Mehr → Hintergrundprüfung** die vollständige Token-ID, etwa `monitor@pve!android`, und das Geheimnis eintragen. Optional den Namen eines Backup-Storages und Gast-IDs angeben. Ohne IDs prüft die App alle sichtbaren Gäste außer Vorlagen. Sie bewertet die Zeit des letzten sichtbaren Backups auf diesem Storage. Fehlende Nachweise und Lesefehler erscheinen als ungeklärt. Eine Wiederherstellungsprüfung ist separat nötig.
3. Ruhezeit als lokale volle Stunden eingeben. Gleiche Stunden schalten sie aus. Kritische Befunde umgehen die Ruhezeit. In Android Benachrichtigungen erlauben. Nach dem Aktivieren lässt sich über **Jetzt prüfen** ein zusätzlicher Abruf starten. Ergebnisse stehen im Untermenü und als Zusammenfassung im Widget. Das Widget zeigt einen Zeitstempel und markiert bei der Aktualisierung über 45 Minuten alte Ergebnisse als veraltet.
4. Android plant einen Job etwa alle 15 Minuten. Energiesparen, Netz und Geräteeinstellungen können ihn verzögern. Pro Gerät ist ein Überwachungsprofil aktiv. Der Token bleibt verschlüsselt auf dem Gerät und der Job läuft auch nach der Abmeldung am eingestellten Host weiter. **Abschalten und Token löschen** entfernt den lokal hinterlegten Token und den Prüfbericht. Das serverseitige Token kann separat in Proxmox widerrufen werden.

### Anmeldung und Netzwechsel

- Für Token-Login die vollständige ID ins Benutzerfeld schreiben. Das Geheimnis für die interaktive Anmeldung wird nur in der Sitzung verwendet. Für Weboberfläche und noVNC mit Benutzername und Passwort anmelden. Verfügbarkeit der Konsolen hängt von Server und Berechtigungen ab.
- Die zweite Adresse zuerst mit demselben Konto anmelden und den Fingerabdruck unabhängig vergleichen. Nur Adressen desselben Clusters ausdrücklich verknüpfen. Beide können Anmeldedaten oder Tickets erhalten. Bei VPN lässt sich beim Anmelden die zweite Adresse bevorzugen. ProxDeck startet selbst keinen VPN-Tunnel.
- Bei bestimmten Netz- und Gatewayfehlern kann die Übersicht den Host wechseln. Offene Shells, Webansichten und laufende Bedienaktionen verhindern den Wechsel. Nach einem fehlgeschlagenen Abruf sperrt der native API-Client Änderungen bis zur erfolgreichen Aktualisierung. Schreibaufträge werden nicht automatisch wiederholt. Bei unklarem Ausgang die Tasks kontrollieren.
- Die Offline-Übersicht ist standardmäßig aus. Nach Aktivierung wird eine reduzierte Momentaufnahme im Abstand von etwa einer Minute gespeichert. Sie ist auf dem Anmeldebildschirm auch ohne erneute Serveranmeldung lesbar. Das Abschalten löscht sie.

### Grenzen und sichere Bedienung

- Bei Sammelaktionen gibt es vor der Ausführung eine Vorschau und pro Gast eine erneute Zustandsprüfung. Der erste Fehler oder ein unklarer Task stoppt die Reihe. Bereits gestartete Aufträge laufen auf dem Cluster weiter.
- Die Simulation verteilt maximalen Gast-RAM auf sichtbare Online-Knoten und schätzt die Mehrheit bei gleich gewichteten Stimmen. QDevice, Reserven, HA-Regeln, CPU und lokaler Speicher können die tatsächliche Entscheidung ändern. Jede Migration erfordert eine Bestätigung. Einen ZFS-Scrub bereitet die Shell vor. Erst Einfügen und Enter führen den Befehl aus.
- Im noVNC-Touchpad bewegt Wischen den Zeiger. Tippen klickt links, längeres Drücken rechts. **Ziehen** hält die linke Taste bis **Loslassen** gedrückt. Die Funktion hängt von der noVNC-Webseite des Servers ab.
- SPICE setzt ein geeignetes VM-Anzeigegerät, einen erreichbaren Proxy auf Port 3128 und einen externen Android-Client für Virt-Viewer-Dateien voraus. Nur einen vertrauenswürdigen Client wählen. Die Datei enthält ein kurzlebiges Ticket. ProxDeck widerruft den Lesezugriff nach einer Minute. Bereits vom Client erstellte Kopien bleiben außerhalb der App.
- **Dateien ansehen** benötigt den QEMU-Gastagenten in einer Linux-VM, GNU find und die entsprechenden Exec- und Dateileserechte. Nach Bestätigung liest die App pro Ordner über den Agenten mit dessen Systemrechten. Sie zeigt reguläre Dateien und Verzeichnisse und bietet eine Textvorschau bis 64 KiB. Auf Knoten und LXCs ist der Dateimanager ein vorbereiteter Shell-Aufruf für das dort zu installierende `mc`. Die Storage-Suche filtert die von Proxmox gemeldeten Inhalte.

## Änderungen in 1.1.1

Unter **Mehr → Warnschwellen** den **Profilstandard** oder ein einzelnes System auswählen. Die Suche findet Namen, Gast-ID, Typ und Knoten. Die gleichen Einstellungen sind im Systemzustand und in den jeweiligen Ressourcendetails erreichbar.

| Messgröße | Verfügbar für | Warnung ab | Kritisch ab |
|---|---|---|---|
| CPU | Knoten, VM, LXC | 90 % | Aus |
| Arbeitsspeicher | Knoten, VM, LXC | 90 % | Aus |
| Belegung | Systemdisk, LXC-Root-Disk, Storage | 85 % | 95 % |
| SSD-Verschleiß | Alle SSDs des jeweiligen Knotens beim Öffnen der Laufwerke | 80 % | 95 % |

- Je Messgröße lassen sich Warnung und kritische Stufe von 1 bis 100 % einstellen. Das jeweilige Feld leeren, um die Stufe auszuschalten. Sind beide aktiv, muss der kritische Wert höher liegen. Ausfälle, Quorumverlust und explizite SMART-Fehler werden unabhängig davon gemeldet.
- **Speichern** übernimmt die Werte ab der nächsten Abfrage. Die farbigen Balken bei Gästen zeigen den aktuellen Messwert. Für CPU und RAM meldet die Übersicht jede Stufe erst ab drei aufeinanderfolgenden Messungen am oder über dem jeweiligen Grenzwert.
- Eine eigene Messgröße ersetzt beide Stufen des Profilstandards. Alle übrigen Messgrößen folgen dem Profil. **Zurücksetzen** übernimmt den Profilwert, im Profil den ursprünglichen Standard. **Alle zurücksetzen** betrifft nur das geöffnete Menü. Änderungen mit **Speichern** bestätigen. Zurück ohne Speichern verwirft den Entwurf.
- Die App speichert die Werte lokal verschlüsselt, getrennt nach Serveradresse mit Port und Benutzer samt Realm. Ein Gast behält seine eigenen Werte bei einer Migration im selben Profil. Bei Wiederverwendung einer Gast-ID die Grenzwerte überprüfen. Die Einstellungen verändern keine Proxmox-Konfiguration.

## Änderungen in 1.1.0

Die Übersicht zeigt direkt unter den Statuszahlen die höchste Auffälligkeit und die Anzahl nach Schweregrad. Antippen öffnet **Systemzustand**. Im Inventar steht ein Hinweis an der betroffenen Ressource. Auf den übrigen Hauptseiten führt das Warnsymbol oben zur Liste. Bei offenen Terminals bleibt die Arbeitsfläche frei.

| Anzeige | Auslöser |
|---|---|
| Kritisch | Quorum verloren, Knoten offline, expliziter Fehler bei Gast oder Storage, HA-Fehler, Disk ab 95 % belegt |
| Warnung | Disk ab 85 %, CPU oder RAM ab 90 % in drei aufeinanderfolgenden Abfragen, fehlgeschlagene oder mit Warnung beendete Tasks |
| Ungeklärt | Unbekannter Status, eingeschränkter Zugriff oder fehlende Knotenmesswerte |
| Stand veraltet | Abfrage fehlgeschlagen oder letzter Datenstand mindestens 30 Sekunden alt |

- Die Erkennung verwendet die normalen Abfragen während der angemeldeten Sitzung. Sie löst keine Aktionen aus und verschickt keine Push-Nachrichten. Sichtbarkeit und Aktualität hängen von den Berechtigungen und den Daten des Servers ab.
- Die Disk-Prüfung umfasst Systemdisk, Storage und gemeldete LXC-Root-Belegung. Die Belegung von Dateisystemen in VMs kennt der Host nicht. Ausgeschaltete Gäste und deaktivierte Speicher lösen allein keine Warnung aus. Bei einem ausgefallenen Knoten werden Folgehinweise zu seinen nicht erreichbaren Gästen und Speichern unterdrückt.
- Ein Tipp auf eine Ressource öffnet die Details. Task-Hinweise stammen aus den zuletzt von Proxmox gelieferten Einträgen mit Abschluss innerhalb der letzten 24 Stunden. Auch nach erfolgreicher Wiederholung bleibt der ursprüngliche Eintrag sichtbar, solange er in dieser Auswahl ist. Ein Tipp auf einen Task mit gültiger UPID führt zum Protokoll.
- Unter **Knoten → Laufwerke & SMART** markiert die App auffällige SMART-Werte und SSD-Verschleiß ab 80 % bzw. kritisch ab 95 %. Diese Prüfung erfolgt nur beim Aufruf der Laufwerksdaten.

## Änderungen in 1.0.0

- Auf der Übersicht unter Cluster die Mitglieder und das Quorum prüfen, HA-Ressourcen und Replikationsaufträge verwalten. Auf einem Einzelknoten einen Cluster anlegen oder einem bestehenden beitreten. Kein erzwungener Beitritt.
- Firewall-Regeln am Cluster, Knoten und Gast bearbeiten, verschieben und aktivieren. Neue Regeln sind zunächst aus. Auf dem Knoten Linux-Bridges und VLANs anlegen sowie vorgemerkte Netzwerkänderungen prüfen, anwenden oder verwerfen.
- Änderungen am Netzwerk wirken beim Anwenden oder nächsten Start auf den ganzen Knoten. Vorher unabhängigen Konsolenzugriff sicherstellen. Änderungen an HA können Gäste starten und stoppen. Für erweiterte Funktionen bleibt die Originaloberfläche integriert.

## Änderungen in 0.9.0

- Realms nach Zertifikatsprüfung abrufen. Zusätzlich zu TOTP sind Recovery-Codes und Yubico OTP auswählbar. Unter Mehr lassen sich Benutzer, Gruppen, Rollen und API-Token verwalten. Neue Token werden mit separaten Berechtigungen angelegt. Den geheimen Wert direkt sichern.

## Änderungen in 0.8.0

- Sicherungen direkt beim Gast durchsehen, die gesicherte Konfiguration lesen, Schutz ändern und unter freier ID wiederherstellen. Kompression und optionalen E-Mail-Versand festlegen. Tasks serverseitig nach Knoten, Gast, Benutzer, Typ, Quelle und Fehlern filtern.

## Änderungen in 0.7.0

- VM pausieren, fortsetzen, zurücksetzen oder in den Ruhezustand versetzen. Systemoptionen im Hardwareentwurf bearbeiten. Serveränderungen einzeln zurücknehmen. Migration vor der Bestätigung und direkt vor dem Auftrag prüfen.

## Änderungen in 0.6.0

- Node-Dashboard mit Systemdaten, SMART und SSD-Verschleiß. Verlauf auf Knoten und Gästen von der letzten Stunde bis zum Jahr. Messlücken bleiben sichtbar.

## Änderungen in 0.5.2

- **Shell** trennt vorhandene Sitzungen von neuen Verbindungen. Unter **Sitzungen** führt ein Tipp zum bestehenden Terminal. Bei einer getrennten Sitzung lässt sich dort die Verbindung neu aufbauen. **Neue Sitzung** öffnet ein weiteres Terminal, auch wenn bereits eine Verbindung zum selben Ziel besteht.
- Die Suche kombiniert Namen, Gast-ID, Knoten und Tags. Mit `pve2 dns` findest du zum Beispiel den Gast `dns-lab` auf `pve2`. Die Filter **Knoten**, **LXC** und **VM** gelten für beide Bereiche. Für eine neue Sitzung werden nur Online-Knoten und laufende Gäste angeboten. Bei VMs öffnet sich die serielle Konsole.
- Der Stern in einer Zielzeile ändert die Favoriten auch im Inventar und auf der Übersicht. Favoriten stehen in der Liste oben. Der Stern neben der Suche zeigt nur Favoriten.
- Über **+** im Terminal oder einen erneuten Tipp auf **Shell** gelangst du zur Liste. Mit der Android-Zurück-Taste kommst du zur bisherigen Sitzung zurück.

## Änderungen in 0.5.1

- In der geöffneten Shell führt **Aa** zur Schriftgröße. Plus und Minus ändern sie direkt für die laufende Sitzung. Der Wert von 6 bis 20 sp bleibt für weitere Sitzungen gespeichert. **Standard** setzt ihn auf 9 sp. Die Einstellung befindet sich auch ganz oben unter **Mehr → Terminal**. Die Android-Schriftgröße beeinflusst weiterhin die Darstellung.
- Beim Update wird der bisherige Standard von 10 sp auf 9 sp umgestellt. Die alte Version konnte einen bewusst eingestellten Wert von 10 sp nicht vom automatisch gespeicherten Standard unterscheiden. Andere bisherige Größen bleiben erhalten. Ab 0.5.1 bleiben auch explizit gewählte 10 sp erhalten.
- Links oben schaltet das Rahmensymbol das Vollbild ein. Die Ecke rechts oben blendet die Leiste wieder ein. Wenn die Tastatur im Querformat wenig Höhe lässt, wird die Leiste automatisch eingeklappt. Über den Sitzungsnamen wechseln, über **+** eine Sitzung öffnen und über **⋮** die Werkzeuge, den Einfügedialog und das Schließen aufrufen.
- Die Übersicht zeigt Quorum, Statuszahlen und kompakte Verlaufskurven. Breite Anzeigen nutzen zwei Spalten. Status, Gastname und Knoten stehen in einer gemeinsamen Kopfzeile. Die Aufgabenliste lässt sich nach laufenden Aufträgen filtern.

## Änderungen in 0.5.0

- Passwort und TOTP verwenden Android-Passwortfelder. Für Passwörter und die native Shell fordert ProxDeck die Tastatur auf, keine Wortvorschläge zu machen und keine Eingaben für personalisierte Vorschläge zu lernen. Die Tastatur entscheidet über ihre Werkzeugleiste und kann diese Hinweise ignorieren. Vorhandene Wörter im Tastaturwörterbuch werden dadurch nicht gelöscht. In der integrierten Weboberfläche und noVNC steuert die Webseite die Eingabefelder.
- Version 0.5.0 führte die einstellbare Schriftgröße und die optionale dreizeilige Zusatztastatur ein. Die zweizeilige Anordnung bleibt Standard. Beim Einfügen über die drei Punkte zeigt die App den gesamten Inhalt an und entfernt standardmäßig abschließende Zeilenumbrüche. Innere Zeilenumbrüche können Befehle ausführen. Die direkte Zwischenablage einer Android-Tastatur läuft außerhalb dieser Vorschau.
- Unter **Inventar → + Erstellen** oder auf einem Knoten führt ein Assistent durch Gasttyp, Ziel, Quelle, Ressourcen, Netzwerk und Abschlussprüfung. Freie ID, Storage, Medien und Bridges werden abhängig von den Rechten vorgeschlagen. Fehlende Werte lassen sich manuell ergänzen. Neue LXC-Gäste sind unprivilegiert und verwenden DHCP.
- Unter **Hardware** ändern die Plus- und Minustasten die CPU und den RAM. Für exakte Werte auf die Beschriftung tippen. Geräte- und Systemänderungen lassen sich im Entwurf sammeln und einzeln zurücknehmen. Beim Speichern werden die betroffenen Felder mit der aktuellen Serverkonfiguration verglichen. Ein Konflikt lässt die Änderungen im Entwurf. Der Entwurf gilt für den Gast auf dem jeweiligen Knoten innerhalb der Sitzung. Die App speichert ihn nicht dauerhaft. Laufwerke werden unabhängig davon erweitert.
- Die Wartung zeigt vor einem Neustart oder Abschalten die sichtbaren laufenden Gäste und den aktuellen Quorumstatus. Aufträge mit UPID haben einen direkten Link zum Protokoll. Die Suche und Position im Inventar bleiben bei der Rückkehr aus den Gastdetails erhalten.

## Änderungen in 0.4.0

- ProxDeck verwendet für Änderungen und Anmeldungen frische Verbindungen. Bei einem Abbruch nach dem Absenden zuerst unter Tasks und am Ziel prüfen, ob Proxmox den Auftrag ausgeführt hat. Die App wiederholt Schreibzugriffe nicht automatisch.
- Für Aufträge mit UPID fragt ProxDeck während der Sitzung bis zu zehn Minuten den Status ab und aktualisiert die Detailansicht. Die Aufgabe läuft auf dem Server weiter, wenn die App geschlossen wird.
- Im Backup-Plan sind mehrere Gast-IDs möglich, etwa `101, 102`. Eine VM kann ohne Installationsmedium erstellt werden. Beim LXC kann der Systemtyp explizit gesetzt werden.
- Unter Hardware lassen sich serielle Schnittstellen einrichten. Für eine nutzbare VM-Konsole ist zusätzlich eine serielle Ausgabe im Gast erforderlich. Vor der ersten Eingabe die Startmeldung abwarten.
- Werden bestehende optionale Werte für Boot, ISO oder Cloud-Init geleert, zeigt die Vorschau die Entfernung an. Das Löschen der Konfigurationsoption entfernt keine ISO-Datei aus dem Storage.

## Erste Anmeldung

1. Im LAN oder über ein eigenes VPN die Erreichbarkeit des Hosts prüfen. Der Standardport ist 8006. Bei abweichendem Port beispielsweise `pve.example.net:8443` verwenden.
2. Den DNS-Namen oder die IP aus dem SAN-Feld des Serverzertifikats verwenden. Eine CA-Installation unter Android ist nicht erforderlich.
3. Beim ersten Anmelden erscheint das Zertifikat des Servers. Vor der Bestätigung den gesamten SHA-256-Fingerabdruck unabhängig vergleichen. Auf der vertrauenswürdigen lokalen Konsole des Nodes zeigt dieser Befehl das tatsächlich auf Port 8006 ausgelieferte Zertifikat an.

   ```sh
   openssl s_client -connect 127.0.0.1:8006 -servername "$(hostname -f)" </dev/null 2>/dev/null | openssl x509 -noout -fingerprint -sha256
   ```

   Bei einem Reverse Proxy dessen Zertifikat unabhängig prüfen. Erst bei Übereinstimmung **Geprüft und verbinden** wählen. Das gilt auch für bisherige Profile beim ersten Login nach dem Update.
4. Zum ersten Test ein Konto mit Leserechten verwenden, etwa `monitor@pve`. Über **Realms laden** die serverseitigen Anmeldedomänen abrufen oder Benutzer@Realm eingeben. Passwort und bei Bedarf TOTP, Recovery-Code oder Yubico OTP eingeben. Die Serverrechte gelten auch in der App. Angezeigte Aktionen können wegen fehlender Rechte abgelehnt werden.
5. Unter **Mehr** bei Bedarf die App-Sperre aktivieren. Entsperren ist per Biometrie oder Gerätesperre möglich. Beim Abmelden werden aktive Terminals geschlossen. Lokale Einstellungen und Profile liegen verschlüsselt in DataStore, der AES-Schlüssel im Android Keystore. Passwort und Einmalcodes werden nicht gespeichert. Die integrierte Webansicht verwendet ein Sitzungscookie.

## Serververtrauen

ProxDeck prüft vor der Übermittlung von Anmeldedaten den SHA-256-Fingerabdruck des Serverzertifikats. Nach erfolgreicher Anmeldung oder bestätigtem Abruf der Realms wird er verschlüsselt für Host und Port gespeichert. Alle Konten desselben Endpunkts teilen diese Entscheidung. Ein neuer Fingerabdruck blockiert die Anmeldung. Auch eine reguläre Erneuerung des Zertifikats ändert ihn. Erst nach unabhängiger Prüfung auf der Anmeldeseite **Zertifikat vergessen** wählen und neu verbinden. Die App prüft weiterhin Gültigkeitszeitraum und Hostnamen. Unterschiedliche Zertifikate hinter demselben Host und Port sind nicht unterstützt.

Die native API und die Terminals verwenden die Fingerabdruckprüfung für jede neue TLS-Verbindung. Vor Öffnen der Webansicht prüft die App den Server erneut. WebView kann eine unbekannte CA nur bei passendem Zertifikat desselben Endpunkts akzeptieren. WebView verwaltet seine TLS-Verbindungen selbst und meldet systemseitig gültige Zertifikate nicht an den Fehler-Callback. Eine durchgängige Pin-Prüfung aller WebView-Unterverbindungen ist daher nicht gewährleistet.

## Verbindungsfehler melden

1. Nach einem Aussetzer möglichst warten, bis die Daten wieder geladen werden. Die App fragt im Abstand von fünf Sekunden ab. Bitte die ungefähre Uhrzeit und die betroffene Ansicht merken.
2. Unter **Mehr → Verbindungsprotokoll** oder direkt auf der Anmeldeseite das Protokoll öffnen. **Aktualisieren** holt eine neue Momentaufnahme. Die Vorschau zeigt die neuesten Ereignisse zuerst.
3. **Speichern** erzeugt eine Textdatei zum Anhängen an eine Nachricht. **Teilen** öffnet die App-Auswahl von Android. Die Datei enthält die Ereignisse chronologisch mit UTC-Zeitstempeln. Es gibt keinen automatischen Versand.

ProxDeck zeichnet App-Version und Android-API beim Prozessstart auf, außerdem Verbindungsart und Wechsel des Standardnetzes, Zeitbedarf, API-Kategorie, HTTP-Status, Fehlerklasse, Verbindungsphase, WebSocket-Zustand und Wiederherstellung nach fehlgeschlagenen Abrufen. `pooled` bezeichnet eine wiederverwendete Verbindung, `new4` und `new6` neue IPv4- bzw. IPv6-Verbindungen. `CERT_REVIEW` ist beim ersten Kontakt normal. `validated=false` bedeutet, dass Android den Internetzugang nicht bestätigt hat. Ein lokaler Server kann trotzdem erreichbar sein.

Es werden keine Hostnamen, IP-Adressen, Benutzernamen, URLs, Nutzdaten, Passwörter, Tickets, Fingerabdrücke, Tasten oder Terminalinhalte ins Diagnoseprotokoll übernommen. Zeitpunkt und Art der Nutzung sind erkennbar. Das Protokoll umfasst alle Profile auf dem Gerät. Die App speichert die Einträge lokal im privaten, von Backups ausgeschlossenen Dateibereich in zwei rotierenden Textdateien von jeweils ca. 64 KiB. Der Export enthält maximal 600 Ereignisse. **Löschen** entfernt den bisherigen Verlauf und lokale Freigabekopien. Neue Ereignisse werden danach wieder erfasst. Extern gespeicherte Dateien bleiben erhalten.

## Bedienung

- **Übersicht** zeigt Cluster, Nodes, Favoriten, Backup-Zeitpläne und Trends der letzten 60 Abrufe. Gäste-I/O schätzt den Netzwerkverkehr aus den Zählerdifferenzen aller sichtbaren Gäste. Neustarts und Migrationen können den Wert verfälschen.
- **Inventar** durchsucht Ressourcen. Zum Anlegen eines Gastes „+ Erstellen“ wählen und die vorgeschlagenen Werte vor dem Absenden prüfen. Die Hardwaremasken verwenden teilweise das Proxmox-Format. Backups unter dem jeweiligen Storage lassen sich als neuer Gast wiederherstellen.
- **Gäste** haben die Bereiche Übersicht, Hardware und Sicherung. Zum Ändern den Gast im Inventar öffnen, unter Hardware den Eintrag auswählen, die Vorschau prüfen und speichern. Bei Netzwerkgeräten bleiben nicht bearbeitete Optionen erhalten. Die Größenangabe bei einer Laufwerkserweiterung ist der Zuwachs. Der erweiterte Rohwerteditor setzt Kenntnisse des Proxmox-Formats voraus.
- **Shell** startet die Proxmox-Node-Shell, LXC-Konsole oder serielle VM-Konsole. Letztere benötigt einen seriellen Port und eine Gastkonfiguration mit serieller Ausgabe. Für noVNC im Inventar die VM und **Grafische Konsole** wählen. Die Schriftgröße der grafischen Konsole legt das Gastsystem fest. Für Node-Shells kann Proxmox zusätzliche Berechtigungen oder ein PAM-Konto verlangen.
- **Terminal** unterstützt mehrere Tabs, Zoom, Sondertasten und einrastende Modifikatoren für die nächste Eingabe. Kurzes Tippen auf Ctrl, Alt oder Umschalt aktiviert die Taste einmalig. Langes Drücken stellt sie fest, erneutes Tippen löst sie. Halten einer Pfeiltaste wiederholt die Bewegung. FN wechselt zwischen der Hauptbelegung und F1 bis F12, Einfügen, Entfernen und einer horizontal verschiebbaren Zeichenleiste. Das Tastatursymbol blendet die Android-Tastatur um. Über die drei Punkte Auswahl, Zwischenablage, Farben und Bausteine öffnen. Der Plusknopf öffnet die Zielauswahl. Die App hält Sitzungen während der Navigation im Speicher. Android kann den Prozess trotzdem beenden. Nach einem Verbindungsabbruch öffnet „Neu verbinden“ eine neue Sitzung. Für dauerhafte Arbeiten z. B. tmux auf dem Ziel verwenden.
- **Tasks** zeigt die letzten Cluster-Aufträge, zusätzliche serverseitige Filter und bis zu 1.000 Protokollzeilen pro Task. Eine positive API-Antwort bedeutet bei asynchronen Aktionen nur die Annahme. Den Abschluss im Taskprotokoll prüfen.
- **Web-UI** öffnet die Desktopoberfläche des angemeldeten Hosts mit `?mobile=0`. Die Ansicht erlaubt Zoom, Dateiauswahl, direkte Downloads und vom Nutzer geöffnete Zusatzfenster. Fremde Hosts, Browser-Erweiterungen und Blob-Downloads sind in der Webansicht nicht abgedeckt. Die SPICE-Übergabe ist in der nativen VM-Ansicht verfügbar. Bei externer Dateiauswahl kann die App-Sperre die Webansicht neu aufbauen.

## Zusatztastatur

Die Grundbelegung enthält zwei feste Zeilen. Die drei schmalen Zeichen oben belegen zusammen genau die Breite von CTRL und ALT darunter.

```text
 ESC    /   |   -    HOME    ↑    END    BLDO   FN
 TAB    CTRL  ALT     ←      ↓     →     BLDU   ⌨
```

BLDO sendet Bild auf und BLDU Bild ab. Die Taste unten rechts schaltet die Android-Tastatur um. Unter **Mehr → Terminal → Tasten anordnen** lassen sich jeweils zwei Tasten durch Antippen tauschen. FN und die Tastaturtaste bleiben rechts. Mit **Standardreihenfolge wiederherstellen** kehrt die gezeigte Grundbelegung zurück.

## Build und Tests

JDK 21, Android SDK Platform 36 und Build Tools 35.0.0 installieren. ANDROID_HOME setzen oder sdk.dir in local.properties angeben. Im Projektordner ausführen.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Für einen isolierten Android-Test der Eingabefelder auf einem Testgerät die Debug-APK und die Test-APK installieren. Der Test läuft ohne Server oder Zugangsdaten und prüft die tatsächlichen EditorInfo-Werte der Eingabeverbindungen für Passwort, TOTP und Terminal.

```sh
./gradlew installDebug installDebugAndroidTest
adb shell am instrument -w de.proxdeck.debug.test/de.proxdeck.InputProbe
```

Mit `adb shell am instrument -w -e tools true de.proxdeck.debug.test/de.proxdeck.InputProbe` die Wartungsschätzung, Dateidialoge, SPICE-Bestätigung, Ziehmodus, Hintergrundoptionen und Diagrammvergrößerung mit Beispieldaten prüfen. Dabei werden keine Gastbefehle ausgeführt.

Mit `adb shell am instrument -w -e limits true de.proxdeck.debug.test/de.proxdeck.InputProbe` die Systemauswahl, ungültige Grenzwerte, Speichern für einen einzelnen Knoten und Zurücksetzen im isolierten Android-Test prüfen.

Mit `adb shell am instrument -w -e roadmap true de.proxdeck.debug.test/de.proxdeck.InputProbe` die Verlaufsansicht, Hardware, Backups, Benutzer und Clusterverwaltung mit lokalen Beispieldaten testen.

Mit `adb shell am instrument -w -e gallery true de.proxdeck.debug.test/de.proxdeck.InputProbe` rendert der Android-Test zusätzlich die App-Ansichten mit lokalen Beispieldaten. Die PNG-Dateien liegen nur im privaten Cache der Debug-App unter `layout-*.png`. Die Release-App enthält den Testrunner und die Beispieldaten nicht.

Mit `adb shell am instrument -w -e picker true de.proxdeck.debug.test/de.proxdeck.InputProbe` prüft der Gerätetest die Shell-Auswahl mit simulierten Sitzungen. Er kombiniert Typ- und Favoritenfilter, setzt sie zurück und wechselt mehrmals über **+** zwischen zwei Sitzungen. Die drei Ansichten heißen `layout-picker.png`, `layout-sessions.png` und `layout-filtered.png`.

Für den Bedienungstest der Schriftgröße auf einer frischen Debug-Installation zusätzlich `-e zoom true` vor dem Paketnamen angeben. Der Test betätigt die Schaltflächen über die Compose-Semantik und prüft die Spaltenzahl im selben Terminal vor und nach den Änderungen. Er speichert die Schriftgröße und stellt am Ende den Standard wieder her.

Die Terminalbibliothek 0.0.19 erzeugt ihre eigene Android-View. Eine auf diese Klasse begrenzte AGP-Instrumentierung in `app/build.gradle` setzt unmittelbar vor der Rückgabe der InputConnection die Tastaturoptionen aus `PrivateInput.kt`. Beim Aktualisieren von termlib diesen Anschluss prüfen und den Gerätetest wiederholen.

Unter `app/build/outputs/apk/` liegen getrennte Pakete je Architektur und ein universelles Paket. Auf den meisten aktuellen Smartphones genügt arm64-v8a. Die APKs sind eigenständig installierbar. Der Release-Build verwendet R8 und komprimiert DEX und native Bibliotheken. Für die mehrteilige Downloadalternative alle gleichnamigen ZIP-Teile im selben Verzeichnis speichern und die Datei mit Endung .001 mit einem Mehrteil-Entpacker öffnen. Die Release-Ausgabe ist zunächst unsigniert. Über Android Studio oder apksigner mit eigenem Schlüssel signieren. Die bereitgestellte APK ist lokal signiert. Für Updates wird derselbe Schlüssel benötigt. Im ursprünglichen Arbeitsbereich liegen Schlüssel und Passwort in `.signing/` außerhalb der Versionsverwaltung und des Quellarchivs. Beide Dateien sicher und getrennt vom Quellcode aufbewahren. Ein Wechsel des Schlüssels erfordert eine Deinstallation und löscht lokale Einstellungen.

## Prüfumfang und offene Abnahme

Die JVM-Tests starten drei lokale HTTPS-Endpunkte mit getrennten Schlüsseln und simulierten Proxmox-Antworten. Sie prüfen den ersten Kontakt, bestätigte Verbindungen, Zertifikatstausch und einen falschen Hostnamen. Dafür läuft kein echtes Proxmox oder Corosync. Die folgende Matrix ist die Checkliste für eine Testinstallation mit VE 8 und 9. Im separaten VE-9.2-Labor wurden unter anderem TOTP, API-Aufträge, Snapshots, Wiederherstellungen und Offline-Migrationen getestet. VE 8 und physische Geräte sind offen. Keine Garantie vollständiger Funktionsparität.

| Bereich | App | Prüfung im Testcluster |
|---|---|---|
| Anmeldung | PAM, PVE, Realm-Auswahl, TOTP, Recovery, Yubico OTP, Zertifikatsprüfung | Erstbestätigung und Zertifikatswechsel, abgelaufenes Ticket, erneute Anmeldung, Profilwechsel |
| Cluster | Quorum, Ressourcen, HA, Replikation und Firewall-Regeln | Einzelnode, Cluster, Ausfall, eingeschränkte Rollen |
| Nodes | Status, Logs, Update-Suche, Dienste, Stromsteuerung | Berechtigungen und Fehlermeldungen, nur entbehrliche Testnodes ändern |
| QEMU und LXC | Anlegen, Steuerung, Klon, Migration, Hardware, Templates | Neue Testgäste mit lokalen und geteilten Disks, laufende und gestoppte Gäste |
| Storage | Inhalte, ISO-Upload, URL-Import | Große Datei, Abbruch, Speicher voll, Storage ohne ISO-Unterstützung |
| Sicherung | Zeitpläne, Backup, Restore, Snapshots | Testdaten zurücklesen, Rollback und Löschen nur an Testgästen |
| Terminal | ConnectBot Terminal über termproxy | nano, vim, htop, tmux, UTF-8, Strg+C, Rotation, mehrere Tabs, Netzwechsel |
| Diagnose | Lokale Vorschau, Löschen, Speichern und Teilen | Nach WLAN-Wechsel und Verbindungsfehler Zeitfolge und Datenumfang prüfen |
| Grafik | Proxmox noVNC in Android WebView | Tastatur, Maus, Zoom und Strg+Alt+Entf über noVNC-Menü |
| Weboberfläche | Originalansicht für Ceph, SDN, ACL, HA-Affinität, Firewall-Optionen und weitere Spezialfunktionen | Jede benötigte Maske gegen Desktopbrowser vergleichen, insbesondere Dialoge, Popups und Dateitransfers |

## Komponenten

Kotlin, AndroidX Compose Material 3, DataStore, OkHttp und [ConnectBot Terminal](https://github.com/connectbot/termlib). Die Weboberfläche und noVNC werden vom eigenen Proxmox-Host geladen. Für die verwendeten Schnittstellen siehe [Proxmox API Viewer](https://pve.proxmox.com/pve-docs/api-viewer/) und [Proxmox xterm.js](https://github.com/proxmox/pve-xtermjs/blob/master/xterm.js/src/main.js).
