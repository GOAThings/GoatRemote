import Foundation
@testable import RemoteCore

struct Failed: Error, CustomStringConvertible {
    let description: String
}

func expect<T: Equatable>(_ got: T, _ want: T, _ line: Int = #line) throws {
    if got != want { throw Failed(description: "linha \(line): \(got) != \(want)") }
}

func expectMalformed(_ line: Int = #line, _ body: () throws -> Void) throws {
    do {
        try body()
    } catch is ProtocolError {
        return
    }
    throw Failed(description: "linha \(line): devia ter dado erro")
}

/// Corre com um runner simples em Linux (sem XCTest; ver .github/workflows/ios.yml) e com `swift test` no Mac
/// (XCTestRunner.swift). Os vetores e as amostras vêm de
/// contracts/, os mesmos que os testes do Android lêem.
enum CoreTests {
    static let all: [(String, () throws -> Void)] = [
        ("proto", proto),
        ("frames", frames),
        ("der", der),
        ("rsaKey", rsaKey),
        ("secret", secret),
        ("remote", remote),
        ("oneEditAtATime", oneEditAtATime),
        ("noConfirmationsAllAtOnce", noConfirmationsAllAtOnce),
        ("sha512", sha512),
        ("bigint", bigint),
        ("srp", srp),
        ("opack", opack),
        ("tlv8", tlv8),
        ("rti", rti),
        ("protoBounds", protoBounds),
        ("opackBounds", opackBounds),
        ("bplistBounds", bplistBounds),
        ("tvNumbers", tvNumbers),
        ("airPlay", airPlay),
        ("certificatePin", certificatePin),
        ("launcherVolume", launcherVolume),
        ("currentApp", currentApp),
        ("goatTVChannels", goatTVChannels),
        ("goatTVKeys", goatTVKeys),
        ("goatTVNow", goatTVNow),
        ("gestures", gestures),
        ("strings", strings),
        ("translations", translations),
    ] + contracts + policies + redaction + companion + brands

    static func proto() throws {
        let p = Proto().varint(1, 2).varint(2, 200).message(10, Proto().string(1, "atvremote").string(2, "Olá")).bool(3, true)
        let m = try ProtoMessage(p.bytes)
        try expect(m.int(1), 2)
        try expect(m.int(2), 200)
        try expect(m.message(10).string(2), "Olá")
        try expect(m.bool(3), true)
        try expect(m.has(4), false)
        try expect(Proto().varint(1, 300).bytes, [0x08, 0xAC, 0x02])
    }

    static func frames() throws {
        let big = [UInt8](repeating: 7, count: 300)
        var data = Frame.encode([1, 2, 3]) + Frame.encode(big)
        var reader = Frame.Reader()
        reader.append(data.prefix(2))
        try expect(try reader.next() == nil, true)
        data.removeFirst(2)
        reader.append(data.prefix(3))
        try expect(try reader.next()!, [1, 2, 3])
        try expect(try reader.next() == nil, true)
        reader.append(data.dropFirst(3))
        try expect(try reader.next()!, big)
    }

    static func der() throws {
        try expect(DER.oid([1, 2, 840, 113_549, 1, 1, 11]), [0x06, 0x09, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B])
        try expect(DER.tlv(0x04, [UInt8](repeating: 0, count: 200)).prefix(3).map { $0 }, [0x04, 0x81, 200])
        let date = Date(timeIntervalSince1970: 1_792_800_000) // 2026-10-24 00:00 UTC
        try expect(String(decoding: DER.time(date).dropFirst(2), as: UTF8.self), "261024000000Z")
        let late = Date(timeIntervalSince1970: 2_556_143_999 + 86_400 * 365 * 3) // 2053
        try expect(DER.time(late)[0], 0x18)
    }

    static func rsaKey() throws {
        // PKCS#1 de uma chave pequena: módulo 0x00C5…, expoente 65537.
        let pkcs1 = DER.sequence(DER.tlv(0x02, [0x00, 0xC5, 0x01, 0x02]) + DER.tlv(0x02, [0x01, 0x00, 0x01]))
        let key = RSAKey(pkcs1: pkcs1)
        try expect(key?.modulus, [0xC5, 0x01, 0x02])
        try expect(key?.exponent, [0x01, 0x00, 0x01])
        let tbs = Certificate.tbs(publicKey: pkcs1, commonName: "GoatRemote", serial: [0x80, 1], notBefore: Date(), notAfter: Date())
        let cert = Certificate.assemble(tbs: tbs, signature: [9, 9])
        try expect(RSAKey(certificate: cert), key)
    }

    static func secret() throws {
        let client = RSAKey(modulus: [0xAB, 0xCD], exponent: [1, 0, 1])
        let server = RSAKey(modulus: [0x12, 0x34], exponent: [1, 0, 1])
        let alpha = SHA.sha256([0xAB, 0xCD, 1, 0, 1, 0x12, 0x34, 1, 0, 1, 0x5E, 0x7A])
        let code = String(format: "%02X", alpha[0]) + "5e7a"
        try expect(Pairing.secret(code: code, client: client, server: server), alpha)
        let wrong = String(format: "%02X", alpha[0] ^ 1) + "5E7A"
        try expect(Pairing.secret(code: wrong, client: client, server: server) == nil, true)
        try expect(Pairing.normalize(" ab12 cd "), "AB12CD")
        try expect(Pairing.normalize("AB12C"), nil)
        try expect(Pairing.normalize("AB12CG"), nil)
    }

