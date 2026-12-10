# Rosenweg Uhr und die Google-Play-Richtlinien

Stand: 10.12.2026. Regel (Stefan): alles muss die Prüfung von Google Play bestehen. Heute gibt es
die Uhr noch nicht im Play Store (siehe [anleitung.md](anleitung.md)); diese Liste ist die Vorlage für
den Tag, an dem sie dort erscheint, und für jede Änderung an Berechtigungen.

Geprüft am 10.12.2026 an den offiziellen Seiten (nicht aus dem Gedächtnis):

- Typen von Vordergrund-Diensten: <https://developer.android.com/develop/background-work/services/fgs/service-types>
- Start aus dem Hintergrund: <https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start>
- Play-Erklärung der Vordergrund-Dienste: <https://support.google.com/googleplay/android-developer/answer/13392821>
- Wecker (`USE_EXACT_ALARM`): <https://developer.android.com/develop/background-work/services/alarms/schedule>
- Vollbild-Benachrichtigungen ab Android 14: <https://source.android.com/docs/core/permissions/fsi-limits>
- `REQUEST_INSTALL_PACKAGES`: <https://support.google.com/googleplay/android-developer/answer/12085295>

Vor dem Einreichen die Seiten erneut lesen; Google ändert sie (z. B. fällt am 27.01.2027 Geofencing
als erlaubter Zweck von Vordergrund-Diensten weg – betrifft die Uhr nicht).

## Wo erklärt wird

Play Console → *Richtlinien → App-Inhalte*:

- **Vordergrunddienste** – je Typ: Beschreibung der Funktion, Folgen, wenn das System sie aufschiebt
  oder unterbricht, ein Video, das zeigt, wie die Person sie auslöst, und der Anwendungsfall.
- **Berechtigungen (Erklärungsformular)** – für eingeschränkte Berechtigungen (hier:
  `REQUEST_INSTALL_PACKAGES`, siehe unten).
- **Datensicherheit** – App-Daten (Wecker, Weltuhren, Timer) gehen an den Rosenweg-Server.

## Vordergrund-Dienste

