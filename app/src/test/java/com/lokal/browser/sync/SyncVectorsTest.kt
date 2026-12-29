package com.lokal.browser.sync

import com.lokal.browser.data.MainName
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.FolderTexts
import com.lokal.browser.l10n.L
import com.lokal.browser.l10n.MadeUpTexts
import com.lokal.browser.l10n.Russian
import com.lokal.browser.profiles.ProfileVault
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64

/** The PC's examples: `sync-vectors.json` is a copy of ../MyBrowserWindows/docs/sync-vectors.json (its commit — docs/agents/SYNC.md). */
class SyncVectorsTest {
    private val text = javaClass.getResource("/sync-vectors.json")!!.readText()
    private val vectors = JSONObject(text)
    private val key = vectors.getJSONObject("deriveKey").getString("keyHex").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

    @Test fun deriveKey() {
        val v = vectors.getJSONObject("deriveKey")
        assertEquals(v.getString("saltHex"), SyncCrypto.hex(SyncCrypto.salt(v.getString("bucket"), v.getString("folder"))))
        assertEquals(v.getString("keyHex"), SyncCrypto.hex(SyncCrypto.deriveKey(v.getString("password"), v.getString("bucket"), v.getString("folder"))))
        // NFKC: "Ⅳ" and "IV" are one password.
        assertArrayEquals(key, SyncCrypto.deriveKey(v.getString("password").replace("Ⅳ", "IV"), v.getString("bucket"), v.getString("folder")))
        // The same through the fields of the settings.
        val connection = SyncConnection("https://s3.cloud.ru", "ru-central-1", "tenant", " test-bucket ", " /mybrowser/ ", "keyid", "secret", v.getString("password"))
        assertArrayEquals(key, connection.deriveKey())
        assertEquals("tenant:keyid", connection.accessKey)
        assertNull(connection.problem())
    }

    @Test fun hash() = vectors.getJSONObject("hash").let { assertEquals(it.getString("value"), SyncCrypto.hash(it.getString("utf8").toByteArray())) }

    @Test fun sealedFiles() {
        val all = vectors.getJSONArray("sealedFiles").objects()
        assertEquals(2, all.size)
        for (v in all) {
            val name = v.getString("name")
            val file = Base64.getDecoder().decode(v.getString("base64"))
            assertEquals(v.getString("plainUtf8"), String(SyncCrypto.open(key, name, file)))
            // Under another name, with another key, spoiled.
            assertThrows(SyncPasswordException::class.java) { SyncCrypto.open(key, name + "2", file) }
            assertThrows(SyncPasswordException::class.java) { SyncCrypto.open(ByteArray(32), name, file) }
            assertThrows(SyncPasswordException::class.java) { SyncCrypto.open(key, name, file.copyOf().also { it[40]++ }) }
            assertThrows(SyncException::class.java) { SyncCrypto.open(key, name, file.copyOf(20)) }
            // Ours: the same layout, a different cipher every time.
            val ours = SyncCrypto.seal(key, name, v.getString("plainUtf8").toByteArray())
            assertEquals("MBS1", String(ours, 0, 4))
            assertEquals(v.getString("plainUtf8"), String(SyncCrypto.open(key, name, ours)))
            assertNotEquals(ours.toList(), SyncCrypto.seal(key, name, v.getString("plainUtf8").toByteArray()).toList())
        }
    }

    @Test fun passwordProfile() {
        val v = vectors.getJSONObject("passwordProfile")
        val crypto = ProfileCrypto.fromJson(v.getJSONObject("crypto"))
        assertNull(ProfileVault.unlock(crypto, v.getString("password") + " "))
        val private = ProfileVault.unlock(crypto, v.getString("password"))!!
        assertEquals(v.getString("privateKeyPkcs8Sha256Hex"), SyncCrypto.hex(SyncCrypto.sha256(private)))
        val content = SyncCrypto.open(key, v.getString("name"), Base64.getDecoder().decode(v.getString("base64")))
        assertEquals(1, content[0].toInt())
        assertEquals(v.getString("plainUtf8"), String(ProfileVault.open(content.copyOfRange(1, content.size), private)))
    }