    static func remote() throws {
        var r = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        let configure = Proto().message(1, Proto().varint(1, 622).message(2, Proto().string(1, "SHIELD").string(2, "NVIDIA")))
        let reply = try ProtoMessage(Array(try r.handle(configure.bytes)[0].dropFirst()))
        try expect(reply.message(1).int(1), 622 & RemoteProtocol.features)
        try expect(r.state.model, "SHIELD")
        try expect(r.ready, false)
        let active = try r.handle(Proto().message(2, Proto().varint(1, 622)).bytes)
        try expect(r.ready, true)
        try expect(try ProtoMessage(Array(active[0].dropFirst())).message(2).int(1), 622 & RemoteProtocol.features)
        let pong = try r.handle(Proto().message(8, Proto().varint(1, 42)).bytes)
        try expect(try ProtoMessage(Array(pong[0].dropFirst())).message(9).int(1), 42)
        _ = try r.handle(Proto().message(40, Proto().bool(1, true)).bytes)
        _ = try r.handle(Proto().message(50, Proto().varint(6, 100).varint(7, 35).bool(8, false)).bytes)
        _ = try r.handle(Proto().message(20, Proto().message(1, Proto().string(12, "com.netflix.ninja"))).bytes)
        // Uma 21 sem edições é a TV a fechar o teclado: os contadores dela não contam.
        _ = try r.handle(Proto().message(21, Proto().varint(1, 1).varint(2, 1)).bytes)
        try expect(r.state.isOn, true)
        try expect(r.state.volume, 35)
        try expect(r.state.currentApp, "com.netflix.ninja")
        // O teclado abre com os contadores que as edições têm de levar.
        _ = try r.handle(Proto().message(20, Proto().message(1, Proto().varint(1, 7).string(12, "com.netflix.ninja")).message(2, Proto().varint(1, 3))).bytes)
        try expect(r.state.keyboardRequests, 1)
        _ = try r.handle(Proto().message(22, Proto().message(2, Proto().string(2, "abc").string(6, "Search"))).bytes)
        try expect(r.state.keyboardRequests, 1)
        try expect(r.state.textValue, "abc")
        try expect(r.state.textLabel, "Search")
        // A TV recusar um pedido não acaba com a ligação.
        let refusal = Proto().message(3, Proto().bool(1, true).message(2, Proto().message(90, Proto().string(1, "x")))).bytes
        try expect(try r.handle(refusal).isEmpty, true)
        try expect(r.ready, true)
        try expect(RemoteProtocol.reportedError(refusal), "[90]")
        try expect(RemoteProtocol.reportedError(Proto().message(8, Proto().varint(1, 42)).bytes), nil)
        let key = try ProtoMessage(Array(r.key(.center).dropFirst())).message(10)
        try expect(key.int(1), 23)
        try expect(key.int(2), 3)
        // O campo já tem "abc": escrever "abcolá" só insere "olá".
        let text = try ProtoMessage(Array(r.text("abcolá", now: 1_000).dropFirst())).message(21)
        try expect(text.int(1), 7)
        try expect(text.int(2), 3)
        try expect(text.message(3).message(2).string(3), "olá")
        try expect(text.message(3).message(2).int(1), 2)
        // Apagar "olá" e escrever "d": três Apagar e depois "d", cada um depois da confirmação do anterior.
        try expect(r.text("abcd", now: 1_100).isEmpty, true)
        func echo(_ counter: Int, _ value: String, _ now: Int) throws -> [ProtoMessage] {
            try r.handle(Proto().message(22, Proto().message(2, Proto().varint(1, counter).string(2, value))).bytes, now: now)
                .map { try ProtoMessage(Array($0.dropFirst())) }
        }
        let edit = try echo(5, "abcolá", 1_150) + echo(7, "abcol", 1_200) + echo(9, "abco", 1_250) + echo(11, "abc", 1_300)
        try expect(edit.dropLast().map { $0.message(10).int(1) }, [67, 67, 67])
        try expect(edit.last?.message(21).message(3).message(2).string(3), "d")
        try expect(edit.last?.message(21).int(2), 11)
        try expect(try echo(13, "abcd", 1_350).isEmpty, true)
        try expect(r.text("abcd", now: 1_400).isEmpty, true)
        try expect(r.pending, false)
    }

