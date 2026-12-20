package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A Panasonic VIERA TV over its network remote (SOAP on HTTP port 55000). Sets from 2019 on encrypt every command:
 * they show a 4-digit PIN once and give an application id and a key to keep ("appId\nkey"); older sets need nothing.
 * The encryption is panasonic-viera's (MIT).
 */
class PanasonicLink(
    private val host: String,
    kept: String?,
    private val port: Int = PORT,
    log: (String) -> Unit = DebugLog::add,
) : BrandLink(log), PinPairing {
    private var appId: String? = null
    private var keyword: String? = null
    private var challenge: ByteArray? = null
    private var session: VieraCrypto.Session? = null
    private var sessionId: String? = null
    private var sequence = 0
    /** One SOAP call at a time: the encrypted ones are numbered. */
    private val calls = Mutex()
    private var playing = false
    private var failures = 0

    init {
        kept?.split('\n')?.takeIf { it.size == 2 && it[0].isNotEmpty() }?.let { (id, key) ->
            appId = id
            keyword = key
        }
    }

    override val keep: String? get() = if (appId != null && keyword != null) "$appId\n$keyword" else ""

    private suspend fun encrypted(): Boolean =
        BrandHttp.call(LanHttp.url(host, port, "nrc/sdd_0.xml"), timeoutMs = 3000).body?.contains("X_GetEncryptSessionId") == true

    override suspend fun showPin(): Boolean {
        if (!encrypted()) {
            log("Panasonic: no pairing needed (older set)")
            return false
        }
        val reply = soap(NRC, NETWORK, "X_DisplayPinCode", "<X_DeviceName>GoatRemote</X_DeviceName>", element = "u", plain = true)
        if (reply.status != 200) throw UnreachableException(soapError(reply) ?: "HTTP ${reply.status}")
        val key = Xml.tag(reply.body.orEmpty(), "X_ChallengeKey") ?: throw UnreachableException("no challenge")
        challenge = Base64.getDecoder().decode(key)
        return true
    }

    override suspend fun sendPin(pin: String) {
        val iv = challenge ?: throw UnreachableException("no pairing started")
        val keys = VieraCrypto.pinKeys(iv)
        val info = VieraCrypto.encrypt("<X_PinCode>$pin</X_PinCode>", keys)
        val reply = soap(NRC, NETWORK, "X_RequestAuth", "<X_AuthInfo>$info</X_AuthInfo>", element = "u", plain = true)
        if (reply.status != 200) {
            log("Panasonic: pairing refused (${soapError(reply)})")
            throw WrongPinException()
        }
        val result = Xml.tag(reply.body.orEmpty(), "X_AuthResult") ?: throw WrongPinException()
        val data = VieraCrypto.decrypt(result, keys)
        appId = Xml.tag(data, "X_ApplicationId") ?: throw WrongPinException()
        keyword = Xml.tag(data, "X_Keyword") ?: throw WrongPinException()
    }

    override suspend fun connect() {
        val id = appId
        val key = keyword
        if (id != null && key != null) {
            val keys = VieraCrypto.sessionKeys(key)
            val info = VieraCrypto.encrypt("<X_ApplicationId>$id</X_ApplicationId>", keys)
            val reply = soap(NRC, NETWORK, "X_GetEncryptSessionId", "<X_ApplicationId>$id</X_ApplicationId><X_EncInfo>$info</X_EncInfo>",
                element = "u", plain = true)
            when (reply.status) {
                200 -> Unit
                0 -> throw UnreachableException("no answer on $port")
                else -> throw NotPairedException()
            }
            val result = Xml.tag(reply.body.orEmpty(), "X_EncResult") ?: throw NotPairedException()
            sessionId = Xml.tag(VieraCrypto.decrypt(result, keys), "X_SessionId") ?: throw NotPairedException()
            session = keys
            sequence = 1
        } else {
            if (encrypted()) throw NotPairedException()
            if (volume() == null) throw UnreachableException("no answer on $port")
        }
        _state.value = _state.value.copy(vendor = "Panasonic", volumeControl = true, isOn = true)
        log("Panasonic: connected${if (session != null) " (encrypted)" else ""}")
        scope.launch { apps() }
        scope.launch { watch() }
    }

    private suspend fun volume(): Int? {
        val reply = soap(DMR, RENDERING, "GetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel>", plain = true, timeoutMs = 3000)
        return if (reply.status == 200) Xml.tag(reply.body.orEmpty(), "CurrentVolume")?.toIntOrNull() else null
    }

    private suspend fun watch() {
        while (!closed) {
            delay(WATCH_MS)
            val volume = volume()
            if (volume == null) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
                continue
            }
            failures = 0
            val mute = soap(DMR, RENDERING, "GetMute", "<InstanceID>0</InstanceID><Channel>Master</Channel>", plain = true, timeoutMs = 3000)
            _state.value = _state.value.copy(volume = volume, maxVolume = 100,
                muted = Xml.tag(mute.body.orEmpty(), "CurrentMute")?.let { it != "0" })
        }
    }

    /** "vc_app" entries: product_id=<16 characters>'<name>'. */
    private suspend fun apps() {
        val body = soap(NRC, NETWORK, "X_GetAppList", "").body ?: return
        val apps = Regex("product_id=([0-9A-Fa-f]+)(?:&apos;|')([^&'<]*)").findAll(body).map {
            TvApp(it.groupValues[1], Xml.unescape(it.groupValues[2]).ifEmpty { it.groupValues[1] })
        }.distinctBy { it.pkg }.toList()
        if (apps.isNotEmpty()) onApps?.invoke(apps.sortedBy { it.label.lowercase() })
    }

    override fun key(key: Key, direction: KeyDirection) {
        if (direction == KeyDirection.END_LONG) return
        var name = BrandKeys.panasonic(key) ?: return log("Panasonic: no key for $key")
        if (key == Key.PLAY_PAUSE) {
            playing = !playing
            if (!playing) name = "NRC_PAUSE-ONOFF"
        }
        queue {
            val reply = soap(NRC, NETWORK, "X_SendKey", "<X_KeyEvent>$name</X_KeyEvent>", timeoutMs = 3000)
            if (reply.status != 200) log("Panasonic: key $name → HTTP ${reply.status}")
        }
    }

    override fun text(text: String) = log("Panasonic: no typing on this TV")

    override fun openApp(id: String) = queue {
        soap(NRC, NETWORK, "X_LaunchApp", "<X_AppType>vc_app</X_AppType><X_LaunchKeyword>product_id=$id</X_LaunchKeyword>")
    }

    /**
     * One SOAP call. With a session (encrypted sets), the network remote's commands go inside X_EncryptedCommand and
     * their answer comes back encrypted; [plain] calls (pairing, volume) go as they are.
     */
    private suspend fun soap(path: String, urn: String, action: String, params: String, element: String = "m", plain: Boolean = false,
                             timeoutMs: Int = 5000): BrandHttp.Reply = calls.withLock {
        val keys = session
        val id = sessionId
        var name = action
        var body = params
        var tag = element
        val wrap = !plain && urn == NETWORK && keys != null && id != null
        if (wrap) {
            sequence++
            val inner = "<X_SessionId>$id</X_SessionId><X_SequenceNumber>%08d</X_SequenceNumber>".format(sequence) +
                "<X_OriginalCommand><u:$action xmlns:u=\"urn:$urn\">$params</u:$action></X_OriginalCommand>"
            name = "X_EncryptedCommand"
            body = "<X_ApplicationId>$appId</X_ApplicationId><X_EncInfo>${VieraCrypto.encrypt(inner, keys!!)}</X_EncInfo>"
            tag = "u"
        }
        val envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><$tag:$name xmlns:$tag=\"urn:$urn\">$body</$tag:$name></s:Body></s:Envelope>"
        val reply = BrandHttp.call(LanHttp.url(host, port, path), "POST", envelope,
            mapOf("Content-Type" to "text/xml; charset=utf-8", "SOAPACTION" to "\"urn:$urn#$name\""), timeoutMs)
        if (wrap && reply.status != 200) sequence--
        if (wrap && reply.status == 200) {
            val result = Xml.tag(reply.body.orEmpty(), "X_EncResult")
            return@withLock if (result != null) BrandHttp.Reply(200, VieraCrypto.decrypt(result, keys!!), reply.headers) else reply
        }
        reply
    }

    private fun soapError(reply: BrandHttp.Reply): String? {
        val body = reply.body.orEmpty()
        return Xml.tag(body, "errorDescription") ?: Xml.tag(body, "errorCode")
    }

    companion object {
        const val PORT = 55000
        private const val WATCH_MS = 4000L
        private const val NRC = "nrc/control_0"
        private const val DMR = "dmr/control_0"
        private const val NETWORK = "panasonic-com:service:p00NetworkControl:1"
        private const val RENDERING = "schemas-upnp-org:service:RenderingControl:1"
    }
}