    @Test fun s3Requests() {
        val v = vectors.getJSONObject("s3Requests")
        val client = S3Client(v.getString("endpoint"), v.getString("region"), "test-bucket", v.getString("accessKey"), v.getString("secretKey"))
        val all = v.getJSONArray("requests").objects()
        assertEquals(3, all.size)
        for (r in all) {
            val headers = r.getJSONObject("headers")
            val at = Instant.from(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).parse(headers.getString("x-amz-date")))
            val url = r.getString("url")
            val query = if ('?' in url) mapOf("prefix" to "mybrowser/devices/", "list-type" to "2") else emptyMap()
            val made = client.build(r.getString("method"), r.getString("key"), query, if (r.has("bodyUtf8")) r.getString("bodyUtf8").toByteArray() else null, at)
            assertEquals(url, made.url)
            assertEquals(headers.toMap(), made.headers)
        }
    }

    @Test fun legacyHistoryId() {
        val v = vectors.getJSONObject("legacyHistoryId")
        assertEquals(v.getString("id"), SyncCrypto.legacyHistoryId(v.getString("url"), Instant.parse(v.getString("utc"))))
    }

    /** Records are compared with everything local, exactly: an extra flag is an error too. */
    private fun assertItems(name: String, expected: JSONObject, state: SyncState) = assertEquals(name, JsonText.parse(expected.toString()), JsonText.parse(JsonText.fields(state.toJson()).getValue("items")))

    private fun state(o: JSONObject) = SyncState(SyncItem.readAll(o.toString()))

    @Test fun diff() {
        val all = vectors.getJSONArray("diff").objects()
        assertEquals(15, all.size)
        for (v in all) {
            val state = state(v.getJSONObject("state"))
            state.diff(JsonText.fields(v.getJSONObject("local").toString()), v.getLong("now"), v.getString("device"), v.getBoolean("join"))
            assertItems(v.getString("name"), v.getJSONObject("result"), state)
        }
    }

    @Test fun merge() {
        val all = vectors.getJSONArray("merge").objects()
        assertEquals(7, all.size)
        for (v in all) {
            val state = state(v.getJSONObject("state"))
            state.merge(SyncItem.readShared("{\"items\":${v.getJSONObject("remote")}}"), v.getLong("now"))
            assertItems(v.getString("name"), v.getJSONObject("result"), state)
        }
    }

    @Test fun profileColor() {
        val v = vectors.getJSONObject("profileColor")
        val palette = v.getJSONArray("palette")
        assertEquals(List(palette.length(), palette::getString), ProfileColor.PALETTE)
        val ids = v.getJSONArray("defaults").objects()
        assertTrue(ids.isNotEmpty())
        for (x in ids) assertEquals(x.getString("hashHex") to x.getString("color"), x.getString("id").let { "%08x".format(ProfileColor.hashOf(it).toInt()) to ProfileColor.default(it) })
        val records = JsonText.elements(JsonText.fields(JsonText.fields(text).getValue("profileColor")).getValue("records"))
        assertTrue(records.isNotEmpty())
        for (x in records.map(JsonText::fields)) assertEquals(x["value"], JsonText.string(x["color"]), CommonRecords.color(x.getValue("value")))
    }

    @Test fun mainName() {
        val v = JsonText.fields(JsonText.fields(text).getValue("mainName"))
        fun all(name: String) = JsonText.elements(v.getValue(name))
        assertEquals(JsonText.string(v["key"]), CommonRecords.TYPED_NAME)
        assertEquals(all("words").map(JsonText::string), MainName.WORDS)
        for (x in all("shown").map(JsonText::fields)) for (language in listOf("ru", "en")) try {
            L.start(FolderTexts(Russian.FOLDER), { emptyList() }) { throw AssertionError(it) }
            L.choose(language)
            assertEquals(JsonText.string(x[language]), ProfileInfo(ProfileInfo.DEFAULT_ID, JsonText.string(x["name"])!!, typedName = JsonText.string(x["typed"])).name)
        } finally {
            L.choose(null)
            L.start(MadeUpTexts(emptyMap()), { emptyList() }) {}
        }
        for (x in all("records").map(JsonText::fields)) assertEquals(JsonText.string(x["name"]), JsonText.string(x["value"]))
        for (x in vectors.getJSONObject("mainName").getJSONArray("join").objects()) {
            val state = SyncState()
            val local = JsonText.fields(x.getJSONObject("local").toString())
            state.diff(local, x.getLong("now"), x.getString("device"), true)
            state.merge(SyncItem.readShared("{\"items\":${x.getJSONObject("remote")}}"), x.getLong("now"))
            CommonRecords.keepTypedName(state, local, x.getLong("now"), x.getString("device"))
            assertItems(x.getString("name"), x.getJSONObject("result"), state)
        }
    }

    @Test fun profileFields() {
        for (x in vectors.getJSONObject("profileFields").getJSONArray("cases").objects()) {
            fun items(o: org.json.JSONObject) = JsonText.fields(o.toString()).mapValuesTo(LinkedHashMap()) { SyncItem.read(it.value) }
            val state = SyncState(items(x.getJSONObject("state")))
            val local = JsonText.fields(x.getJSONObject("local").toString())
            val (now, me) = x.getLong("now") to x.getString("device")
            val before = CommonRecords.profilesBefore(state)
            state.diff(local, now, me, false, PhoneRecords::keepUnknown)
            val edits = CommonRecords.profileEdits(state, before, local)
            CommonRecords.retypeName(state, edits, me)
            val documents = x.getJSONArray("documents").objects().map(::items)
            for (d in documents) state.merge(d, now)
            CommonRecords.mergeFields(state, edits, documents, now, me)
            assertItems(x.getString("name"), x.getJSONObject("result"), state)
        }
    }

    @Test fun nothingIsForgotten() = assertEquals(
        setOf("about", "deriveKey", "hash", "sealedFiles", "passwordProfile", "s3Requests", "legacyHistoryId", "profileColor", "profileFields", "mainName", "diff", "merge"), vectors.keySetOf(),
    ).also { assertTrue(text.isNotEmpty()) }

    private fun JSONObject.keySetOf() = keys().asSequence().toSet()
    private fun JSONObject.toMap() = keySetOf().associateWith { getString(it) }
}
