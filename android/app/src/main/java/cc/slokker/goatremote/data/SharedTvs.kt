package cc.slokker.goatremote.data

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * Cifra o que o comando guarda na conta (as chaves de emparelhamento das TVs) antes de ir para o servidor: AES-256-GCM,
 * IV ao acaso. O caminho já vai em HTTPS; isto é para o que fica guardado (quem só tiver a base de dados não as lê).
 * A chave vem com a app, a mesma no Android e no iPhone (os telemóveis entram na conta com um código do site e não
 * partilham outro segredo), como a chave do TMDB do GoatLauncher.
 *
 * Formato: `v1:` + base64(IV de 12 bytes + texto cifrado com a etiqueta). Outro prefixo, ou dados estragados, dão null.
 */
object AccountSecrets {
    private const val PREFIX = "v1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    /** Mudá-la torna ilegível o que já está na conta (subir a versão). Igual em RemoteCore/AccountSecrets.swift. */
    private val KEY = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest("GoatRemote · account secrets · v1 · 3d81c5a7e2".toByteArray(Charsets.UTF_8)),
        "AES",
    )

    fun seal(plain: ByteArray, random: SecureRandom = SecureRandom()): String {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, KEY, GCMParameterSpec(TAG_BITS, iv)) }
        return PREFIX + java.util.Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain))
    }

    fun open(sealed: String): ByteArray? {
        if (!sealed.startsWith(PREFIX)) return null
        return runCatching {
            val bytes = java.util.Base64.getDecoder().decode(sealed.substring(PREFIX.length))
            if (bytes.size <= IV_BYTES) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                .apply { init(Cipher.DECRYPT_MODE, KEY, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES)) }
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        }.getOrNull()
    }
}

/**
 * Uma TV guardada na conta (em `account.tvs.<id>`), para os outros telemóveis da casa: o nome, o tipo, o endereço e,
 * cifradas, as chaves com que foi emparelhada ([secret]: na Android TV `{key, cert}`, na Apple TV as credenciais).
 */
data class AccountTv(
    val id: String,
    val name: String,
    val kind: TvKind,
    val host: String,
    val port: Int?,
    val sealed: String,
    /** O SHA-256 do certificado da TV (Android TV), para o outro telemóvel só aceitar essa TV. */
    val cert: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("kind", kind.name.lowercase()).put("host", host)
        .put("sealed", sealed).apply {
            port?.let { put("port", it) }
            cert?.let { put("cert", it) }
        }

    companion object {
        const val MAX_ID = 256
        private val CERT = Regex("[0-9a-f]{64}")

        fun fromJson(id: String, o: JSONObject): AccountTv? {
            if (id.isEmpty() || id.length > MAX_ID) return null
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
            val kind = when (o.optString("kind")) {
                "android" -> TvKind.ANDROID
                "apple" -> TvKind.APPLE
                else -> return null
            }
            val host = o.optString("host").takeIf { it.isNotBlank() } ?: return null
            val sealed = o.optString("sealed").takeIf { it.startsWith("v1:") } ?: return null
            val port = (o.opt("port") as? Number)?.toInt()?.takeIf { it in 1..65535 }
            val cert = o.optString("cert").takeIf { CERT.matches(it) }
            return AccountTv(id, name.take(200), kind, host.take(256), port, sealed, cert)
        }

        /** As TVs de `account.tvs` (as estragadas ficam de fora). */
        fun all(account: JSONObject?): Map<String, AccountTv> {
            val tvs = account?.optJSONObject("tvs") ?: return emptyMap()
            return tvs.keys().asSequence().mapNotNull { id -> (tvs.opt(id) as? JSONObject)?.let { fromJson(id, it) } }.associateBy { it.id }
        }
    }
}