/** Panasonic's command encryption: AES-128-CBC with zero padding, then HMAC-SHA-256 over the cipher text. */
object VieraCrypto {
    class Session(val key: ByteArray, val iv: ByteArray, val hmacKey: ByteArray)

    /** The keys for the pairing, from the TV's challenge (key = the challenge's bytes inverted and reordered). */
    fun pinKeys(iv: ByteArray): Session {
        val key = ByteArray(16)
        for (i in 0 until 16 step 4) {
            key[i] = iv[i + 3].toInt().inv().toByte()
            key[i + 1] = iv[i + 2].toInt().inv().toByte()
            key[i + 2] = iv[i + 1].toInt().inv().toByte()
            key[i + 3] = iv[i].toInt().inv().toByte()
        }
        val hmac = ByteArray(32)
        for (i in 0 until 32 step 4) {
            hmac[i] = (MASK[i] xor iv[(i + 2) and 0xF].toInt()).toByte()
            hmac[i + 1] = (MASK[i + 1] xor iv[(i + 3) and 0xF].toInt()).toByte()
            hmac[i + 2] = (MASK[i + 2] xor iv[i and 0xF].toInt()).toByte()
            hmac[i + 3] = (MASK[i + 3] xor iv[(i + 1) and 0xF].toInt()).toByte()
        }
        return Session(key, iv, hmac)
    }

