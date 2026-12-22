# Chatty

Android-Sprachassistent (Kotlin, reine Framework-Views, kein AndroidX/Compose). Funktionen und Einrichtung: `README.md`.
Der Besitzer ist kein Entwickler: auf Deutsch und ohne Fachbegriffe antworten.

## Änderungen ausliefern

1. Auf einem eigenen Branch arbeiten, pushen und einen Pull Request gegen `main` öffnen.
2. `.github/workflows/build.yml` baut die APK, mergt bei Erfolg automatisch und veröffentlicht sie als neuestes Release.
3. Fester Download-Link: https://github.com/oeka22/Chatty/releases/latest/download/Chatty.apk

- Ein offener Pull Request geht ohne weitere Rückfrage live. Was noch nicht live gehen soll, als Entwurf (Draft) öffnen.
- Schlägt der Bau fehl, wird nichts gemergt oder veröffentlicht.
- Ein direkter Push auf `main` (auch „Upload files“ im Browser) veröffentlicht ebenfalls.

## Bauen

Java 17, Gradle 8.11.1: `gradle assembleDebug`. Der Wrapper wird im Workflow absichtlich nicht benutzt.
Das Repository ist öffentlich: keine API-Schlüssel oder andere Geheimnisse einchecken.
`app/chatty.jks` nicht austauschen, sonst lassen sich Updates nicht über die installierte App installieren.
