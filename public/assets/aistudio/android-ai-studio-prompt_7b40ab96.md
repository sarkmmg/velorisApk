# TeslaKey Companion — პრომპტი Google AI Studio-სთვის (Android აპი)

> ჯერ წაიკითხე „რეალური შეზღუდვები“. ქვემოთ ინგლისურ პრომპტს ჩააკოპირებ AI Studio-ში (ინგლისურზე უკეთ მუშაობს).

## რეალური შეზღუდვები (გულწრფელად)
1. **BLE გასაღები.** Tesla-ს ტელეფონ-გასაღები ღია პროტოკოლია (Vehicle Command protocol, github.com/teslamotors/vehicle-command). მესამე მხარის აპს შეუძლია საკუთარი გასაღები (key pair) დაამატოს მანქანაში: აპი ამზადებს „add key“ მოთხოვნას, მძღოლი კი მანქანაში გასაღები-ბარათს ადებს კონსოლზე და ადასტურებს. ამის შემდეგ აპი BLE-ით ხსნის/კეტავს და სხვა ბრძანებებს გზავნის. მხარდაჭერა დამოკიდებულია მანქანის მოდელზე და პროგრამულ ვერსიაზე (ძველ S/X-ზე შეიძლება არ იყოს). შეამოწმე Tesla-ს დოკუმენტაციაში.
2. **ტელემეტრია BLE-ით შეზღუდულია.** BLE-ით ძირითადად იკითხება ჩაკეტვა, კარები/ბარგაჟი და ძილის სტატუსი. ბატარეა, რეინჯი, დატენვა და საბურავები Tesla-ს Fleet API-დან მოდის (ან Teslemetry/Tessie-დან). ამიტომ აპი ტელემეტრიას ასე იღებს: **Fleet API/Teslemetry → აპი → Firebase RTDB → TeslaMedia**.
3. **OBD:** Tesla-ზე სტანდარტული ELM327 OBD-II ტელემეტრია არ მუშაობს, ამიტომ არ ვაკეთებთ.
4. **Android-ის ფონური შეზღუდვები:** BLE-ის ფონზე მუშაობისთვის საჭიროა foreground service ნოტიფიკაციით და ბატარეის ოპტიმიზაციის გამორთვა.
5. **უსაფრთხოება:** გასაღების აპი მაღალი რისკისაა. პირადი გასაღები უნდა ინახებოდეს Android Keystore-ში, გახსნა ბიომეტრიით დადასტურებით.

## პრომპტი (ჩააკოპირე AI Studio-ში)

```
Build a native Android app (Kotlin, Jetpack Compose, Material 3, minSdk 26, targetSdk 35) called "TeslaKey Companion" with dark, luxurious design (near-black background, red accent #dc2626). Provide complete project files and Gradle setup. Language of UI: Georgian (ka) with English fallback.

MODULES
1. WebShell: a fullscreen WebView that opens https://teslamedia.onrender.com (the TeslaMedia web app). Enable JavaScript, DOM storage, camera + microphone permission pass-through, file chooser, back navigation, pull-to-refresh. Handle the "share to TeslaMedia" intent (ACTION_SEND text/URL) by opening https://teslamedia.onrender.com/?title=..&text=..&url=.. (URL-encoded).
2. Vehicle BLE (Tesla Vehicle Command protocol over BLE):
   - Scan for BLE devices whose local name matches "S" + 16 hex chars + "C" (Tesla advertises "S" + first 8 bytes of SHA1(VIN) in hex + "C"). Let the user pick the car or enter the VIN (17 chars) so the app can compute the expected name.
   - GATT service 00000211-b2d1-43f0-9b88-960cebf8b91e, write characteristic 00000212-b2d1-43f0-9b88-960cebf8b91e, indicate/read characteristic 00000213-b2d1-43f0-9b88-960cebf8b91e. Messages are protobuf prefixed with a 2-byte big-endian length; fragment to MTU. VERIFY all UUIDs and message definitions against github.com/teslamotors/vehicle-command (pkg/protocol/protobuf) and say clearly in code comments where you were unsure. Do not invent protocol details: if something is not known, leave a clearly marked TODO.
   - Key enrollment flow: generate an EC P-256 key pair in Android Keystore (StrongBox if available), send the "add key to whitelist" request, then show instructions: "Tap your key card on the center console and confirm on the screen".
   - After enrollment: Lock, Unlock, open/close trunk, show lock/closure state, passive phone-key mode (auto-unlock when near, optional, off by default). Require biometric/device-credential confirmation before unlock and trunk commands.
   - Foreground service (type connectedDevice) with a persistent notification; handle Bluetooth permissions for Android 12+ (BLUETOOTH_SCAN, BLUETOOTH_CONNECT) and older.
3. Telemetry bridge:
   - Settings screen where the user pastes a Teslemetry (or Tessie) API token and vehicle ID. Poll every 60 s while the app/service is active (back off when the car is asleep; do NOT wake the car).
   - Map the data and PUT it as JSON to Firebase Realtime Database REST: {databaseUrl}/telemetry.json (user pastes the database URL) in exactly this shape:
     { "battery": 78, "rangeKm": 380, "odometerKm": 12450, "charging": {"state":"Charging","powerKw":11,"minutesToFull":42,"limit":90},
       "insideTemp": 21, "outsideTemp": 5, "locked": true, "sentry": false,
       "tires": {"fl":2.9,"fr":2.9,"rl":2.8,"rr":2.9}, "software":"2025.2.6", "updatedAt": 1733400000000 }
     (tire values in bar, rangeKm in km, temperatures in Celsius, updatedAt in epoch ms).
   - Show the same values in a Compose dashboard inside the app.
4. Security: store tokens in EncryptedSharedPreferences; never log secrets; clear all data on "Sign out".
5. Include: README with setup steps, permission rationale screens, error handling for Bluetooth off / permission denied, and unit tests for the VIN→BLE-name function and the telemetry JSON mapper.

Deliver the code file by file with paths. Prefer clear structure: ui/, ble/, telemetry/, data/.
```