Alle vier haben den Typ `specialUse`. `FOREGROUND_SERVICE` und `FOREGROUND_SERVICE_SPECIAL_USE`
sind normale Berechtigungen (bei der Installation erteilt). Google: *„Covers any valid foreground
service use cases that aren't covered by the other foreground service types“*; die Begründung
steht im Manifest (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`) und wird in der Play Console geprüft.

### AlarmService, TimerService, StopwatchService (aus Fossify Clock)

| | |
|---|---|
| Warum kein anderer Typ | Kein Typ für „Wecker klingelt“, „Timer läuft“, „Stoppuhr läuft“; `shortService` endet nach etwa 3 min. |
| Subtype im Manifest | „Used to notify the user that alarms/timers/stopwatch are running“ |
| Erklärung (Play Console, Englisch) | *Alarm, timer and stopwatch: while an alarm rings or a timer/stopwatch started by the user runs with the app closed, a foreground service keeps the countdown exact and shows its state in a notification with stop/pause buttons.* |
| Folgen bei Unterbrechung | *The alarm would not ring or the timer would end late or not at all; the user would miss the alarm.* |
| Video | Wecker stellen, App schliessen, Wecker klingelt mit Vollbild; Timer starten, App schliessen, Benachrichtigung mit Restzeit. |

### ZustellungDienst (commons-rosenweg `zustellung`, neu)

| | |
|---|---|
| Was | Eigene Verbindung (MQTT über WebSocket/TLS) zum Rosenweg-Server, **nur** solange FCM nicht zustellen kann: keine Google-Play-Dienste, kein FCM-Token bzw. nicht beim Server angemeldet, Netz ohne geprüftes Internet aber Rosenweg-Server erreichbar, Krisenmodus, oder die Person hat „Immer eigene Verbindung“ gewählt. Endet von selbst, sobald FCM wieder geht. |
| Warum `specialUse` | `remoteMessaging` ist laut Google für *„Transfer text messages from one device to another“* – die Uhr überträgt keine Textnachrichten. `dataSync` darf ab Android 15 nicht aus `BOOT_COMPLETED` starten und hat ein Zeitlimit; `connectedDevice` ist für externe Geräte. |
| Subtype im Manifest | *Fallback delivery of sync notifications from the app's own self-hosted server over a persistent MQTT connection. Runs only while Firebase Cloud Messaging cannot deliver (no Google Play services, no FCM token, local network without internet, or crisis mode) and stops as soon as FCM works again. A notification is shown the whole time and it shows why in the app settings.* |
| Erklärung (Play Console, Englisch) | *Rosenweg Clock keeps alarms, world clocks and timers of a person identical on all their devices. Changes are announced by our own server through Firebase Cloud Messaging. When FCM cannot deliver – devices without Google Play services, no FCM token, or the residential network's crisis mode where only the local network works – the app keeps a single low-bandwidth MQTT connection to the same self-hosted server in a foreground service, so that an alarm changed on another device still arrives before it rings. The service is user-perceptible: a permanent notification states "Eigene Verbindung zum Rosenweg", and Settings → Zustellung shows the current path and reason. It stops automatically as soon as FCM works again.* |
| Folgen bei Unterbrechung | *A change made on another device (e.g. a deleted or moved alarm) arrives only when the app is opened next; the old alarm could ring or a new one could be missed.* |
| Wahrnehmbar | dauerhafte, leise Benachrichtigung „Eigene Verbindung zum Rosenweg“; Einstellungen → Rosenweg → *Zustellung* zeigt „Zustellung: eigene Verbindung (Grund)“. |
| Start | Nur wenn die Regel es verlangt. Aus dem Hintergrund nur, wo Android es erlaubt (App sichtbar, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`); sonst eine Benachrichtigung „Eigene Verbindung nötig“, die erst ein Tippen startet. Keine Ausnahme von der Akku-Optimierung, keine genauen Wecker dafür. |
| Video | Gerät ohne Google-Play-Dienste (oder WLAN ohne Internet): Uhr anmelden → Benachrichtigung „Eigene Verbindung zum Rosenweg“ erscheint, Einstellungen → Zustellung zeigt den Grund; auf einem zweiten Gerät einen Wecker ändern → er erscheint sofort; WLAN mit Internet → nach 3 min verschwindet die Benachrichtigung („Zustellung: FCM“). |

## Weitere sensible Berechtigungen

| Berechtigung | Woher | Wofür | Play |
|---|---|---|---|
| `USE_EXACT_ALARM` | Fossify | Wecker zur genauen Zeit (Kernfunktion einer Wecker-App). | Nur für Apps, deren Kernfunktion genaue Wecker sind (*„such as for an alarm clock app or a calendar app“*); bei der Einreichung angeben, dass die Uhr eine Wecker-App ist. `SCHEDULE_EXACT_ALARM` nur bis API 32. |
| `USE_FULL_SCREEN_INTENT` | Fossify | Klingelnder Wecker als Vollbild über dem Sperrbildschirm. | Ab Android 14 nur für Anruf- und Wecker-Apps; Play entzieht sie sonst bei der Installation. Die Uhr ist eine Wecker-App: in der Play Console (App-Inhalte → Vollbild-Intent) „Wecker“ wählen. |
| `SYSTEM_ALERT_WINDOW` | Fossify | Wecker über anderen Apps anzeigen (Einstellung). | Keine Erklärung nötig; vom Nutzer in den Systemeinstellungen zu erteilen. |
| `POST_NOTIFICATIONS` | Fossify, Updater, Zustellung | Wecker, Timer, Hinweise der Zustellung. | Laufzeit-Abfrage, keine Erklärung. |
| `RECEIVE_BOOT_COMPLETED` | Fossify, Zustellung | Wecker nach dem Neustart neu stellen; eigene Verbindung wieder aufnehmen, wenn sie gilt. | Normal. |
| `WAKE_LOCK`, `VIBRATE`, `SET_ALARM` | Fossify | Wecker. | Normal. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | cloud, Zustellung, Firebase | Abgleich, Push, eigene Verbindung, Netzprüfung (`NET_CAPABILITY_VALIDATED`). | Normal; Datensicherheit ausfüllen. |
| `CAMERA` (optional) | cloud (Anmeldeschirm) | QR-Code zum Anmelden scannen, erst beim Tippen gefragt. | Laufzeit-Abfrage; Kamera nicht als Pflicht-Hardware. |
| `NFC` | cloud (Anmeldeschirm) | Rosenweg-Karte zum Anmelden ans Handy halten. | Normal. |
| `com.google.android.c2dm.permission.RECEIVE` | Firebase Messaging | FCM empfangen. | Normal. |
| `org.fossify.android.permission.WRITE_GLOBAL_SETTINGS` | Fossify Commons | Gemeinsame Fossify-Einstellungen. | Eigene Berechtigung, keine Erklärung. |
| `ch.rosenweg4303.permission.ANLAGE` | eigene | Geteilte Telefone (Rosenweg Gerät), nur Rosenweg-Signatur. | Eigene Signatur-Berechtigung, keine Erklärung. |
| `REQUEST_INSTALL_PACKAGES` | **Rosenweg Updater** | Rosenweg-Apps aus dem Katalog der Anlage installieren/aktualisieren. | **Nicht Play-tauglich.** Erlaubt nur, wenn Installieren von Paketen Kernfunktion ist; Google will ausdrücklich keine Apps, die sich *„using any method other than Google Play's update mechanism“* selbst aktualisieren. In der Play-Fassung (`gplay`) weg, siehe unten. |

