# MADOL Smart Touring V3 — native alpha

Native offline touring intercom for Android and iPhone. Android hosts the UDP mix-minus audio room; up to 64 peers in software, target 20. Hands-free, no PTT, optional GPS radar, Captain and Sweeper roles. No mobile data needed on a working local Wi-Fi network. 2 km radar is not a guarantee of radio coverage. Do not rely on this alpha as your sole safety communication channel.

## Android
GitHub Actions → Build MADOL Android APK → successful run → Artifacts → MADOL-Smart-Touring-V3-APK. Extract and install the debug-signed APK. Debug signing may change between CI runs. Locally: JDK 17, Gradle 8.9, Android SDK 35 and build-tools 35.0.0; run `gradle -p android assembleDebug`.

## iPhone
Native SwiftUI client, not an iOS host. On macOS use `cd ios && xcodegen generate`, compile in Xcode and select your Apple developer Team and unique bundle ID. Simulator build is unsigned, not an installable IPA. TestFlight requires Apple Developer Program and App Store Connect signing.

## Use
Create a local Wi-Fi network with a capable hotspot/AP, without client isolation. Open the app on Android host, choose name and role, enter a strong random shared password (12–128 characters, recommend 20+ random ASCII), optionally enable GPS and create host. Clients connect to the same Wi-Fi and join host IP and password. UDP port 47320. Pair Bluetooth helmet headset before joining. Microphone is active after permission; mute optional. GPS is optional; distances are straight-line, not road routes. Set up before riding. Stop audio and location with KELUAR INTERCOM.

## Limits
16 kHz mono PCM, 20 ms frames, AES-256-GCM with group-shared PBKDF2 key; not an audited protocol, no per-user authentication, replay defense or forward secrecy. No mesh/multi-hop, automatic host discovery or guaranteed delivery; Android host is a single point of failure. Actual hotspot client limits and range vary. No recordings saved. Real phone, Bluetooth, screen-off audio and field performance must be tested. iOS reconnect may require rejoining.

## Testing
Java UDP core test verifies 20 registered loopback clients, one rider received by 19 other clients, mix-minus arithmetic and tamper rejection. This does not prove 20 simultaneous microphones or 2 km voice coverage. Android/iOS integration builds and physical tests pending.
