package cc.slokker.goatremote

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.slokker.goatremote.apple.CompanionCredentials
import cc.slokker.goatremote.apple.KeystoreBox
import cc.slokker.goatremote.data.AccountApi
import cc.slokker.goatremote.data.AccountSecrets
import cc.slokker.goatremote.data.AccountTv
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.SharedTvs
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.data.TvStore
import cc.slokker.goatremote.tv.IdentityStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Uma TV da conta com o GoatLauncher, que se pode comandar fora de casa. */
data class AwayTv(val id: String, val name: String, val online: Boolean)

/** A resposta de uma TV a um pedido feito fora de casa. */
sealed interface AwayReply {
    data class Json(val value: JSONObject) : AwayReply
    class Image(val jpeg: ByteArray) : AwayReply
    /** A TV respondeu que não deu ([reason]: o código dela), ou o pedido não chegou ([reason]: o código do servidor). */
    data class Failed(val reason: String) : AwayReply
}

/**
 * A conta GOAT no comando (opcional): entrar com o código do site, as TVs partilhadas por todos os telemóveis da conta
 * (as chaves de emparelhamento vão cifradas, ver [AccountSecrets]) e o comando fora de casa pelo GoatLauncher das TVs.
 * Sem conta, nada disto corre e o comando funciona como sempre, só na rede de casa.
 */