    static func oneEditAtATime() throws {
        var r = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        func echo(_ counter: Int, _ value: String, _ now: Int) throws -> [Data] {
            try r.handle(Proto().message(22, Proto().message(2, Proto().varint(1, counter).string(2, value))).bytes, now: now)
        }
        func inserted(_ data: Data) throws -> [String] {
            var reader = Frame.Reader()
            reader.append(data)
            var out: [String] = []
            while let frame = try reader.next() {
                let edit = try ProtoMessage(frame).message(21)
                out.append("\(edit.message(3).message(2).string(3))@\(edit.int(2))")
            }
            return out
        }
        _ = try echo(10, "", 0)
        try expect(try inserted(r.text("a", now: 1_000)), ["a@10"])
        // Escrito antes da confirmação: espera, e junta-se num só passo com o contador novo.
        try expect(r.text("ab", now: 1_010).isEmpty, true)
        try expect(r.text("abc", now: 1_020).isEmpty, true)
        try expect(try inserted(try echo(12, "a", 1_030).reduce(Data(), +)), ["bc@12"])
        try expect(r.state.textValue, "abc")
        // A TV mudou o campo sozinha (a app limpou-o): passa a valer o que ela diz.
        _ = try echo(14, "abc", 1_040)
        _ = try echo(16, "", 1_050)
        try expect(r.state.textValue, "")
        try expect(try inserted(r.text("x", now: 1_060)), ["x@16"])
        // Sem confirmação, o passo seguinte vai na mesma quando a espera acaba.
        try expect(r.text("xy", now: 1_070).isEmpty, true)
        try expect(r.pump(now: 1_300).isEmpty, true)
        try expect(try inserted(r.pump(now: 1_460)), ["y@16"])
        try expect(r.state.keyboardRequests, 1)
        // Outra app: o texto daquele campo deixa de valer.
        _ = try r.handle(Proto().message(20, Proto().message(1, Proto().string(12, "com.google.android.youtube.tv"))).bytes, now: 2_000)
        try expect(r.state.textValue, "")
        try expect(try inserted(r.text("z", now: 2_100)), ["z@16"])
    }

    static func noConfirmationsAllAtOnce() throws {
        // Sem teclado aberto na TV (ex. o YouTube) não há confirmações: vai tudo de uma vez.
        var r = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        func count(_ data: Data) throws -> Int {
            var reader = Frame.Reader()
            reader.append(data)
            var n = 0
            while try reader.next() != nil { n += 1 }
            return n
        }
        try expect(try count(r.text("abc", now: 1_000)), 1)
        try expect(try count(r.text("abcd", now: 1_001)), 1)
        // Apagar logo a seguir a letras espera um pouco: na TV trocariam de ordem.
        try expect(try count(r.text("ab", now: 1_002)), 0)
        try expect(r.pending, true)
        try expect(try count(r.pump(now: 1_300)), 0)
        try expect(try count(r.pump(now: 1_401)), 2)
        try expect(r.pending, false)
        // E letras logo a seguir a Apagar também.
        try expect(try count(r.text("abx", now: 1_500)), 0)
        try expect(try count(r.pump(now: 1_801)), 1)
        try expect(r.state.textShared, false)
        // A folha abriu outra vez: o que se escreveu antes pode já não estar na TV, não se apaga o que não se sabe.
        r.startTyping()
        try expect(r.state.textValue, "")
        try expect(try count(r.text("x", now: 3_000)), 1)
        try expect(try count(r.text("", now: 3_001)), 0)
        try expect(try count(r.pump(now: 3_400)), 1)
        try expect(try count(r.text("", now: 3_500)), 0)
        // Com a TV a dizer o que a caixa tem, abrir a folha não esquece nada.
        var shared = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        _ = try shared.handle(Proto().message(22, Proto().message(2, Proto().varint(1, 4).string(2, "abc"))).bytes, now: 0)
        try expect(shared.state.textShared, true)
        shared.startTyping()
        try expect(shared.state.textValue, "abc")
    }

    static func hex(_ s: String) -> [UInt8] {
        let c = Array(s.utf8)
        return stride(from: 0, to: c.count, by: 2).map { UInt8(String(decoding: c[$0..<$0 + 2], as: UTF8.self), radix: 16)! }
    }

    static func sha512() throws {
        try expect(SHA.hex(SHA512.hash(Array("abc".utf8))), try Contracts.vectorHex("sha512.abc"))
        try expect(SHA.hex(SHA512.hash([UInt8](repeating: 0x61, count: 200))), "4b11459c33f52a22ee8236782714c150a3b2c60994e9acee17fe68947a3e6789f31e7668394592da7bef827cddca88c4e6f86e4df7ed1ae6cba71f3e98faee9f")
        let ikm = (0..<32).map { UInt8($0) }
        try expect(SHA.hex(SHA512.hkdf(salt: "Pair-Verify-Encrypt-Salt", info: "Pair-Verify-Encrypt-Info", key: ikm)), try Contracts.vectorHex("hkdf.pairVerify"))
        try expect(SHA.hex(SHA512.hkdf(salt: "", info: "ClientEncrypt-main", key: ikm)), try Contracts.vectorHex("hkdf.clientEncrypt"))
    }

    static func bigint() throws {
        let m = BigUInt(bytes: [0x7F] + [UInt8](repeating: 0xFF, count: 30) + [0xED]) // 2^255 − 19
        let b = BigUInt(bytes: hex("45f92c5e0a2c5f6bc5f92c5e0a2c5f6bc5f92c5e0a2c5f6bc5f92c5e0a2c5fc8"))
        let e = BigUInt(bytes: hex(String(repeating: "fedcba9876543210", count: 5)))
        let mont = Montgomery(modulus: m)
        try expect(SHA.hex(mont.power(b, e).padded(32)), "6d88e8b3c6255ef8d9ee4c7acb8636c0baf5e3f006db9c99bc839bb5505685e5")
        try expect(SHA.hex(mont.multiply(b, b).padded(32)), "10e21e9600a7d1310d4c6470adf1b8f809b6aa4b5b3ba0bf0620f0260885b1a5")
        try expect((BigUInt(0xFFFF_FFFF) + BigUInt(1)).bytes, [1, 0, 0, 0, 0])
        try expect((BigUInt(0x1_0000_0000) - BigUInt(1)).bytes, [0xFF, 0xFF, 0xFF, 0xFF])
        try expect((BigUInt(0xFFFF_FFFF) * BigUInt(0xFFFF_FFFF)).bytes, hex("fffffffe00000001"))
        try expect(BigUInt(0).bytes, [0])
    }

