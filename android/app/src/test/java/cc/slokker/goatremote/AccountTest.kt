package cc.slokker.goatremote

import cc.slokker.goatremote.data.AccountSecrets
import cc.slokker.goatremote.data.AccountTv
import cc.slokker.goatremote.data.RsaKeyFormat
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.SharedTvs
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.Identity
import cc.slokker.goatremote.tv.IdentityStore
import java.nio.file.Files
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.PKCS8EncodedKeySpec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A conta GOAT: as chaves cifradas, as TVs guardadas na conta e como o telemóvel se acerta com elas (contracts/account). */
class AccountTest {
    private val secrets = Contracts.obj("account/secrets.json")
    private val tvs = Contracts.obj("account/tvs.json")

    @Test
    fun keyIsTheContractOne() {
        val digest = MessageDigest.getInstance("SHA-256").digest(secrets.getString("keyText").toByteArray(Charsets.UTF_8))
        assertEquals(secrets.getString("keySha256"), digest.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun opensTheContractValue() {
        assertEquals(secrets.getString("plain"), AccountSecrets.open(secrets.getString("sealed"))?.toString(Charsets.UTF_8))
    }

    @Test
    fun unreadableValuesGiveNull() {
        val bad = secrets.getJSONArray("unreadable")
        for (i in 0 until bad.length()) assertNull(bad.getString(i), AccountSecrets.open(bad.getString(i)))
    }

    @Test
    fun sealAndOpen() {
        val plain = "olá TV".toByteArray(Charsets.UTF_8)
        val a = AccountSecrets.seal(plain)
        val b = AccountSecrets.seal(plain)
        assertNotEquals("a new IV each time", a, b)
        assertArrayEquals(plain, AccountSecrets.open(a))
        assertArrayEquals(plain, AccountSecrets.open(b))
    }

    @Test
    fun accountEntries() {
        val entries = tvs.getJSONArray("entries")
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            val tv = AccountTv.fromJson(e.getString("id"), e.getJSONObject("value"))
            assertEquals(e.getString("id"), e.getBoolean("valid"), tv != null)
            if (tv == null) continue
            val value = e.getJSONObject("value")
            assertEquals(value.getString("name"), tv.name)
            assertEquals(value.getString("kind"), tv.kind.name.lowercase())
            val port = if (e.has("port")) e.opt("port").takeUnless { it == JSONObject.NULL } else value.opt("port")
            assertEquals(e.getString("id"), (port as? Number)?.toInt(), tv.port)
            if (e.has("cert")) assertEquals(e.getString("id"), e.opt("cert").takeUnless { it == JSONObject.NULL }, tv.cert)
            // E volta ao mesmo JSON.
            assertEquals(tv, AccountTv.fromJson(tv.id, tv.toJson()))
        }
    }

    @Test
    fun plans() {
        val plans = tvs.getJSONArray("plans")
        fun ids(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        for (i in 0 until plans.length()) {
            val p = plans.getJSONObject(i)
            val name = p.getString("name")
            val local = ids(p.getJSONArray("local")).map { SavedTv(it, it, "1.2.3.4") }
            val account = ids(p.getJSONArray("account")).associateWith { AccountTv(it, it, TvKind.ANDROID, "1.2.3.4", null, "v1:AAAA") }
            val plan = SharedTvs.plan(local, account, ids(p.getJSONArray("synced")).toSet(), ids(p.getJSONArray("forgetting")).toSet())
            assertEquals(name, ids(p.getJSONArray("import")), plan.import.map { it.id })
            assertEquals(name, ids(p.getJSONArray("upload")), plan.upload.map { it.id })
            assertEquals(name, ids(p.getJSONArray("forget")), plan.forget.map { it.id })
            assertEquals(name, ids(p.getJSONArray("syncedAfter")).toSet(), SharedTvs.syncedAfter(plan, local, account))
        }
    }

    @Test
    fun rsaKeyFormats() {
        val identity = Identity.generate()
        val pkcs8 = identity.privateKey.encoded
        val pkcs1 = RsaKeyFormat.pkcs8ToPkcs1(pkcs8)
        assertNotNull(pkcs1)
        val back = RsaKeyFormat.pkcs1ToPkcs8(pkcs1!!)
        assertEquals(identity.privateKey, KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(back)))
        assertNull(RsaKeyFormat.pkcs8ToPkcs1(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun anotherPhonesIdentity() {
        val dir = Files.createTempDirectory("identity").toFile()
        try {
            val mine = IdentityStore(java.io.File(dir, "identity"))
            val theirs = Identity.generate()
            val key = RsaKeyFormat.pkcs8ToPkcs1(theirs.privateKey.encoded)!!
            val id = mine.import(key, theirs.certificate.encoded)!!
            assertNotEquals(mine.idOf(mine.get()), id)
            assertEquals(theirs.certificate, mine.get(id).certificate)
            // Lida outra vez do disco, noutra instância.
            val again = IdentityStore(java.io.File(dir, "identity"))
            assertEquals(theirs.certificate, again.get(id).certificate)
            assertEquals(mine.get().certificate, again.get(null).certificate)
            // A própria importada é a própria; uma desconhecida cai na própria.
            val (ownKey, ownCert) = again.export(null)!!
            assertEquals(again.idOf(again.get()), again.import(ownKey, ownCert))
            assertEquals(again.get().certificate, again.get("0000000000000000").certificate)
            assertEquals(theirs.certificate.encoded.toList(), again.export(id)!!.second.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
