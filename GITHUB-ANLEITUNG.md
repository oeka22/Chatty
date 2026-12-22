# Chatty über GitHub bauen – Schritt für Schritt

Du brauchst nur einen PC mit Internet-Browser (am besten Chrome oder Edge). Es muss nichts installiert werden. GitHub baut die App für dich kostenlos.

## 1. ZIP-Datei entpacken
1. `Chatty.zip` mit der rechten Maustaste anklicken → **Alle extrahieren…** → **Extrahieren**.
2. Es entsteht ein Ordner `Chatty`. Darin liegen u. a. die Ordner `.github`, `app`, `gradle` und Dateien wie `README.md`.
   - Mac: Der Ordner `.github` ist im Finder versteckt. Mit **Cmd + Shift + .** (Punkt) werden versteckte Dateien sichtbar.

## 2. GitHub-Konto anlegen (einmalig)
1. https://github.com öffnen → **Sign up**.
2. E-Mail, Passwort und einen Benutzernamen eingeben, den Bestätigungscode aus der E-Mail eintippen.
3. Fragen zu Team/Interessen kannst du überspringen. Der kostenlose Tarif (**Free**) reicht.

## 3. Ein Repository (Projektordner) anlegen
1. Oben rechts auf **+** → **New repository**.
2. **Repository name:** `Chatty`
3. **Private** auswählen (wichtig, dann sieht es niemand außer dir).
4. Sonst nichts ankreuzen → unten **Create repository**.

## 4. Dateien hochladen
1. Auf der neuen, leeren Seite steht ein Satz mit dem Link **uploading an existing file** → anklicken.
2. Im Windows-Explorer den Ordner `Chatty` **öffnen** (hineingehen).
3. Mit **Strg + A** alles darin markieren. Wichtig: den *Inhalt* markieren, nicht den Ordner `Chatty` selbst.
4. Alles mit der Maus in das Browserfenster auf die Fläche **Drag files here** ziehen.
5. Warten, bis unten alle Dateien aufgelistet sind (das kann eine Minute dauern).
6. Unten auf den grünen Knopf **Commit changes** klicken.

## 5. Prüfen, ob der Ordner .github angekommen ist
In der Dateiliste deines Repositorys muss oben ein Ordner **.github** stehen.

**Falls er fehlt** (passiert manchmal beim Hochladen):
1. **Add file** → **Create new file**.
2. Als Dateinamen genau eintippen: `.github/workflows/build.yml` (durch die Schrägstriche entstehen die Ordner automatisch).
3. In das große Textfeld diesen Inhalt einfügen:

```yaml
name: Chatty APK bauen

on:
  push:
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: android-actions/setup-android@v3
      - uses: gradle/actions/setup-gradle@v4
      - name: APK bauen
        run: |
          chmod +x gradlew
          ./gradlew --no-daemon assembleDebug
      - uses: actions/upload-artifact@v4
        with:
          name: Chatty-APK
          path: app/build/outputs/apk/debug/*.apk
```

4. Oben rechts **Commit changes…** → nochmal **Commit changes**.

## 6. App bauen lassen
1. Oben im Repository auf den Reiter **Actions** klicken.
2. Falls ein grüner Knopf **I understand my workflows, go ahead and enable them** erscheint → anklicken.
3. Du siehst einen Eintrag **Chatty APK bauen** mit einem gelben, sich drehenden Kreis. Der Bau dauert ca. 5–10 Minuten.
   - Steht dort nichts: links auf **Chatty APK bauen** klicken → rechts **Run workflow** → grüner Knopf **Run workflow**.
4. Wenn der Kreis zu einem **grünen Haken** wird, ist die App fertig.
   - Ein **rotes X** bedeutet einen Fehler: auf den Eintrag klicken, dann auf **build**, und mir den roten Text kopieren oder einen Screenshot schicken.

## 7. APK herunterladen
1. Auf den Eintrag mit dem grünen Haken klicken.
2. Ganz unten bei **Artifacts** auf **Chatty-APK** klicken. Eine ZIP-Datei wird heruntergeladen.
3. Die ZIP entpacken. Darin liegt `app-debug.apk` – das ist die App.

## 8. Auf das Tablet bringen
Eine Möglichkeit genügt:
- **USB-Kabel:** Tablet anschließen, auf dem Tablet „Dateiübertragung“ wählen, die APK in den Ordner **Download** kopieren.
- **Google Drive:** APK auf drive.google.com hochladen, auf dem Tablet in der Drive-App öffnen und herunterladen.
- **Direkt am Tablet:** github.com im Chrome des Tablets öffnen, anmelden, Schritt 7 dort machen und die ZIP mit der App **Dateien** entpacken.

## 9. Installieren
1. Auf dem Tablet die App **Dateien** öffnen → **Downloads** → `app-debug.apk` antippen.
2. Android meldet „Aus Sicherheitsgründen …“ → **Einstellungen** → **Dieser Quelle vertrauen / Zulassen** einschalten → zurück.
3. **Installieren** antippen.
4. Falls Google Play Protect warnt („Unbekannte App“): **Weitere Details** → **Trotzdem installieren**. Das ist normal, weil die App nicht aus dem Play Store kommt.
5. **Öffnen** – fertig. Weiter geht es in der `README.md` unter „Ersteinrichtung auf dem Tablet“.

## Später: eine neue Version einspielen
Neue Versionen entstehen automatisch: Claude lädt die Änderung hoch, GitHub baut die App, übernimmt die Änderung bei Erfolg und veröffentlicht die neue APK.

1. Auf dem Tablet diesen Link öffnen: https://github.com/oeka22/Chatty/releases/latest/download/Chatty.apk
2. Die heruntergeladene Datei antippen → **Installieren**.
3. Die neue Version installiert sich einfach über die alte, Einstellungen und Schlüssel bleiben erhalten.

Du kannst Dateien weiterhin selbst über **Add file → Upload files** hochladen. Auch dann wird automatisch gebaut und veröffentlicht.