    /// O vetor do A.3 da especificação (PIN 1111, sal 01…10, a = 20…3f, b = aa…aa do pyatv).
    static func srp() throws {
        let salt = try Contracts.vector("srp.salt")
        let client = SRPClient(privateKey: try Contracts.vector("srp.privateKey"))
        try expect(SHA.hex(Array(client.publicKey.prefix(8))), try Contracts.vectorHex("srp.publicKey8"))
        // B do servidor de teste: k·v + g^b mod N.
        let mont = Montgomery(modulus: SRPClient.prime)
        let g = SRPClient.generator
        let k = BigUInt(bytes: SHA512.hash(SRPClient.prime.bytes + g.padded(384)))
        let x = BigUInt(bytes: SHA512.hash(salt + SHA512.hash(Array("Pair-Setup:1111".utf8))))
        let v = mont.power(g, x)
        let gb = mont.power(g, BigUInt(bytes: [UInt8](repeating: 0xAA, count: 32)))
        var B = mont.multiply(k, v) + gb
        if !(B < SRPClient.prime) { B = B - SRPClient.prime }
        try expect(SHA.hex(Array(B.bytes.prefix(8))), try Contracts.vectorHex("srp.serverPublicKey8"))
        guard let result = client.process(salt: salt, serverPublicKey: B.bytes, pin: "1111") else { throw Failed(description: "SRP sem resultado") }
        try expect(SHA.hex(Array(result.sessionKey.prefix(8))), try Contracts.vectorHex("srp.sessionKey8"))
        try expect(SHA.hex(Array(result.proof.prefix(8))), try Contracts.vectorHex("srp.proof8"))
        try expect(SHA.hex(Array(result.expectedServerProof.prefix(8))), try Contracts.vectorHex("srp.serverProof8"))
    }

    static func opack() throws {
        // Bytes do pyatv (com as referências a valores repetidos).
        let hidC = try OPACK(decoding: try Contracts.vector("opack.hidC"))
        try expect(hidC["_i"]?.string, "_hidC")
        try expect(hidC["_c"]?["_hidC"]?.int, 6)
        try expect(hidC["_c"]?["_hBtS"]?.int, 1)
        try expect(hidC["_x"]?.int, 1000)
        let touch = try OPACK(decoding: try Contracts.vector("opack.touchStart"))
        try expect(touch["_c"]?["_width"], .double(1000))
        try expect(try OPACK(decoding: try Contracts.vector("opack.stringRefs")),
                   .array([.string("foo"), .string("bar"), .string("foo"), .string("bar")]))
        try expect(try OPACK(decoding: try Contracts.vector("opack.intRefs")), .array([.int(1), .int(2), .int(2)]))
        try expect(try OPACK(decoding: try Contracts.vector("opack.double1")), .double(1))
        try expect(OPACK.int(0x1FF).encoded, try Contracts.vector("opack.int0x1FF"))
        try expect(OPACK.int(40).encoded, try Contracts.vector("opack.int40"))
        try expect(OPACK.string(String(repeating: "a", count: 33)).encoded.prefix(2).map { $0 }, [0x61, 0x21])
        try expect(OPACK.array([.int(1), .string("test"), .bool(false)]).encoded, try Contracts.vector("opack.array_1_test_false"))
        let many = OPACK.array(Array(repeating: .string("a"), count: 15))
        try expect(many.encoded.first, 0xDF)
        try expect(try OPACK(decoding: many.encoded), many)
        let msg = OPACK.dict(["_i": .string("_launchApp"), "_t": .int(2), "_c": .dict(["_bundleID": .string("com.netflix.Netflix")]),
                              "_x": .int(1001), "f": .double(-10), "d": .data([1, 2, 3])])
        try expect(try OPACK(decoding: msg.encoded), msg)
    }

    static func tlv8() throws {
        let big = (0..<300).map { UInt8($0 % 256) }
        let encoded = TLV8.encode([(6, [1]), (3, big), (4, [9, 9])])
        try expect(encoded.count, 3 + (2 + 255) + (2 + 45) + 4)
        let decoded = TLV8.decode(encoded)
        try expect(decoded[6], [1])
        try expect(decoded[3], big)
        try expect(decoded[4], [9, 9])
        // M1 real (pyatv antigo): {"_pd": TLV{0:00, 6:01}, "_pwTy": 1}
        let m1 = try OPACK(decoding: try Contracts.vector("tlv8.m1"))
        try expect(TLV8.decode(m1["_pd"]?.data ?? [])[6], [1])
        try expect(m1["_pwTy"]?.int, 1)
    }

