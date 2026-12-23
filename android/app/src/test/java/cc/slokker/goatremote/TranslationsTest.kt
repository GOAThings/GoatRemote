package cc.slokker.goatremote

import java.io.File
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As traduções (ios/RemoteCore/.../Resources/translations, as mesmas no iPhone): todas as línguas com todos os textos. */
class TranslationsTest {
    private val dir = File(Contracts.dir, "../ios/RemoteCore/Sources/RemoteCore/Resources/translations")
    private val languages = listOf("ar", "de", "es", "fr", "hi", "id", "it", "ja", "ko", "pt-BR", "ru", "tr", "zh-Hans", "pl", "nl", "ro", "uk", "el", "sv")

    private fun table(language: String): Map<String, String> {
        val json = JSONObject(File(dir, "$language.json").readText())
        return json.keys().asSequence().associateWith { json.getString(it) }
    }

    private fun placeholders(text: String) = Regex("\\{\\d}").findAll(text).map { it.value }.toList().sorted()

    @Test
    fun everyLanguageHasEveryText() {
        val strings = Contracts.obj("strings.json").getJSONObject("strings")
        val english = strings.keys().asSequence().flatMap { key ->
            val e = strings.getJSONObject(key)
            listOfNotNull(e.getString("en"), e.optJSONObject("android")?.optString("en")?.ifEmpty { null },
                e.optJSONObject("ios")?.optString("en")?.ifEmpty { null })
        }.map { it.replace("{phone}", "phone") }.toSet()
        val first = table(languages.first()).keys
        for (language in languages) {
            val table = table(language)
            assertEquals("$language has the same texts as ${languages.first()}", first, table.keys)
            for ((en, text) in table) {
                assertTrue("$language: empty for $en", text.isNotBlank())
                assertEquals("$language: placeholders of $en", placeholders(en), placeholders(text))
            }
        }
        val missing = english.filter { it !in first && it.replace("phone", "iPhone") !in first }
        assertTrue("not translated: $missing", missing.isEmpty())
        // A text that names the device is there for a tablet and an iPad too (the Local Network hint only for the iPad).
        val lower = first.map { it.lowercase() }.toSet()
        val named = english.map { it.lowercase() }.filter { "phone" in it }
        assertTrue(named.size >= 4)
        for (text in named) for (word in listOf("tablet", "ipad")) {
            if (word == "tablet" && "local network" in text) continue
            assertTrue("not translated: $text for $word", text.replace("phone", word) in lower)
        }
    }

    @Test
    fun pickUsesTheLanguage() {
        assertEquals("Cima", Translations.pick("Up", "Cima", "pt"))
        assertEquals("Up", Translations.pick("Up", "Cima", "en"))
        assertEquals(table("de")["Up"], Translations.pick("Up", "Cima", "de"))
        // Sem tradução: o inglês; no Brasil, o português.
        assertEquals("No such text", Translations.pick("No such text", "Não há", "de"))
        assertEquals("Não há", Translations.pick("No such text", "Não há", "pt-BR"))
        assertEquals("Up", Translations.pick("Up", "Cima", "xx"))
    }

    @Test
    fun languageCodes() {
        assertEquals("pt", Translations.language(Locale.forLanguageTag("pt-PT")))
        assertEquals("pt-BR", Translations.language(Locale.forLanguageTag("pt-BR")))
        assertEquals("zh-Hans", Translations.language(Locale.forLanguageTag("zh-CN")))
        assertEquals("id", Translations.language(Locale.forLanguageTag("id-ID")))
        assertEquals("de", Translations.language(Locale.GERMANY))
    }

    @Test
    fun templates() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            assertEquals("Forget Sala?", Lf("Forget {0}?", "Esquecer {0}?", "Sala"))
            Locale.setDefault(Locale.forLanguageTag("pt-PT"))
            assertEquals("Esquecer Sala?", Lf("Forget {0}?", "Esquecer {0}?", "Sala"))
            Locale.setDefault(Locale.GERMANY)
            assertEquals(table("de").getValue("Forget {0}?").replace("{0}", "Sala"), Lf("Forget {0}?", "Esquecer {0}?", "Sala"))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
