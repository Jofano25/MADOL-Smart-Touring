import SwiftUI
import Foundation
import Network
import AVFoundation
import CoreLocation
import CryptoKit
import CommonCrypto

struct Rider: Identifiable {
    let id: UUID
    let name: String
    let role: String
    let muted: Bool
    let location: CLLocation?
    let seen: Date
}

final class Tour: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published var name = ""
    @Published var host = ""
    @Published var serverChoice = min(2,max(0,UserDefaults.standard.integer(forKey: "serverChoice")))
    @Published var internetHost = UserDefaults.standard.string(forKey: "internetHost") ?? ""
    @Published var internetPort = UserDefaults.standard.string(forKey: "internetPort") ?? "47321"
    @Published var manualHost = UserDefaults.standard.string(forKey: "manualHost") ?? ""
    @Published var manualPort = UserDefaults.standard.string(forKey: "manualPort") ?? "47320"
    @Published var password = ""
    @Published var role = "Rider"
    @Published var shareGPS = false
    @Published var internetMode = false
    @Published var muted = false
    @Published var active = false
    @Published var status = "Belum terhubung"
    @Published var riders: [UUID:Rider] = [:]
    @Published var position: CLLocation?
    let id = UUID()
    private var key: SymmetricKey?
    private var connection: NWConnection?
    private var timer: Timer?
    private var lastMix = Date.distantPast
    private let audio = AVAudioEngine()
    private let player = AVAudioPlayerNode()
    private let gps = CLLocationManager()
    private let work = DispatchQueue(label: "madol.udp")
    private let pcm = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true)!
    private let playback = AVAudioFormat(standardFormatWithSampleRate: 16000, channels: 1)!
    private var queued = 0
    private var generation = UUID()
    private var tapInstalled = false
    override init() { super.init(); gps.delegate = self; gps.desiredAccuracy = kCLLocationAccuracyBest; audio.attach(player); audio.connect(player, to: audio.mainMixerNode, format: playback) }
    private func derive(_ pass: String) -> SymmetricKey? {
        let p = Array(pass.utf8), salt = Array("MADOL-v4-hybrid-audio".utf8)
        var out = [UInt8](repeating: 0, count: 32)
        let result = p.withUnsafeBytes { pb in salt.withUnsafeBytes { sb in out.withUnsafeMutableBytes { ob in
            CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2), pb.baseAddress!.assumingMemoryBound(to: Int8.self), p.count, sb.baseAddress!.assumingMemoryBound(to: UInt8.self), salt.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), 120000, ob.baseAddress!.assumingMemoryBound(to: UInt8.self), 32)
        } } }
        return result == kCCSuccess ? SymmetricKey(data: out) : nil
    }
    private func privateIP(_ ip: String) -> Bool {
        let p = ip.split(separator: ".").compactMap { UInt8($0) }; guard p.count == 4 else { return false }
        return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && (16...31).contains(p[1])) || (p[0] == 169 && p[1] == 254)
    }
    private func endpoint() -> (String, UInt16)? {
        if !internetMode { let ip = host.trimmingCharacters(in: .whitespacesAndNewlines); return privateIP(ip) ? (ip,47320) : nil }
        let h = (serverChoice == 0 ? "192.168.10.186" : serverChoice == 1 ? internetHost : manualHost).trimmingCharacters(in: .whitespacesAndNewlines)
        let p = (serverChoice == 0 ? "47320" : serverChoice == 1 ? internetPort : manualPort).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !h.isEmpty, h.count <= 253, h.range(of: "^[A-Za-z0-9.-]+$", options: .regularExpression) != nil,
              p.range(of: "^[0-9]{1,5}$", options: .regularExpression) != nil, let port = UInt16(p), port > 0 else { return nil }
        let labels = h.split(separator: ".", omittingEmptySubsequences: false)
        guard labels.allSatisfy({ !$0.isEmpty && $0.count <= 63 && !$0.hasPrefix("-") && !$0.hasSuffix("-") }) else { return nil }
        if h.range(of: "^[0-9.]+$", options: .regularExpression) != nil {
            guard labels.count == 4, labels.allSatisfy({ $0.count <= 3 && UInt8($0) != nil }) else { return nil }
        }
        return (h,port)
    }
    private func saveServer(_ address: String, _ port: UInt16) {
        guard internetMode else { return }
        let prefs = UserDefaults.standard
        prefs.set(serverChoice, forKey: "serverChoice")
        if serverChoice == 1 { prefs.set(address, forKey: "internetHost"); prefs.set(String(port), forKey: "internetPort") }
        if serverChoice == 2 { prefs.set(address, forKey: "manualHost"); prefs.set(String(port), forKey: "manualPort") }
    }
    private func encodeVoice(_ data: Data) -> Data {
        let raw = Array(data); var result = Data()
        func sample(_ i: Int) -> Int { Int(Int16(bitPattern: UInt16(raw[i]) | UInt16(raw[i+1]) << 8)) }
        for i in stride(from: 0, to: 640, by: 4) {
            let v = (sample(i) + sample(i+2))/2
            let sign = v < 0 ? 128 : 0, mag = min(32635, abs(v))+132
            var exponent = 7; var mask = 0x4000
            while exponent > 0 && (mag & mask) == 0 { exponent -= 1; mask >>= 1 }
            result.append(UInt8((~(sign | (exponent << 4) | ((mag >> (exponent+3)) & 15))) & 255))
        }
        return result
    }
    private func decodeVoice(_ b: UInt8) -> Float {
        let u = Int(~b), v = (((u & 15) << 3) + 132) << ((u >> 4) & 7)
        return Float((u & 128) != 0 ? 132-v : v-132)/32768
    }
    func join() {
        guard !active, !name.trimmingCharacters(in: .whitespaces).isEmpty, name.count <= 40, password.count >= 4, password.count <= 128, let target = endpoint(), (!internetMode || password.utf8.allSatisfy { (33...126).contains($0) }) else { status = "Periksa nama, IP/domain, port UDP dan password (min. 4 karakter, Internet: ASCII)"; return }
        let request = UUID(); generation = request
        AVAudioSession.sharedInstance().requestRecordPermission { [weak self] ok in DispatchQueue.main.async {
            guard let self = self, self.generation == request else { return }
            if ok { self.start(target.0, target.1) } else { self.status = "Izin mikrofon diperlukan" }
        } }
    }
    private func start(_ address: String, _ port: UInt16) {
        guard let k = derive(password), let udpPort = NWEndpoint.Port(rawValue: port) else { status = "Gagal membuat kunci atau port tidak valid"; return }
        saveServer(address,port)
        key = k; muted = false; lastMix = .distantPast; queued = 0; active = true
        let c = NWConnection(host: NWEndpoint.Host(address), port: udpPort, using: .udp); connection = c
        let g = generation
        c.stateUpdateHandler = { [weak self] st in DispatchQueue.main.async {
            guard let self = self, self.active, self.generation == g else { return }
            if case .failed(let e) = st { self.status = "Jaringan gagal: \(e.localizedDescription)" }
        } }
        c.start(queue: work); receive(c, g)
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetooth, .defaultToSpeaker])
            try session.setPreferredSampleRate(48000); try session.setActive(true)
            let input = audio.inputNode
            try? input.setVoiceProcessingEnabled(true)
            let fmt = input.outputFormat(forBus: 0)
            guard fmt.sampleRate > 0, fmt.channelCount > 0, let converter = AVAudioConverter(from: fmt, to: pcm) else { throw NSError(domain: "Audio", code: 1, userInfo: [NSLocalizedDescriptionKey:"Format mikrofon tidak tersedia"]) }
            // Input tap runs on the audio thread. Keep conversion state local to that tap.
            var pending = Data()
            input.installTap(onBus: 0, bufferSize: 960, format: fmt) { [weak self] buf, _ in
                guard let self = self else { return }
                let capacity = AVAudioFrameCount(ceil(Double(buf.frameLength) * 16000 / fmt.sampleRate) + 64)
                guard let converted = AVAudioPCMBuffer(pcmFormat: self.pcm, frameCapacity: capacity) else { return }
                var supplied = false; var error: NSError?
                let result = converter.convert(to: converted, error: &error) { _, s in
                    if supplied { s.pointee = .noDataNow; return nil }; supplied = true; s.pointee = .haveData; return buf
                }
                if result == .error || converted.frameLength == 0 { return }
                guard let ptr = converted.int16ChannelData?[0] else { return }
                pending.append(Data(bytes: ptr, count: Int(converted.frameLength) * 2))
                while pending.count >= 640 {
                    let frame = Data(pending.prefix(640)); pending.removeFirst(640)
                    DispatchQueue.main.async { [weak self] in guard let self = self, self.active, self.generation == g, !self.muted else { return }; self.send(2, self.encodeVoice(frame)) }
                }
            }; tapInstalled = true
            audio.prepare(); try audio.start(); player.play()
        } catch { stop(); status = "Audio gagal: \(error.localizedDescription)"; return }
        if shareGPS { gps.requestWhenInUseAuthorization(); gps.startUpdatingLocation() }
        status = "Menghubungkan…"
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.heartbeat() }
        heartbeat()
    }
    private func send(_ type: UInt8, _ data: Data) {
        guard let key = key, let c = connection else { return }
        var u = id.uuid; var payload = Data([type]); withUnsafeBytes(of: &u) { payload.append(contentsOf: $0) }; payload.append(data)
        guard let enc = try? AES.GCM.seal(payload, using: key), let packet = enc.combined else { return }
        c.send(content: packet, completion: .contentProcessed { _ in })
    }
    private func heartbeat() {
        guard active else { return }
        var j: [String:Any] = ["name":name,"role":role,"muted":muted]
        if shareGPS, let l = position, abs(l.timestamp.timeIntervalSinceNow) < 15 { j["lat"] = l.coordinate.latitude; j["lon"] = l.coordinate.longitude; j["acc"] = l.horizontalAccuracy }
        if let b = try? JSONSerialization.data(withJSONObject: j) { send(1,b) }
        status = Date().timeIntervalSince(lastMix) < 2.5 ? (internetMode ? "INTERNET • Hands-free" : "WI-FI LOKAL • Hands-free") : "Koneksi terputus / menyambung ulang"
        riders = riders.filter { Date().timeIntervalSince($0.value.seen) < 20 }
    }
    private func receive(_ c: NWConnection, _ g: UUID) {
        c.receiveMessage { [weak self] data, _, _, error in
            guard let self = self else { return }
            DispatchQueue.main.async { [weak self] in guard let self = self, self.active, self.generation == g else { return }; if let data = data { self.handle(data) } }
            if error == nil { self.receive(c, g) }
        }
    }
    private func handle(_ d: Data) {
        guard d.count >= 45, let k = key, let sealed = try? AES.GCM.SealedBox(combined: d), let raw = try? AES.GCM.open(sealed, using: k), raw.count >= 17 else { return }
        let a = Array(raw.prefix(17)); let uuid = UUID(uuid: (a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10],a[11],a[12],a[13],a[14],a[15],a[16])); let body = Data(raw.dropFirst(17))
        if a[0] == 3 && body.count == 160 {
            lastMix = Date(); guard queued < 6, let b = AVAudioPCMBuffer(pcmFormat: playback, frameCapacity: 320), let f = b.floatChannelData?[0] else { return }; b.frameLength = 320
            let v = Array(body); for i in 0..<320 { f[i] = decodeVoice(v[i/2]) }
            queued += 1; let g = generation; player.scheduleBuffer(b) { [weak self] in DispatchQueue.main.async { if let self = self, self.generation == g { self.queued = max(0,self.queued-1) } } }
        } else if a[0] == 4, let j = (try? JSONSerialization.jsonObject(with: body)) as? [String:Any] {
            var l: CLLocation?; if let lat = j["lat"] as? Double, let lon = j["lon"] as? Double, (-90...90).contains(lat), (-180...180).contains(lon) { l = CLLocation(latitude: lat, longitude: lon) }
            riders[uuid] = Rider(id:uuid,name:j["name"] as? String ?? "Rider",role:j["role"] as? String ?? "Rider",muted:j["muted"] as? Bool ?? false,location:l,seen:Date())
        }
    }
    func stop() {
        if active { send(5,Data()) }; active = false; generation = UUID(); timer?.invalidate(); timer = nil; connection?.cancel(); connection = nil; if tapInstalled { audio.inputNode.removeTap(onBus: 0); tapInstalled = false }; player.stop(); audio.stop(); gps.stopUpdatingLocation(); try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation); riders.removeAll(); status = "Belum terhubung"; queued = 0
    }
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) { position = locations.last }
}