    /** The keys for the commands, from the keyword the TV gave when paired. */
    fun sessionKeys(keyword: String): Session {
        val iv = Base64.getDecoder().decode(keyword)
        val key = ByteArray(16)
        for (i in 0 until 16 step 4) {
            key[i] = iv[i + 2]
            key[i + 1] = iv[i + 3]
            key[i + 2] = iv[i]
            key[i + 3] = iv[i + 1]
        }
        return Session(key, iv, iv + iv)
    }

    /** 12 random bytes, the length (4 bytes, big-endian), the text, zeros to a 16-byte block; then the HMAC. */
    fun encrypt(text: String, s: Session, random: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) }): String {
        val data = text.toByteArray(Charsets.ISO_8859_1)
        val plain = random + ByteBuffer.allocate(4).putInt(data.size).array() + data
        val padded = plain.copyOf((plain.size + 15) / 16 * 16)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(s.key, "AES"), IvParameterSpec(s.iv))
        }.doFinal(padded)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(s.hmacKey, "HmacSHA256")) }.doFinal(cipher)
        return Base64.getEncoder().encodeToString(cipher + mac)
    }

    /**
     * The text after the 16-byte header, as long as the header says (or up to the first zero when the length is off). The
     * HMAC at the end is not checked, as in the TV's own app.
     */
    fun decrypt(base64: String, s: Session): String {
        val data = Base64.getDecoder().decode(base64.trim())
        val whole = data.copyOf(data.size / 16 * 16)
        val plain = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(s.key, "AES"), IvParameterSpec(s.iv))
        }.doFinal(whole)
        if (plain.size <= 16) return ""
        val text = plain.copyOfRange(16, plain.size)
        val length = ByteBuffer.wrap(plain, 12, 4).int
        val end = if (length in 0..text.size) length else text.indexOf(0).let { if (it < 0) text.size else it }
        return String(text, 0, end, Charsets.ISO_8859_1)
    }

    /** From the TV makers' library (libtvconnect), as panasonic-viera has it. */
    private val MASK = intArrayOf(
        0x15, 0xC9, 0x5A, 0xC2, 0xB0, 0x8A, 0xA7, 0xEB, 0x4E, 0x22, 0x8F, 0x81, 0x1E, 0x34, 0xD0, 0x4F,
        0xA5, 0x4B, 0xA7, 0xDC, 0xAC, 0x98, 0x79, 0xFA, 0x8A, 0xCD, 0xA3, 0xFC, 0x24, 0x4F, 0x38, 0x54,
    )
}