## Play-Fassung (Flavor `gplay`)

Seit 1.10.2 baut die CI beim Release neben der APK (`foss`, Rosenweg /apps) ein AAB aus dem Flavor
`gplay` (Rosenweg/Website `android-release.yml`, `play: true`) und lädt es als Entwurf in die Spur
*Interner Test* (nur wenn die App in der Play Console schon besteht, sonst nur Warnung + Artefakt
`<repo>-play`). Die Play-Fassung:

- enthält den **Rosenweg Updater nicht** (`app/build.gradle.kts`: Modul `ch.rosenweg4303:updater`
  für alle `gplay`-Konfigurationen ausgeschlossen), also kein `REQUEST_INSTALL_PACKAGES`, keine
  Update-Seite, keine `<queries>` auf die anderen Rosenweg-Apps. `app/src/gplay/AndroidManifest.xml`
  entfernt das Recht zusätzlich mit `tools:node="remove"`.
- ruft den Updater nicht auf: `rosenweg/UpdaterBruecke.kt` gibt es zweimal (`src/foss`, `src/gplay`),
  die Play-Fassung abonniert das Push-Thema `apps-katalog` nicht.
- hat `BuildConfig.ROSENWEG_PLAY = true` und die Fossify-Schalter des Flavors `gplay`
  (`show_donate_in_about=false`, `is_google_play_build=true`).
- wird mit dem Rosenweg-Schlüssel signiert (Upload-Schlüssel). Bei *Play App Signing* den
  Rosenweg-Schlüssel hochladen (PEPK), nicht den Google-Schlüssel: sonst gehen `ANLAGE`, die
  Anmeldung über Rosenweg Gerät und der Wechsel zwischen APK und Play nicht.

Bleibt in der Play-Fassung und braucht Angaben in der Play Console (*Richtlinien → App-Inhalte*):

1. **Genaue Wecker** (`USE_EXACT_ALARM`): Kernfunktion „Wecker“.
2. **Vollbild-Intent** (`USE_FULL_SCREEN_INTENT`): „Wecker“.
3. **Vordergrunddienste** `specialUse` (AlarmService, TimerService, StopwatchService,
   ZustellungDienst): Texte und Videos siehe oben.
4. **Datensicherheit**: Rosenweg-Server (eigene Daten der Person), Firebase (FCM-Token).

Noch offen: Videos für die Vordergrunddienste aufnehmen; App in der Play Console anlegen und den
ersten Upload von Hand machen (Artefakt `clock-rosenweg-play` des Release-Laufs).
