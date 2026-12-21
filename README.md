# MADOL Smart Touring V4.3 — Hybrid Intercom (alpha)

Hands-free Android/iOS intercom with two manually selected modes, 20+ riders (software cap 64), optional GPS, Captain and Sweeper. **Internet mode** works across cities with an internet-reachable relay. **Local mode** uses the Android host on a shared Wi-Fi network without internet. Both modes require all riders in a room to use the same V4 protocol and password; V3 cannot join V4. Local and remote rooms are not bridged; no automatic mode handover or multi-hop mesh yet. 2 km GPS radar is not a radio-range guarantee. Not emergency communications equipment.

## Android install
GitHub Actions → Build MADOL Android APK → latest successful V4 run → Artifacts → MADOL-Smart-Touring-V4.3-APK. Extract the APK and install. The debug signature may change between CI runs; uninstall the older debug app if Android refuses to update (this removes its local preferences). V4 alpha, not production-signed. Source compilation does not prove real-device microphone, Bluetooth, screen-off or WAN performance.

## iPhone
Native SwiftUI client. On macOS: `cd ios && xcodegen generate`, select Apple developer Team and a unique bundle ID in Xcode. TestFlight requires signing and Apple Developer Program. Simulator build is unsigned and not installable on iPhone.

## Local mode
Create a Wi-Fi network without client isolation (AP must support the desired number of clients). Android: enter name, strong room password, optional GPS, choose BUAT HOST WI-FI. Other riders join the local IP shown on the host with Internet relay unchecked. No mobile data needed for communication. The Android host is a single point of failure.

## Internet mode — deploy before use
Use a Linux VPS with a public IPv4 or DNS name and inbound UDP 47320. GitHub Actions is only a build service, not the relay. A single relay instance supports one private group. Do not expose it as a public service; set a unique high-entropy ASCII password, share only with members, restrict ingress where feasible, rotate password if compromised. This prototype does not implement per-user auth, replay defense, abuse prevention, or forward secrecy; it is not security-audited.

With Docker Engine and Docker Compose installed, clone the repository:
```sh
git clone https://github.com/Jofano25/MADOL-Smart-Touring.git
cd MADOL-Smart-Touring/relay
umask 077
printf 'MADOL_ROOM_PASSWORD=%s\n' "$(openssl rand -hex 24)" > .env
docker compose up -d --build
docker compose logs --tail=30
```
Allow UDP 47320 in the VPS firewall/security group, only for intended clients if feasible. Check public reachability from another network. Do not commit or disclose .env. To stop: `docker compose down`. Rotate the room secret and recreate the container when needed. No recordings saved; relay decrypts to mix audio, so this is not end-to-end encrypted against the relay operator.

