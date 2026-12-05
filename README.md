# Chatty – dein KI-Sprachassistent für Android

Chatty hört dauerhaft auf ihren Namen, beantwortet deine Fragen mit einer KI deiner Wahl und liest die Antwort vor. Sie versteht und spricht Deutsch, Englisch, Arabisch, Türkisch und viele weitere Sprachen.

## So funktioniert Chatty

1. **Aktivierungswort (offline):** Ein kleines Sprachmodell (Vosk) läuft direkt auf dem Tablet und wartet auf „Chatty“. Bis dahin verlässt kein Ton das Gerät.
2. **Spracherkennung:** Deine Frage wird mit Whisper (über Groq, kostenlos) in Text umgewandelt. Whisper erkennt die Sprache automatisch, du kannst also mitten im Gespräch die Sprache wechseln. Alternativ geht die Google-Spracherkennung des Tablets, die aber nur eine fest eingestellte Sprache versteht.
3. **KI:** Die Frage geht an den ersten eingerichteten Anbieter. Ist er nicht erreichbar oder sein Limit erreicht, springt automatisch der nächste ein.
4. **Sprachausgabe:** Die Antwort wird Satz für Satz vorgelesen, schon während die KI noch schreibt. Die Stimme passt sich der Sprache der Antwort an.

## Funktionen

- Aktivierungswort „Chatty“ (offline, einstellbar, mit Empfindlichkeit)
- Animierter, schwebender Kreis über jeder App (wie Siri). Im Ruhezustand verschwindet er wieder und die zuvor geöffnete App ist zu sehen. Alternativ wird eine festgelegte Ruhe-App oder der Chatty-Startbildschirm angezeigt
- Schaltet bei Bedarf den Bildschirm ein, wenn Chatty gerufen wird
- Läuft im Hintergrund weiter, auch wenn eine andere App offen ist
- Unterbrechen: „Chatty“ sagen, während sie spricht
- Nachfragen ohne erneutes Aktivierungswort (Gesprächsmodus)
- Viele KI-Anbieter mit automatischem Ausweichen: Google Gemini, Groq, Mistral, OpenRouter, Ollama (eigener PC), OpenAI ChatGPT, Anthropic Claude, DeepSeek, xAI Grok und jeder OpenAI-kompatible Dienst
- Modelle direkt aus der App laden und testen
- Timer und Wecker per Sprache („Chatty, stell einen Timer auf 10 Minuten“)
- Langzeit-Gedächtnis („Chatty, merk dir, dass meine Mutter am 3. Mai Geburtstag hat“)
- Lautstärke per Sprache, „sei mal eine Stunde ruhig“, neues Gespräch per Sprache
- Gesprächsverlauf mit Fortsetzen, Kopieren und erneutem Vorlesen (Antwort antippen)
- Frage auch eintippen
- Dashboard für das Tablet: große Uhr, animierter Kreis, Gespräch daneben (Quer- und Hochformat)
- Startet nach einem Neustart automatisch
- Als Android-Standard-Assistent nutzbar (langer Druck auf Home)
- API-Schlüssel werden verschlüsselt im Android-Keystore gespeichert
- Optional eine Cloud-Stimme (OpenAI-kompatibel)

## Kosten

Chatty selbst kostet nichts. Mit dieser Kombination entstehen **keine Kosten**:

| Zweck | Anbieter | Schlüssel holen |
|---|---|---|
| KI-Antworten | Google Gemini (kostenloser Zugang) | https://aistudio.google.com/apikey |
| Spracherkennung + Ausweich-KI | Groq (kostenloser Zugang) | https://console.groq.com/keys |
| Sprachausgabe | Android-Stimme | – |

Die kostenlosen Zugänge haben Tageslimits. Für den privaten Gebrauch reichen sie normalerweise. Wird ein Limit erreicht, nimmt Chatty automatisch den nächsten Anbieter.

**Wichtig:** Ein ChatGPT-Plus- oder Claude-Pro-Abo lässt sich technisch nicht in fremden Apps verwenden. Für ChatGPT und Claude braucht man einen API-Schlüssel mit Abrechnung pro Nutzung. Beide sind in Chatty eingebaut, falls du sie nutzen möchtest.

Komplett kostenlos und privat geht es auch mit **Ollama** auf einem eigenen PC im WLAN.

## APK bauen

### Weg A: Android Studio (empfohlen)

1. Android Studio installieren: https://developer.android.com/studio
2. Den Ordner `Chatty` öffnen (*File → Open*). Android Studio lädt alles Nötige selbst.
3. Tablet per USB verbinden. Auf dem Tablet vorher die Entwickleroptionen und USB-Debugging aktivieren (*Einstellungen → Über das Tablet → 7× auf „Build-Nummer“ tippen*).
4. Oben auf ▶ *Run* klicken. Chatty wird installiert und startet.

