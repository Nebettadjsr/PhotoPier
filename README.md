# PhotoPier

Mit PhotoPier kannst du Fotos direkt vom Android-Handy über WLAN in einen freigegebenen Ordner auf deinem PC kopieren. Die App sucht im lokalen Netzwerk nach Computern und zeigt deren Namen an, wenn sie verfügbar sind.

**[APK herunterladen](https://raw.githubusercontent.com/Nebettadjsr/PhotoPier/v1.1.1/downloads/PhotoPier-1.1.1.apk)** · Android 8 oder neuer

## Fotos übertragen

1. Gib auf dem PC einen Ordner mit Schreibrechten frei. Verbinde Handy und PC mit demselben Heimnetz.
2. Wähle in PhotoPier den PC aus oder gib einen Netzwerkpfad wie `\\MEIN-PC\Fotos` ein. Lass das Freigabefeld leer, wenn du die verfügbaren Ordner sehen möchtest.
3. Melde dich mit Benutzername und Windows-Kennwort an. Die Windows-Hello-PIN funktioniert dafür nicht. Gastzugriff ist nur möglich, wenn der PC ihn erlaubt.
4. Öffne den Zielordner, wähle Fotos aus und bestätige den Upload. Lass die App bis zum Abschluss geöffnet. Gleichnamige Dateien erhalten eine Nummer.

Verwende PhotoPier nur in vertrauenswürdigen Netzen. Die App nutzt SMB 2/3 ohne Inhaltsverschlüsselung. Verbindungen mit Konto sind signiert, Gastverbindungen unsigniert.

## Selbst bauen

Unter Linux mit JDK 21, Android SDK 35, Build Tools 35.0.0, curl und zip die Variablen `ANDROID_HOME`, `KEYSTORE` (absoluter Pfad zum eigenen Schlüsselspeicher) und `STOREPASS` (gleiches Passwort für Speicher und Schlüssel) setzen. Dann `./build.sh` ausführen. Das Skript prüft die heruntergeladenen Bibliotheken und erstellt `PhotoPier.apk`.

[Hinweise zu den Bibliotheken und Quellcode von jcifs-ng](notices/)