Each rider opens the V4 app, checks Internet relay, enters the relay domain/IP (without https://) and UDP destination port, same random password, name/role and optional GPS. Join hands-free. Pair helmet headset before riding. All riders can be on different Wi-Fi/mobile networks. Switching modes requires leaving and rejoining; reconnection after network changes is not guaranteed. If neither Internet nor shared local Wi-Fi is reachable, intercom cannot work.

## Bandwidth
G.711 mu-law at 8 kHz, 160 bytes per 20 ms instead of 640-byte raw PCM; a 75% audio payload reduction versus V3. Continuous full-duplex IP+UDP+encrypted packet estimate about 84 MB/hour per rider before status traffic, network overhead and carrier accounting; not a measured mobile-data guarantee. Muted uplink sends no audio frames. Narrowband speech quality; Opus/VAD and seamless fallback are future improvements.

## Test
Run the core test:
```sh
mkdir -p out
javac -d out android/app/src/main/java/com/madol/touring/{Wire,Hub,ServerEndpoint}.java tests/HubTest.java tests/ServerEndpointTest.java relay/RelayMain.java
java -ea -cp out com.madol.touring.HubTest
java -ea -cp out com.madol.touring.ServerEndpointTest
```
This is a loopback test for 20 clients, mix-minus, codec and tamper rejection; not 20 physical devices or WAN field tests. Set up and test before riding; avoid screen interaction in traffic.

## Android V4.3 setup screen
Choose Offline • Buat host, Offline • Gabung host, or Online • Gabung server. Only relevant buttons and fields are displayed. Host: enable hotspot or shared Wi-Fi first, enter name and room password (4+ characters), tap BUAT HOST WI-FI, then share the correct hotspot interface IP and password. Join: connect to the host Wi-Fi first, enter that IP and matching password, tap GABUNG HOST WI-FI. Online: select a server preset or manual address and enter a strong password (4+ printable ASCII characters; 20+ random characters strongly recommended), tap GABUNG SERVER. Local IP list may contain multiple interfaces; choose the one reachable by your riders. Android 4.3 uses the same V4 wire protocol as the iOS client and relay. System bar and keyboard insets are handled on Android 11+; real device layout verification is still required.

## Password minimum (V4.3)
Minimum 4 characters, maximum 128. A four-character PIN is suitable only for a trusted, isolated test network, not a public Internet relay. Short shared passwords allow offline guessing from captured encrypted traffic and may expose audio and GPS. Keep the generated long random password for public relay deployments; the example configuration intentionally remains strong. All clients must enter the same exact password. No wire protocol change.

## V4.3 — saved server selector (Android and iOS)
For relay mode, select **Server Kantor (LAN)** (192.168.10.186, UDP 47320), **Server Internet** (enter your public host privately on the device, default external UDP port 47321), or **Alamat Manual** (any valid IPv4/DNS host and UDP port 1–65535, default 47320). Internet and Manual addresses and ports are saved separately on each device when joining; passwords are not saved. The public office endpoint is intentionally omitted from this public repository. Existing offline host/join modes still use UDP 47320. The unchanged V4.2 relay can be used with V4.3 clients if the authorized router translates external UDP 47321 to the relay's internal UDP 47320. This app does not configure the router. Do not expose a production LAN/server; use an isolated, authorized relay and a strong random group secret. The four-character minimum is only intended for isolated LAN tests. No change to the V4 wire format. Reconnect after network changes remains unverified.


## V4.5 preview (Android) — auto reconnect and backup Wi-Fi
- Offline host/join: prepare a shared Wi-Fi or hotspot with client isolation disabled, use the same host IP and password. If the network drops, the same foreground intercom session tries again without a new room. The rider UDP socket is explicitly bound to Wi-Fi/Ethernet, not cellular data. No relay is contacted in Offline mode.
- AUTO: exactly one Android device selects AUTO and checks **HP ini menjadi host Wi-Fi cadangan**. Turn on its hotspot or use shared Wi-Fi before leaving. Others use AUTO without checking host, connect to this same Wi-Fi, enter the reachable host IPv4, choose the relay and use its identical long group password. Keep the existing UDP port settings. A host runs a single local hub and bridges its mix-minus audio with the remote relay while both links are available. Never enable two backup hosts in the same relay room (audio loop risk).
- Clients prefer Internet, switch to an available local path after loss of authenticated audio mix (3 seconds freshness plus polling), and switch back after 10 seconds of continuous remote availability when local remains available. Both sockets probe with HELLO; AUTO may consume data while mobile data is enabled. To use absolutely zero mobile data turn off mobile data and/or choose Offline mode. Reconnection requires Wi-Fi to be in range and joined, with the same local IP. The app cannot silently turn on or force Wi-Fi association on every phone. If neither path exists, voice stops until one returns. This is not multi-hop or a 2 km radio-range guarantee.
- One session UUID and microphone state are retained while the foreground service runs. The backup host bridges audio, not complete rider roster synchronization across networks. Test with phones stationary first, including data off, Wi-Fi loss and restoration, and split coverage. No field verification yet. iOS still uses the V4.3 client, with manual modes; Android is the V4.5 preview.
- The branch's GitHub Actions build runs the existing core tests and the transport selector test. Debug APK is named MADOL-Smart-Touring-V4.5.apk if the build succeeds.