Alternativ: *Build → Build App Bundle(s) / APK(s) → Build APK(s)*. Die Datei liegt dann unter `app/build/outputs/apk/debug/app-debug.apk` und kann aufs Tablet kopiert und installiert werden.

### Weg B: ohne etwas zu installieren (GitHub)

GitHub baut die App kostenlos für dich. Die ausführliche Anleitung für Einsteiger steht in **GITHUB-ANLEITUNG.md**.

## Ersteinrichtung auf dem Tablet

1. Chatty öffnen und das Mikrofon erlauben. Das Offline-Modell für „Chatty“ lädt automatisch (ca. 40 MB, einmalig).
2. Oben auf ⚙ → *KI-Anbieter* → *Anbieter hinzufügen* → **Google Gemini** wählen → *Kostenlosen Schlüssel holen* → Schlüssel einfügen → *Testen* → *Speichern*.
3. Genauso **Groq** hinzufügen. Groq wird automatisch auch für die Spracherkennung genutzt.
4. Auf dem Startbildschirm den Hinweisen der gelben Karte folgen: „Über anderen Apps einblenden“ erlauben (für den schwebenden Kreis und den Autostart) und die Akku-Optimierung ausschalten.
5. Optional: *Einstellungen → Anzeige → Nach dem Gespräch anzeigen* → „Eine bestimmte App“ wählen, z. B. eine Foto-App oder eine Uhr.
6. Für Arabisch und Türkisch: *Einstellungen → Sprachausgabe → ▶ العربية / ▶ Türkçe* testen. Fehlt eine Stimme, über *Stimmen installieren* in der Google-Sprachausgabe nachladen.
7. Sag: **„Chatty, wie spät ist es?“**

## Tipps

- „Chatty“ wird offline mit dem englischen Wort „chatty“ erkannt, das wie „Tschatti“ klingt. Wenn sie zu oft oder zu selten reagiert: *Einstellungen → Aktivierung → Empfindlichkeit*.
- Den Kreis antippen = sprechen ohne Aktivierungswort. Lange drücken = alles stoppen.
- Eine Antwort im Verlauf antippen = nochmal vorlesen. Lange drücken = kopieren.
- Sag „Stopp“ oder „Abbrechen“, um eine Nachfrage zu beenden.
- Samsung/Xiaomi: in den Akku-Einstellungen des Tablets Chatty zusätzlich auf „Nicht einschränken“ stellen.

## Grenzen

- Über dem Sperrbildschirm kann der schwebende Kreis nicht erscheinen. Am besten am Tablet keine Bildschirmsperre (PIN/Muster) einrichten, wenn es fest steht.
- Android zeigt beim dauerhaften Zuhören immer eine Benachrichtigung und den grünen Mikrofon-Punkt. Das ist Vorgabe von Android und lässt sich nicht abschalten.
- Ab Android 14 darf das Mikrofon nach einem Neustart erst laufen, wenn die App einmal sichtbar war. Mit der Erlaubnis „Über anderen Apps einblenden“ öffnet sich Chatty dafür selbst. Sonst kommt ein Hinweis zum Antippen.
- Die KI hat keinen Internetzugriff für aktuelle Nachrichten oder Wetter. Das wäre eine mögliche Erweiterung.
- Timer laufen in der App und überstehen einen Neustart. Läuft ein Timer ab, während Chatty beendet ist, wird er übersprungen.

## Für den Play Store

- Eigene Signatur anlegen (*Build → Generate Signed App Bundle*) statt der Debug-Signatur in `app/build.gradle.kts`.
- Datenschutzerklärung erstellen und in der Play Console die Nutzung von Mikrofon und Vordergrunddienst begründen.
- Beim Vertrieb an andere sollten Nutzer ihre eigenen Schlüssel eintragen, so wie jetzt schon vorgesehen. Dann entstehen dir keine Kosten.

## Projektaufbau

```
app/src/main/java/de/chatty/app/
  AudioEngine.kt     Mikrofon, Offline-Aktivierungswort, Sprechpausen-Erkennung
  Assistant.kt       Ablaufsteuerung, Prompt, Aktionen, Timer
  Providers.kt       KI-Anbieter (OpenAI-kompatibel + Anthropic), Streaming, Vorlagen
  Transcriber.kt     Whisper-Spracherkennung
  Speaker.kt         Sprachausgabe (Android + Cloud), Signaltöne
  SpeechText.kt      Sätze zerlegen, Sprache erkennen, Steuerbefehle
  ChattyService.kt   Vordergrund-Dienst (Hintergrundbetrieb)
  BootReceiver.kt    Autostart
  WakeModel.kt       Download des Offline-Modells
  ui/                Hauptbildschirm, schwebender Kreis (OverlayController), Einstellungen, Verlauf
```

Keine externen Bibliotheken außer Vosk, also wenig Wartungsaufwand.