@main struct MadolApp: App {
    @StateObject private var tour = Tour()
    var body: some Scene { WindowGroup { ContentView(tour: tour).preferredColorScheme(.dark) } }
}
struct ContentView: View {
    @ObservedObject var tour: Tour
    var body: some View {
        NavigationStack {
            Form {
                Section("MADOL • HYBRID INTERCOM") { Text(tour.status).foregroundStyle(tour.active ? .green : .secondary); Text("\(tour.riders.values.filter { Date().timeIntervalSince($0.seen) < 6.5 }.count) rider online") }
                if !tour.active { Section("Gabung intercom") {
                    TextField("Nama rider",text:$tour.name)
                    Toggle("Gabung server relay",isOn:$tour.internetMode)
                    if tour.internetMode {
                        Picker("Pilih server",selection:$tour.serverChoice) {
                            Text("Server Kantor (LAN)").tag(0)
                            Text("Server Internet").tag(1)
                            Text("Alamat Manual").tag(2)
                        }
                        if tour.serverChoice == 0 {
                            LabeledContent("IP / port",value:"192.168.10.186:47320")
                        } else if tour.serverChoice == 1 {
                            TextField("IP atau domain server",text:$tour.internetHost).textInputAutocapitalization(.never).autocorrectionDisabled()
                            TextField("Port UDP",text:$tour.internetPort).keyboardType(.numberPad)
                        } else {
                            TextField("IP atau domain server",text:$tour.manualHost).textInputAutocapitalization(.never).autocorrectionDisabled()
                            TextField("Port UDP",text:$tour.manualPort).keyboardType(.numberPad)
                        }
                        Text("Alamat disimpan setelah Gabung. Untuk server internet gunakan password panjang dan acak.").font(.caption).foregroundStyle(.secondary)
                    } else {
                        TextField("IP host Wi-Fi",text:$tour.host).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    SecureField("Password grup (min. 4 karakter)",text:$tour.password)
                    Picker("Peran",selection:$tour.role) { ForEach(["Rider","Road Captain","Sweeper"],id:\.self) { Text($0) } }; Toggle("Bagikan GPS",isOn:$tour.shareGPS); Button("GABUNG • Hands-free") { tour.join() }.foregroundStyle(.green)
                } } else {
                    Section("Intercom") { Button(tour.muted ? "Aktifkan mikrofon" : "Matikan mikrofon") { tour.muted.toggle() }; Button("Keluar intercom",role:.destructive) { tour.stop() } }
                    Section("Radar GPS • 2 km") {
                        Canvas { context,size in
                            let center = CGPoint(x:size.width/2,y:size.height/2), radius = min(size.width,size.height)/2-15
                            for i in 1...4 { let r = radius*CGFloat(i)/4; context.stroke(Path(ellipseIn:CGRect(x:center.x-r,y:center.y-r,width:2*r,height:2*r)),with:.color(.gray.opacity(0.5))) }
                            context.fill(Path(ellipseIn:CGRect(x:center.x-4,y:center.y-4,width:8,height:8)),with:.color(.green))
                            if let me = tour.position { for rider in tour.riders.values where rider.id != tour.id { if let p = rider.location { let dx = (p.coordinate.longitude-me.coordinate.longitude)*111320*cos(me.coordinate.latitude * .pi/180),dy = (p.coordinate.latitude-me.coordinate.latitude)*111320; let d = max(1,hypot(dx,dy)), ratio = min(1,2000/d)*Double(radius)/2000; let x = center.x+CGFloat(dx*ratio), y = center.y-CGFloat(dy*ratio); context.fill(Path(ellipseIn:CGRect(x:x-4,y:y-4,width:8,height:8)),with:.color(.yellow)); context.draw(Text(rider.name).font(.caption2),at:CGPoint(x:x+5,y:y),anchor:.leading) } } }
                        }.frame(height:240)
                    }
                    Section("Rider") { ForEach(tour.riders.values.sorted { $0.name < $1.name }) { r in HStack { VStack(alignment:.leading) { Text(r.name); Text(r.role).font(.caption); if let me = tour.position, let p = r.location { let meters = me.distance(from:p); Text("\(Int(meters)) m" + (meters > 500 ? " • Jarak jauh" : "")).font(.caption) } }; Spacer(); Text(Date().timeIntervalSince(r.seen)>6.5 ? "Offline" : r.muted ? "Mute" : "Online").font(.caption) } } }
                }
            }.navigationTitle("Smart Touring")
        }
    }
}