    /// O teclado da Apple TV: os bplist do pyatv lêem-se, e os nossos têm o mesmo significado.
    static func rti() throws {
        let fake = try Contracts.vector("rti.fakeState")
        guard let state = RTI.state(fake) else { throw Failed(description: "RTI.state nil") }
        try expect(state.session, Array("0123456789abcdef".utf8))
        try expect(state.text, "Fake Companion Keyboard Text")
        // O que mandamos: lê-se de volta com o mesmo significado que o do pyatv.
        let session = Array("0123456789abcdef".utf8)
        let mine = try BPlist.decode(RTI.insert("olá hello", session: session))
        guard case .array(let objects)? = mine["$objects"] else { throw Failed(description: "sem $objects") }
        try expect(mine["$archiver"], .string("RTIKeyedArchiver"))
        try expect(mine["$version"], .int(100_000))
        try expect(mine["$top"]?["textOperations"], .uid(1))
        try expect(objects[1]["keyboardOutput"], .uid(2))
        try expect(objects[1]["targetSessionUUID"], .uid(5))
        try expect(objects[2]["insertionText"], .uid(4))
        try expect(objects[4], .string("olá hello"))
        try expect(objects[5]["NS.uuidbytes"], .data(session))
        try expect(objects[7]["$classname"], .string("RTITextOperations"))
        let clear = try BPlist.decode(RTI.clear(session: session))
        guard case .array(let cleared)? = clear["$objects"] else { throw Failed(description: "sem $objects") }
        try expect(cleared[1]["textToAssert"], .uid(4))
        try expect(cleared[4], .string(""))
        // E o do pyatv (insert "hello"):
        let theirs = try BPlist.decode(try Contracts.vector("rti.pyatvInsertHello"))
        guard case .array(let pyObjects)? = theirs["$objects"] else { throw Failed(description: "pyatv sem $objects") }
        try expect(pyObjects[2]["insertionText"], .uid(3))
        try expect(pyObjects[3], .string("hello"))
        try expect(pyObjects[5]["NS.uuidbytes"], .data(session))
    }

    /// Tamanhos impossíveis num campo: erro, nunca um crash.
    static func protoBounds() throws {
        func parse(_ bytes: [UInt8]) throws { _ = try ProtoMessage(bytes) }
        let ones = [UInt8](repeating: 0xFF, count: 8)
        try expectMalformed { try parse([0x0A] + ones + [0xFF, 0x01]) } // 2^64 - 1
        try expectMalformed { try parse([0x0A] + ones + [0x7F]) } // Int.max
        try expectMalformed { try parse([0x08, 0x01, 0x12] + ones + [0x7F]) } // Int.max, já com pos > 0
        try expectMalformed { try parse([0x0A, 0x05, 0x01]) }
        try expect(RemoteProtocol.reportedError([0x0A] + ones + [0xFF, 0x01]), nil)
    }

    static func opackBounds() throws {
        // O tamanho de 8 bytes: 2^64 - 1, 2^63 e Int.max, e um Int.max que não começa no início.
        try expectMalformed { _ = try OPACK(decoding: [0x94] + [UInt8](repeating: 0xFF, count: 8)) }
        try expectMalformed { _ = try OPACK(decoding: [0x94, 0, 0, 0, 0, 0, 0, 0, 0x80]) }
        try expectMalformed { _ = try OPACK(decoding: [0x94] + [UInt8](repeating: 0xFF, count: 7) + [0x7F]) }
        try expectMalformed { _ = try OPACK(decoding: [0xD2, 0x08, 0x94] + [UInt8](repeating: 0xFF, count: 7) + [0x7F]) }
        // Fundura: o limite passa, um a mais não, e uma trama inteira de aberturas também não.
        func nested(_ n: Int) -> [UInt8] { [UInt8](repeating: 0xD1, count: n) + [0x08] }
        try expect(try OPACK(decoding: nested(OPACK.maxDepth)).array?.count, 1)
        try expectMalformed { _ = try OPACK(decoding: nested(OPACK.maxDepth + 1)) }
        try expectMalformed { _ = try OPACK(decoding: nested(1 << 20)) }
        try expectMalformed { _ = try OPACK(decoding: [UInt8](repeating: 0xE1, count: 1 << 20)) }
        // Uma chave que é um contentor (referências a um texto longo), e chaves simples, que continuam a servir.
        let long = [UInt8](repeating: 0x61, count: 200)
        try expectMalformed { _ = try OPACK(decoding: [0xD2, 0x61, 200] + long + [0xE1, 0xD2, 0xA0, 0xA0, 0x08]) }
        try expectMalformed { _ = try OPACK(decoding: [0xE1, 0xE1, 0x41, 0x61, 0x08, 0x08]) }
        try expect(try OPACK(decoding: [0xE1, 0x09, 0x41, 0x61])["1"]?.string, "a")
        // Trabalho: valores a mais numa trama, e muitos valores diferentes lêem-se depressa e referem-se bem.
        try expectMalformed { _ = try OPACK(decoding: [0xDF] + [UInt8](repeating: 0x08, count: OPACK.maxValues) + [0x03]) }
        var distinct: [UInt8] = [0xDF]
        for i in 0..<20_000 { distinct += [0x32, UInt8(i & 0xFF), UInt8(i >> 8 & 0xFF), 1, 0] }
        distinct += [0xC2, 0x01, 0x00, 0x03]
        let read = try OPACK(decoding: distinct).array
        try expect(read?.count, 20_001)
        try expect(read?.last, .int(1 << 16 | 1))
        // O SRP e o RetryDelay.
        let client = SRPClient(privateKey: [UInt8](repeating: 0x20, count: 32))
        try expect(client.process(salt: [1], serverPublicKey: [UInt8](repeating: 0xFF, count: 1020), pin: "1234") == nil, true)
        try expect(client.process(salt: [1], serverPublicKey: [UInt8](repeating: 0xFF, count: 385), pin: "1234") == nil, true)
        try expect(TLV8.retryDelay([0x2C, 0x01]), 300)
        try expect(TLV8.retryDelay([]), 0)
        try expect(TLV8.retryDelay([UInt8](repeating: 0xFF, count: 8)), nil)
        try expect(TLV8.retryDelay([0xFF, 0xFF, 0xFF, 0xFF]), nil)
    }

