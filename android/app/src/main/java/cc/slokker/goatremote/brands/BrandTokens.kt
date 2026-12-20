package cc.slokker.goatremote.brands

import android.content.Context
import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.apple.KeystoreBox
import java.util.Base64

/**
 * What a TV of another brand gave when its owner let the phone in (Samsung's token, LG's client key, the PIN pairing's
 * keys of VIZIO, Philips and Panasonic): one text per TV, sealed with the same Keystore key as the Apple TV
 * credentials. If the Keystore fails it stays as it is, so the TV doesn't have to be paired again because of it.
 */
class BrandTokens private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val box = KeystoreBox()

    fun get(tvId: String): String? {
        val saved = prefs.getString(tvId, null) ?: return null
        if (saved.startsWith(PLAIN)) return saved.removePrefix(PLAIN)
        return runCatching { String(box.open(Base64.getDecoder().decode(saved)), Charsets.UTF_8) }
            .onFailure { DebugLog.add("Brand token: can't decrypt ($it)") }.getOrNull()
    }

    fun put(tvId: String, token: String) {
        val sealed = runCatching { Base64.getEncoder().encodeToString(box.seal(token.toByteArray(Charsets.UTF_8))) }
            .onFailure { DebugLog.add("Brand token: Keystore failed ($it)") }.getOrNull()
        prefs.edit().putString(tvId, sealed ?: (PLAIN + token)).commit()
    }

    fun delete(tvId: String) {
        prefs.edit().remove(tvId).commit()
    }

    companion object {
        private const val PREFS = "brand_tokens"
        private const val PLAIN = "plain:"
        @Volatile private var instance: BrandTokens? = null

        fun of(context: Context): BrandTokens = instance ?: synchronized(this) {
            instance ?: BrandTokens(context.applicationContext).also { instance = it }
        }
    }
}