class AccountModel(
    private val context: Context,
    private val store: TvStore,
    private val identities: IdentityStore,
    private val scope: CoroutineScope,
    /** As TVs guardadas mudaram (vieram da conta, ou foram esquecidas noutro telemóvel). */
    private val onTvsChanged: (forgotten: List<String>) -> Unit,
) {
    /** O código a mostrar enquanto se entra (e o endereço do site, que se abre no navegador). */
    data class Pending(val code: String, val url: String)

    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val box by lazy { KeystoreBox() }
    private val api = AccountApi({ token })
    private val syncLock = Mutex()

    var signedIn by mutableStateOf(prefs.contains(TOKEN))
        private set
    var email by mutableStateOf(prefs.getString(EMAIL, null))
        private set
    var pending by mutableStateOf<Pending?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var awayTvs by mutableStateOf<List<AwayTv>>(emptyList())
        private set
    private var signInJob: Job? = null

    private val token: String?
        get() = prefs.getString(TOKEN, null)?.let { sealed ->
            runCatching { String(box.open(java.util.Base64.getDecoder().decode(sealed)), Charsets.UTF_8) }.getOrNull()
        }

    private fun saveToken(value: String) {
        prefs.edit().putString(TOKEN, java.util.Base64.getEncoder().encodeToString(box.seal(value.toByteArray(Charsets.UTF_8))))
            .putLong(REFRESHED_AT, System.currentTimeMillis()).apply()
    }

    // ---- Entrar e sair ----

    /** Pede um código ao site e espera que a pessoa o aprove lá (o ecrã abre o endereço no navegador). */
    fun signIn(deviceName: String) {
        signInJob?.cancel()
        problem = null
        signInJob = scope.launch {
            val start = api.start(deviceName)
            val body = start.json()
            val code = body?.optString("code")?.ifEmpty { null }
            val secret = body?.optString("device_secret")?.ifEmpty { null }
            val url = body?.optString("verification_url_complete")?.ifEmpty { null } ?: body?.optString("verification_url")?.ifEmpty { null }
            if (!start.ok || code == null || secret == null || url == null) {
                DebugLog.add("Account: start ${start.status} ${start.code ?: start.error ?: ""}")
                problem = Strings.couldntReachTheGoatAccount
                return@launch
            }
            pending = Pending(code, url)
            val expiresAt = System.currentTimeMillis() + body.optInt("expires_in", 600) * 1000L
            var interval = body.optInt("interval", 5).coerceAtLeast(2) * 1000L
            while (System.currentTimeMillis() < expiresAt) {
                delay(interval)
                val poll = api.poll(secret)
                when (poll.status) {
                    200 -> {
                        val p = poll.json() ?: continue
                        val newToken = p.optString("token").ifEmpty { null }
                        if (p.optString("status") == "approved" && newToken != null) {
                            saveToken(newToken)
                            val mail = p.optJSONObject("user")?.optString("email")?.ifEmpty { null }
                            prefs.edit().putString(EMAIL, mail).apply()
                            email = mail
                            signedIn = true
                            pending = null
                            DebugLog.add("Account: signed in")
                            sync()
                            refreshAwayTvs()
                            return@launch
                        }
                    }
                    404, 410 -> break
                    429 -> interval += 5_000
                }
            }
            pending = null
            problem = Strings.theCodeExpiredTryAgain
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        pending = null
    }

    /** Sai da conta neste telemóvel. As TVs ficam (continuam emparelhadas); deixam só de se partilhar daqui. */
    fun signOut() {
        val old = token
        clear()
        if (old != null) scope.launch { api.logout(old) }
    }

    private fun clear() {
        prefs.edit().clear().apply()
        signedIn = false
        email = null
        awayTvs = emptyList()
    }

    /** O token renova-se de semana a semana; 401 ou 404 querem dizer que o telemóvel foi desligado da conta no site. */
    private suspend fun refreshIfOld() {
        if (System.currentTimeMillis() - prefs.getLong(REFRESHED_AT, 0) < REFRESH_MS) return
        val reply = api.refresh()
        val renewed = reply.json()?.optString("token")?.ifEmpty { null }
        when {
            reply.ok && renewed != null -> saveToken(renewed)
            reply.status == 401 || reply.status == 404 -> signedOutElsewhere()
        }
    }

    private fun signedOutElsewhere() {
        DebugLog.add("Account: this phone was removed from the account")
        clear()
    }

    // ---- TVs partilhadas ----

    /**
     * Põe o telemóvel e a conta com as mesmas TVs (ao abrir a app, ao entrar, depois de emparelhar ou esquecer): as
     * que só estão na conta entram aqui, as que só estão aqui sobem, as esquecidas noutro telemóvel saem daqui.
     */
    fun syncSoon() {
        if (signedIn) scope.launch { sync() }
    }

    private suspend fun sync() = syncLock.withLock {
        if (!signedIn) return
        refreshIfOld()
        if (!signedIn) return
        val reply = api.settings(null)
        if (reply.status == 401) return signedOutElsewhere()
        val body = reply.json()
        if (!reply.ok || body == null) {
            DebugLog.add("Account: settings ${reply.status} ${reply.code ?: reply.error ?: ""}")
            return
        }
        val rev = body.optLong("account_rev")
        val account = AccountTv.all(body.optJSONObject("account"))
        val forgetting = stringSet(FORGETTING)
        val local = store.all
        val plan = SharedTvs.plan(local, account, stringSet(SYNCED), forgetting)
        val merge = JSONObject()
        // As que se esqueceram aqui sem rede saem agora da conta.
        for (id in forgetting) if (id in account) merge.put(id, JSONObject.NULL)
        for (tv in plan.upload) entryFor(tv)?.let { merge.put(tv.id, it.toJson()) }
        // O certificado fica guardado na primeira ligação: as que já estavam na conta sem ele levam-no agora.
        for (tv in local) if (tv.certSha256 != null && account[tv.id]?.let { it.cert == null && it.kind == TvKind.ANDROID } == true) {
            entryFor(tv)?.let { merge.put(tv.id, it.toJson()) }
        }
        val imported = plan.import.mapNotNull(::importTv)
        if (plan.forget.isNotEmpty()) {
            for (tv in plan.forget) {
                if (tv.kind == TvKind.APPLE) CompanionCredentials.delete(context, tv.id)
                store.remove(tv.id)
            }
            DebugLog.add("Account: ${plan.forget.size} TV(s) forgotten on another phone")
        }
        if (imported.isNotEmpty()) DebugLog.add("Account: ${imported.size} TV(s) from the account")
        var ok = true
        if (merge.length() > 0) {
            val patch = api.patchSettings(JSONObject().put("tvs", merge), rev)
            ok = patch.ok
            if (!ok) DebugLog.add("Account: save ${patch.status} ${patch.code ?: patch.error ?: ""}")
        }
        if (ok) {
            prefs.edit().putString(FORGETTING, "[]").apply()
            putStringSet(SYNCED, SharedTvs.syncedAfter(plan, store.all, account) - forgetting)
        }
        if (imported.isNotEmpty() || plan.forget.isNotEmpty()) onTvsChanged(plan.forget.map { it.id })
    }

    /** Esta TV foi esquecida aqui: sai também da conta (dos outros telemóveis). */
    fun tvForgotten(id: String) {
        if (!signedIn) return
        putStringSet(FORGETTING, stringSet(FORGETTING) + id)
        putStringSet(SYNCED, stringSet(SYNCED) - id)
        syncSoon()
    }

    /** A TV que se guarda na conta, com as chaves cifradas; null se não houver chaves (Apple TV sem credenciais). */
    private fun entryFor(tv: SavedTv): AccountTv? {
        val secret = when (tv.kind) {
            TvKind.ANDROID -> identities.export(tv.identity)?.let { (key, cert) ->
                JSONObject().put("key", b64(key)).put("cert", b64(cert))
            }
            TvKind.APPLE -> CompanionCredentials.load(context, tv.id)?.toJson()
        } ?: return null
        return AccountTv(tv.id, tv.name, tv.kind, tv.host, tv.port, AccountSecrets.seal(secret.toString().toByteArray(Charsets.UTF_8)),
            tv.certSha256)
    }

    private fun importTv(tv: AccountTv): SavedTv? {
        val secret = AccountSecrets.open(tv.sealed)?.let { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() } ?: return null
        val saved = when (tv.kind) {
            TvKind.ANDROID -> {
                val key = runCatching { unb64(secret.getString("key")) }.getOrNull() ?: return null
                val cert = runCatching { unb64(secret.getString("cert")) }.getOrNull() ?: return null
                val id = identities.import(key, cert) ?: return null
                val own = identities.idOf(identities.get())
                SavedTv(tv.id, tv.name, tv.host, TvKind.ANDROID, tv.port, tv.cert, identity = id.takeIf { it != own })
            }
            TvKind.APPLE -> {
                val creds = runCatching { CompanionCredentials.fromJson(secret) }.getOrNull() ?: return null
                CompanionCredentials.save(context, tv.id, creds)
                SavedTv(tv.id, tv.name, tv.host, TvKind.APPLE, tv.port)
            }
        }
        store.save(saved)
        return saved
    }

    // ---- Fora de casa ----

    /** As TVs da conta com o GoatLauncher (e se estão ligadas agora). */
    fun refreshAwayTvs() {
        if (!signedIn) return
        scope.launch {
            val reply = api.tvs()
            if (reply.status == 401) return@launch signedOutElsewhere()
            val items = reply.json()?.optJSONArray("items") ?: return@launch
            awayTvs = (0 until items.length()).mapNotNull { i ->
                val o = items.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifEmpty { null } ?: return@mapNotNull null
                AwayTv(id, o.optString("name").ifEmpty { "TV" }, o.optBoolean("online"))
            }
        }
    }

    /**
     * Pede [name] à TV [device] pelo servidor e espera a resposta (até um minuto). Os nomes: status, channels, play
     * {key}, open_app {package}, sleep, screenshot.
     */
    suspend fun ask(device: String, name: String, args: JSONObject? = null): AwayReply {
        val sent = api.command(device, name, args)
        if (sent.status == 401) {
            signedOutElsewhere()
            return AwayReply.Failed("signed_out")
        }
        val id = sent.json()?.optString("id")?.ifEmpty { null }
        if (!sent.ok || id == null) return AwayReply.Failed(sent.code ?: if (sent.status == 0) "offline" else "http_${sent.status}")
        val until = System.currentTimeMillis() + 70_000
        while (System.currentTimeMillis() < until) {
            val r = api.result(id)
            when (r.status) {
                200 -> {
                    val body = r.body ?: return AwayReply.Failed("empty")
                    return if (r.type?.startsWith("image/") == true) AwayReply.Image(body)
                    else r.json()?.let { AwayReply.Json(it) } ?: AwayReply.Failed("bad_result")
                }
                202 -> continue
                422 -> return AwayReply.Failed(r.json()?.optString("reason")?.ifEmpty { null } ?: "failed")
                0 -> delay(2_000)
                else -> return AwayReply.Failed(r.code ?: "http_${r.status}")
            }
        }
        return AwayReply.Failed("command_expired")
    }

    private fun stringSet(key: String): Set<String> = runCatching {
        val a = JSONArray(prefs.getString(key, "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun putStringSet(key: String, value: Set<String>) {
        prefs.edit().putString(key, JSONArray(value.sorted()).toString()).apply()
    }

    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = java.util.Base64.getDecoder().decode(s)

    companion object {
        private const val TOKEN = "token"
        private const val EMAIL = "email"
        private const val REFRESHED_AT = "refreshedAt"
        private const val SYNCED = "synced"
        private const val FORGETTING = "forgetting"
        private const val REFRESH_MS = 7L * 24 * 3600 * 1000
    }
}