    /// Um bplist à mão, para pôr nos campos o que o [BPlist.encode] nunca escreve.
    static func bplist(_ objects: [[UInt8]], count: UInt64? = nil, top: UInt64 = 0, offsetSize: UInt8 = 2, refSize: UInt8 = 1) -> [UInt8] {
        var out = Array("bplist00".utf8)
        var offsets: [Int] = []
        for o in objects {
            offsets.append(out.count)
            out += o
        }
        let table = out.count
        for o in offsets { out += BPlist.bigEndian(UInt64(o), Int(offsetSize)) }
        out += [0, 0, 0, 0, 0, 0, offsetSize, refSize]
        return out + BPlist.bigEndian(count ?? UInt64(objects.count), 8) + BPlist.bigEndian(top, 8) + BPlist.bigEndian(UInt64(table), 8)
    }

    static func bplistBounds() throws {
        // Referências partilhadas: cada nível aponta duas vezes para o seguinte.
        func doubling(_ levels: Int) -> [UInt8] {
            var objects: [[UInt8]] = (0..<levels).map { [0xA2, UInt8($0 + 1), UInt8($0 + 1)] }
            objects.append([0x09])
            return bplist(objects)
        }
        _ = try BPlist.decode(doubling(8))
        try expectMalformed { _ = try BPlist.decode(doubling(40)) }
        // Um texto grande referido muitas vezes também conta.
        let text = [UInt8](repeating: 0x61, count: 200_000)
        let refs: [UInt8] = [0xAF, 0x12, 0x00, 0x00, 0x75, 0x30] + [UInt8](repeating: 1, count: 30_000)
        let shared: [UInt8] = [0x5F, 0x12, 0x00, 0x03, 0x0D, 0x40] + text
        try expectMalformed { _ = try BPlist.decode(bplist([refs, shared])) }
        // O rodapé: quantos objetos e onde.
        try expectMalformed { _ = try BPlist.decode(bplist([[0x09]], count: UInt64(Int.max))) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x09]], count: UInt64.max)) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x09]], top: UInt64.max)) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x09]], top: 1)) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x09]], offsetSize: 9)) }
        // Tamanhos alargados: negativos, enormes, ou que acabam fora dos dados.
        let eight = [UInt8](repeating: 0xFF, count: 8), seven = [UInt8](repeating: 0xFF, count: 7)
        try expectMalformed { _ = try BPlist.decode(bplist([[0x4F, 0x13] + eight])) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x6F, 0x13, 0x7F] + seven])) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0xAF, 0x13, 0x7F] + seven])) }
        try expectMalformed { _ = try BPlist.decode(bplist([[0x4F, 0x1F]])) }
        // Uma referência negativa (8 bytes) e um UID negativo no RTI.
        try expectMalformed { _ = try BPlist.decode(bplist([[0xA1] + eight], refSize: 8)) }
        var root: [[UInt8]] = [[0xD2, 1, 2, 3, 4]]
        root.append([0x54] + Array("$top".utf8))
        root.append([0x58] + Array("$objects".utf8))
        root.append([0xD1, 5, 6])
        root.append([0xA0])
        root.append([0x5B] + Array("sessionUUID".utf8))
        root.append([0x87] + eight)
        try expect(RTI.state(bplist(root)) == nil, true)
        // Um inteiro negativo (8 bytes com sinal) continua a ser um valor válido.
        try expect(try BPlist.decode(bplist([[0x13] + eight])), .int(-1))
    }

    static func currentApp() throws {
        var r = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        func report(_ app: String) throws {
            _ = try r.handle(Proto().message(20, Proto().message(1, Proto().string(12, app))).bytes)
        }
        try report("com.netflix.ninja")
        try expect(r.state.currentApp, "com.netflix.ninja")
        // O que não é um nome de pacote, ou é grande demais, não muda nada.
        for bad in ["", String(repeating: "a", count: 256), String(repeating: "a", count: 1 << 20), "../x", "a b", ".a", "a.", "a..b", "é.x", "a\nb", "a/b"] {
            try report(bad)
            try expect(r.state.currentApp, "com.netflix.ninja")
        }
        for good in ["android", String(repeating: "a", count: 255), "org.xbmc.kodi", "com.A_b.c9", "com.1password.tv"] {
            try report(good)
            try expect(r.state.currentApp, good)
        }
    }

    static func launcherVolume() throws {
        try expect(LauncherVolume.path(.volumeUp), "up")
        try expect(LauncherVolume.path(.volumeDown), "down")
        try expect(LauncherVolume.path(.mute), "mute")
        try expect(LauncherVolume.path(.home), nil)
        for known: Bool? in [true, false, nil] {
            try expect(LauncherVolume.outcome(known: known, status: 200, refused: false), .done)
            try expect(LauncherVolume.outcome(known: known, status: 503, refused: false), .didntAnswer)
            try expect(LauncherVolume.outcome(known: known, status: 0, refused: false), .didntAnswer)
        }
        // Um launcher já visto nesta TV: um 404 ou uma recusa é só não ter respondido.
        try expect(LauncherVolume.outcome(known: true, status: 404, refused: false), .didntAnswer)
        try expect(LauncherVolume.outcome(known: true, status: 0, refused: true), .didntAnswer)
        // Sem nunca se ter visto um: a tecla continua a servir.
        try expect(LauncherVolume.outcome(known: nil, status: 404, refused: false), .noLauncher)
        try expect(LauncherVolume.outcome(known: nil, status: 0, refused: true), .noLauncher)
    }

    static func certificatePin() throws {
        try expect(Certificate.fingerprint(Array("abc".utf8)), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        try expect(Certificate.matches(pinned: "aa", seen: "aa"), true)
        try expect(Certificate.matches(pinned: "aa", seen: "bb"), false)
        try expect(Certificate.matches(pinned: "aa", seen: nil), false)
        // Emparelhada antes de se guardar: ainda não há com que comparar.
        try expect(Certificate.matches(pinned: nil, seen: "bb"), true)
        try expect(Certificate.matches(pinned: nil, seen: nil), true)
    }

    static func airPlay() throws {
        func head(_ length: String) throws -> (status: Int, length: Int) {
            try AirPlayHead.parse(Array("HTTP/1.1 200 OK\r\nCONTENT-length: \(length)\r\nX: y".utf8))
        }
        try expect(try head("12").status, 200)
        try expect(try head(" 12 ").length, 12)
        try expect(try AirPlayHead.parse(Array("HTTP/1.1 404 Not Found".utf8)).length, 0)
        try expectMalformed { _ = try head("-1") }
        try expectMalformed { _ = try head("\(Int.max)") }
        try expectMalformed { _ = try head("\(AirPlayHead.maxBody + 1)") }
        try expectMalformed { _ = try head("99999999999999999999999") }
        // A identidade: a chave guardada basta; só o AirPlay tolera outra, e só até ver a primeira.
        try expect(CompanionIdentity.check(id: [1], provenByKey: true, viaAirPlay: false, pinned: nil), .verified)
        try expect(CompanionIdentity.check(id: [1], provenByKey: true, viaAirPlay: true, pinned: [2]), .verified)
        try expect(CompanionIdentity.check(id: [1], provenByKey: false, viaAirPlay: false, pinned: nil), .rejected)
        try expect(CompanionIdentity.check(id: [1], provenByKey: false, viaAirPlay: false, pinned: [1]), .rejected)
        try expect(CompanionIdentity.check(id: [1], provenByKey: false, viaAirPlay: true, pinned: nil), .firstSeen)
        try expect(CompanionIdentity.check(id: [1], provenByKey: false, viaAirPlay: true, pinned: [1]), .pinned)
        try expect(CompanionIdentity.check(id: [1], provenByKey: false, viaAirPlay: true, pinned: [2]), .rejected)
    }

    static func tvNumbers() throws {
        var r = RemoteProtocol(model: "iPhone", appVersion: "1.0")
        _ = try r.handle(Proto().message(50, Proto().varint(6, 1).varint(7, 1 << 62).bool(8, false)).bytes)
        try expect(r.state.maxVolume, 1)
        try expect(r.state.volume, 100_000)
        _ = try r.handle(Proto().message(50, Proto().varint(6, -1).varint(7, -5).bool(8, false)).bytes)
        try expect(r.state.maxVolume, 0)
        try expect(r.state.volume, 0)
        try expect(OPACK.double(0.35).percent, 35)
        try expect(OPACK.double(1).percent, 100)
        try expect(OPACK.double(.nan).percent, nil)
        try expect(OPACK.double(.infinity).percent, nil)
        try expect(OPACK.double(-1).percent, nil)
        try expect(OPACK.double(1e300).percent, nil)
        try expect(OPACK.int(1).percent, nil)
    }

    static func goatTVChannels() throws {
        let long = String(repeating: "x", count: 300)
        let list = try GoatTVChannels.parse(Data("""
            {"playlist": {"id": "p", "name": "My list"}, "current": "k2",
             "groups": [{"id": "g1", "name": "News"}, {"id": "g2", "name": "Sport"}, {"id": "g1", "name": "Again"}, {"name": "No id"}, 7],
             "channels": [
               {"key": "k1", "num": 1, "name": "One", "group": "g1", "logo": true, "favorite": true},
               {"key": "k2", "num": 2.0, "name": "Two", "group": "g2", "logo": false},
               {"key": "k1", "num": 3, "name": "Repeated"},
               {"key": "", "name": "Empty key"},
               {"key": "k4", "name": 4},
               {"name": "No key"},
               {"key": "k5", "num": -1, "name": "\(long)", "group": 5, "logo": "yes", "favorite": 1},
               {"key": "k6", "num": 1.5, "name": "Six"},
               "nope"
             ]}
            """.utf8))
        try expect(list.playlist, "My list")
        try expect(list.current, "k2")
        try expect(list.groups.map { "\($0.id)=\($0.name)" }, ["g1=News", "g2=Sport"])
        try expect(list.channels.map(\.key), ["k1", "k2", "k5", "k6"])
        let one = list.channels[0]
        try expect(one.num, 1)
        try expect(one.name, "One")
        try expect(one.group, "g1")
        try expect(one.logo && one.favorite, true)
        try expect(list.channels[1].num, 2)
        try expect(list.channels[1].favorite, false)
        let five = list.channels[2]
        try expect(five.num, nil)
        try expect(five.name.count, GoatTVChannels.maxName)
        try expect(five.group, nil)
        try expect(five.logo, false)
        try expect(five.favorite, false)
        try expect(list.channels[3].num, nil)
        try expect(list.truncated, false)

        // Um "current" que não está na lista (canal escondido ou bloqueado) não se mostra.
        let bare = try GoatTVChannels.parse(Data(#"{"current": "hidden", "channels": [{"key": "a", "name": "A"}], "truncated": true}"#.utf8))
        try expect(bare.current, nil)
        try expect(bare.playlist, nil)
        try expect(bare.groups.isEmpty, true)
        try expect(bare.truncated, true)
        try expect(try GoatTVChannels.parse(Data("{}".utf8)).channels.isEmpty, true)
        for bad in ["[]", "not json"] {
            if (try? GoatTVChannels.parse(Data(bad.utf8))) != nil { throw Failed(description: "devia ter dado erro: \(bad)") }
        }

        // Chaves grandes demais ficam de fora; a lista corta-se no limite de canais.
        let longKey = String(repeating: "k", count: GoatTVChannels.maxKey + 1)
        try expect(try GoatTVChannels.parse(Data(#"{"channels": [{"key": "\#(longKey)", "name": "Long"}]}"#.utf8)).channels.isEmpty, true)
        let many = "{\"channels\": [" + (0...GoatTVChannels.maxChannels).map { "{\"key\": \"c\($0)\", \"name\": \"C\"}" }.joined(separator: ",") + "]}"
        let cut = try GoatTVChannels.parse(Data(many.utf8))
        try expect(cut.channels.count, GoatTVChannels.maxChannels)
        try expect(cut.truncated, true)
    }

    static func goatTVNow() throws {
        let info = try GoatTVChannels.parseNow(Data(#"{"current": "rtp1", "now": {"title": " News ", "start": 1000, "end": 2000}, "next": {"title": "", "start": 2000, "end": 3000}}"#.utf8))
        try expect(info.current, "rtp1")
        try expect(info.now, Programme(title: "News", startMs: 1000, endMs: 2000))
        // Sem título não é um programa.
        try expect(info.next, nil)
        try expect(info.now?.progress(now: 1500), 0.5)
        // Horas trocadas ou campos com o tipo errado ficam de fora.
        let bad = try GoatTVChannels.parseNow(Data(#"{"current": 5, "now": {"title": "A", "start": 2000, "end": 1000}, "next": "x"}"#.utf8))
        try expect(bad, NowInfo(current: nil, now: nil, next: nil))
        if (try? GoatTVChannels.parseNow(Data("[]".utf8))) != nil { throw Failed(description: "devia ter dado erro") }
    }

    static func goatTVKeys() throws {
        try expect(GoatTVChannels.encodeKey("k1"), "k1")
        try expect(GoatTVChannels.encodeKey("AZaz09-_~"), "AZaz09-_~")
        try expect(GoatTVChannels.encodeKey("news 24/hd"), "news%2024%2Fhd")
        try expect(GoatTVChannels.encodeKey(".."), "%2E%2E")
        try expect(GoatTVChannels.encodeKey("a?b#c%d+e&f"), "a%3Fb%23c%25d%2Be%26f")
        try expect(GoatTVChannels.encodeKey("ção"), "%C3%A7%C3%A3o")
        try expect(GoatTVChannels.encodeKey("\u{1F4FA}"), "%F0%9F%93%BA")
        try expect(GoatTVChannels.url(host: "192.168.1.5", "play", key: "a/b"), "http://192.168.1.5:6471/play/a%2Fb")
        try expect(GoatTVChannels.url(host: "tv.local", "channels"), "http://tv.local:6471/channels")

        try expect(GoatTVChannels.playOutcome(status: 200, refused: false), .done)
        try expect(GoatTVChannels.playOutcome(status: 404, refused: false), .notFound)
        try expect(GoatTVChannels.playOutcome(status: 409, refused: false), .retry)
        try expect(GoatTVChannels.playOutcome(status: 503, refused: false), .retry)
        try expect(GoatTVChannels.playOutcome(status: 0, refused: true), .retry)
        try expect(GoatTVChannels.playOutcome(status: 0, refused: false), .failed)
        try expect(GoatTVChannels.playOutcome(status: 500, refused: false), .failed)

        // Na Apple TV: pelo bundle id, senão pelo nome (IPA assinada com outro id).
        try expect(GoatTVChannels.appleApp(["x.goattv": "GoatTV", "systems.thegoat.goattv": "GoatTV"]), "systems.thegoat.goattv")
        try expect(GoatTVChannels.appleApp(["com.netflix": "Netflix", "x.goattv": "GoatTV"]), "x.goattv")
        try expect(GoatTVChannels.appleApp(["com.netflix": "Netflix"]), nil)
    }
}