/** O que fazer para a conta e o telemóvel ficarem com as mesmas TVs (ver [SharedTvs.plan]). */
data class TvSyncPlan(
    /** Da conta para o telemóvel. */
    val import: List<AccountTv>,
    /** Do telemóvel para a conta. */
    val upload: List<SavedTv>,
    /** Esquecidas noutro telemóvel: saem também deste. */
    val forget: List<SavedTv>,
)

object SharedTvs {
    /**
     * Compara as TVs do telemóvel com as da conta. [synced] são as que estavam nas duas na última vez: se uma delas já
     * não está na conta, foi esquecida noutro telemóvel e esquece-se aqui; uma TV só deste telemóvel sobe para a conta;
     * uma só da conta (que não está a ser esquecida aqui, em [forgetting]) entra no telemóvel.
     */
    fun plan(local: List<SavedTv>, account: Map<String, AccountTv>, synced: Set<String>, forgetting: Set<String> = emptySet()): TvSyncPlan {
        val localIds = local.map { it.id }.toSet()
        return TvSyncPlan(
            import = account.values.filter { it.id !in localIds && it.id !in forgetting }.sortedBy { it.id },
            upload = local.filter { it.id !in account && it.id !in synced },
            forget = local.filter { it.id !in account && it.id in synced },
        )
    }

    /** As TVs que ficam marcadas como estando nas duas, depois de aplicar [plan]. */
    fun syncedAfter(plan: TvSyncPlan, local: List<SavedTv>, account: Map<String, AccountTv>): Set<String> {
        val forgotten = plan.forget.map { it.id }.toSet()
        return (local.map { it.id }.filter { it in account && it !in forgotten } + plan.import.map { it.id } + plan.upload.map { it.id }).toSet()
    }
}

/**
 * A chave privada RSA nos dois formatos: PKCS#8 (o do Java/Android) e PKCS#1 (o do iPhone e o da conta). Na conta vai
 * sempre o PKCS#1, para o iPhone a poder usar tal como vem.
 */
object RsaKeyFormat {
    /** O prefixo DER de um PKCS#8 RSA sem parâmetros: SEQ { INT 0, SEQ { rsaEncryption, NULL }, OCTET STRING { … } }. */
    private val ALGORITHM = byteArrayOf(
        0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00,
    )

    fun pkcs1ToPkcs8(pkcs1: ByteArray): ByteArray {
        val version = byteArrayOf(0x02, 0x01, 0x00)
        val octets = byteArrayOf(0x04) + length(pkcs1.size) + pkcs1
        val inner = version + ALGORITHM + octets
        return byteArrayOf(0x30) + length(inner.size) + inner
    }

    /** O PKCS#1 de dentro de um PKCS#8 RSA, ou null se não for um. */
    fun pkcs8ToPkcs1(pkcs8: ByteArray): ByteArray? = runCatching {
        var i = 0
        fun readLength(): Int {
            val first = pkcs8[i++].toInt() and 0xFF
            if (first < 0x80) return first
            var n = 0
            repeat(first and 0x7F) { n = (n shl 8) or (pkcs8[i++].toInt() and 0xFF) }
            return n
        }
        if (pkcs8[i++] != 0x30.toByte()) return null
        readLength()
        if (pkcs8[i++] != 0x02.toByte()) return null
        val intLength = readLength()
        i += intLength
        if (pkcs8[i] != 0x30.toByte()) return null
        val algorithmStart = i
        i++
        val algorithmLength = readLength()
        i += algorithmLength
        if (!pkcs8.copyOfRange(algorithmStart, i).contentEquals(ALGORITHM)) return null
        if (pkcs8[i++] != 0x04.toByte()) return null
        val n = readLength()
        pkcs8.copyOfRange(i, i + n).takeIf { it.size == n }
    }.getOrNull()

    private fun length(n: Int): ByteArray = when {
        n < 0x80 -> byteArrayOf(n.toByte())
        n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
        n < 0x10000 -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        else -> byteArrayOf(0x83.toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    }
}
