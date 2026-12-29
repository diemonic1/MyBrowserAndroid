package com.lokal.browser.ext

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtPackageTest {
    @get:Rule val folder = TemporaryFolder()

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((name, data) in files) { z.putNextEntry(ZipEntry(name)); z.write(data) } }
    }.toByteArray()
    private fun file(data: ByteArray) = folder.newFile().also { it.writeBytes(data) }
    private val manifest = "manifest.json" to "{}".toByteArray()

    @Test fun pathsStayInside() {
        assertEquals("a/b.js", PackagePath.of("./a//b.js"))
        assertEquals("b.js", PackagePath.of("/a/../b.js"))
        for (bad in listOf("../a", "a/../../b", "", "/", "..\\a", "C:/a", "a\u0000")) assertNull(bad, PackagePath.of(bad))
        assertEquals("a b.js", PackagePath.ofEncoded("a%20b.js"))
        assertEquals("ф.js", PackagePath.ofEncoded("%D1%84.js"))
        for (bad in listOf("%2e%2e/a", "a/%2E%2e/%2e%2e/b", "..%2fa", "%5c..%5ca", "%zz", "%2", "%")) assertNull(bad, PackagePath.ofEncoded(bad))
        // Only once: what is left is an ordinary name.
        assertEquals("%2e%2e/a", PackagePath.ofEncoded("%252e%252e/a"))
    }

    @Test fun filesAreReadFromTheZip() {
        ExtPackage(file(zip(manifest, "a/b.js" to "1".toByteArray()))).use {
            assertEquals("1", it.text("a/b.js"))
            assertNull(it.read("../a"))
            assertThrows(ExtensionError::class.java) { it.read("a/b.js", 0) }
        }
        ExtPackage(file(zip("ext/manifest.json" to "{}".toByteArray(), "ext/a.js" to "2".toByteArray(), "other" to ByteArray(0)))).use {
            assertEquals("2", it.text("a.js"))
            assertFalse(it.has("other"))
        }
    }

    @Test fun badPackagesAreRefused() {
        for (name in listOf("../a.js", "/a.js", "a/../../b", "a\\b.js", "C:/a", "a//b")) assertThrows(name, ExtensionError::class.java) { ExtPackage(file(zip(manifest, name to ByteArray(1)))) }
        assertThrows(ExtensionError::class.java) { ExtPackage(file("nonsense".toByteArray())) }
        assertThrows(ExtensionError::class.java) { with(ExtPackage) { ByteArray(100).inputStream().limited(99) } }
    }

    // ───────────────────────────── CRX ─────────────────────────────

    private fun pair(kind: String): KeyPair = KeyPairGenerator.getInstance(kind).apply { initialize(if (kind == "RSA") 2048 else 256) }.generateKeyPair()
    private fun field(number: Int, data: ByteArray): ByteArray = varint(number shl 3 or 2) + varint(data.size) + data
    private fun varint(n: Int): ByteArray = if (n < 128) byteArrayOf(n.toByte()) else byteArrayOf((n and 127 or 128).toByte()) + varint(n ushr 7)
    private fun int(n: Int) = ByteArray(4) { (n shr it * 8).toByte() }
    private fun idOf(p: KeyPair) = ExtensionId.ofKey(p.public.encoded)

    private fun crx(owner: KeyPair, vararg others: KeyPair, data: ByteArray = zip(manifest), idBytes: ByteArray = MessageDigest.getInstance("SHA-256").digest(owner.public.encoded).copyOf(16)): ByteArray {
        val signed = field(1, idBytes)
        val proofs = (listOf(owner) + others).map { p ->
            val rsa = p.public.algorithm == "RSA"
            val s = Signature.getInstance(if (rsa) "SHA256withRSA" else "SHA256withECDSA").apply { initSign(p.private); update("CRX3 SignedData\u0000".toByteArray()); update(int(signed.size)); update(signed); update(data) }.sign()
            field(if (rsa) 2 else 3, field(1, p.public.encoded) + field(2, s))
        }.reduce(ByteArray::plus)
        val header = proofs + field(10000, signed)
        return "Cr24".toByteArray() + int(3) + int(header.size) + header + data
    }

    @Test fun signaturesAreChecked() {
        val owner = pair("RSA")
        val other = pair("EC")
        val good = crx(owner, other)
        val c = CrxFile.check(file(good), idOf(owner), store = false)
        assertEquals(idOf(owner), ExtensionId.ofKey(c.publicKey))
        val out = folder.newFile().also(c::writeZip)
        assertArrayEquals(zip(manifest).size.let { good.copyOfRange(good.size - it, good.size) }, out.readBytes())

        fun refused(data: ByteArray, id: String = idOf(owner), store: Boolean = false) = assertThrows(ExtensionError::class.java) { CrxFile.check(file(data), id, store) }
        refused(good, store = true) // not signed by the store
        refused(good, idOf(other)) // another extension
        for (at in listOf(good.size - 1, good.size - 30, 40, 400)) refused(good.clone().also { it[at] = (it[at] + 1).toByte() })
        refused(good.copyOf(good.size - 1))
        refused(good.copyOf(10))
        refused("Cr24".toByteArray() + int(2) + int(5) + ByteArray(50))
        refused("Cr24".toByteArray() + int(3) + int(Int.MAX_VALUE) + ByteArray(50))
        // The id says one thing, the keys another.
        refused(crx(other, idBytes = MessageDigest.getInstance("SHA-256").digest(owner.public.encoded).copyOf(16)))
    }

    /** The package as the store gives it; it isn't in git. */
    @Test fun realPackageOfTheStore() {
        val id = "ocabaebkfcojookdnihccpcngaaigfan"
        val real = File("../.cache/ext/crx/$id.crx")
        assumeTrue(real.isFile)
        val zip = folder.newFile().also { CrxFile.check(real, id).writeZip(it) }
        ExtPackage(zip).use { p ->
            val m = ExtManifest.parse(p::read)
            assertTrue(m.hasBackground && m.popup != null && m.content.isNotEmpty())
            for (path in m.content.flatMap { it.js + it.css } + m.backgroundScripts + listOfNotNull(m.popup, m.icon)) assertTrue(path, p.has(path))
        }
        assertThrows(ExtensionError::class.java) { CrxFile.check(file(real.readBytes().also { it[it.size / 2]++ }), id) }
    }

    @Test fun storeAddressesAndVersions() {
        val id = "ocabaebkfcojookdnihccpcngaaigfan"
        for (t in listOf(id, " $id ", "https://chromewebstore.google.com/detail/steam/$id?hl=ru", "https://chrome.google.com/webstore/detail/$id")) assertEquals(id, WebStore.idIn(t))
        for (t in listOf("", "steam", "https://evil.ru/detail/x/$id", "https://chromewebstore.google.com/detail/steam/zzz")) assertNull(WebStore.idIn(t))
        assertTrue(WebStore.compare("1.10", "1.9.9") > 0)
        assertEquals(0, WebStore.compare("1.0", "1"))
        val xml = """<?xml version="1.0"?><gupdate xmlns="http://www.google.com/update2/response"><app appid="$id" status="ok"><updatecheck status="ok" version="2.1"/></app><app appid="x" status="ok"><updatecheck status="noupdate"/></app><app appid="y" status="error"/></gupdate>"""
        assertEquals(mapOf(id to "2.1"), WebStore.parseUpdates(xml.toByteArray()))
        assertTrue(WebStore.parseUpdates("<!DOCTYPE a [<!ENTITY e SYSTEM 'file:///x'>]><a/>".toByteArray()).isEmpty())
    }

    // ───────────────────────────── the library ─────────────────────────────

    @Test fun library() {
        val root = folder.newFolder()
        var forgotten = 0
        fun open() = ExtensionLibrary(root, { forgotten++ }, { 5 })
        val own = pair("RSA")
        val key = Base64.getEncoder().encodeToString(own.public.encoded)
        val id = idOf(own)
        val record = """{"s":"Unpacked","k":"$key","h":"b:${"a".repeat(40)}","new":1}"""
        var l = open()
        assertTrue(l.capture().isEmpty())
        // What has come isn't installed by itself, and is passed on as it was.
        assertTrue(l.apply(mapOf("ext/$id" to record, "ext/bad" to "{}", "ui/x" to "1")).isEmpty())
        assertEquals(mapOf("ext/$id" to record, "ext/bad" to "{}"), l.capture())
        assertTrue(l.installed.isEmpty())
        assertEquals("a".repeat(40), SharedExtension.parse(id, record)!!.hash)
        assertNull(SharedExtension.parse("a".repeat(32), record)) // a key of another
        assertNull(SharedExtension.parse(id, """{"s":"Other"}"""))

        val first = l.install(id, false, "1", "h", file(zip(manifest)))
        val second = l.install(id, false, "2", "h2", file(zip(manifest)))
        assertEquals(first.stamp, second.stamp)
        assertNotEquals(first.file, second.file)
        assertTrue(l.packageOf(first).isFile)
        l = open() // the old package goes at the next start, if nobody has deleted it
        assertFalse(l.packageOf(first).exists())
        assertEquals(listOf(second), l.installed)

        assertEquals(setOf(id), l.apply(mapOf("ext/$id" to null)))
        l.uninstall(id, everywhere = false)
        assertFalse(l.packageOf(second).exists())
        val store = "a".repeat(32)
        l.install(store, true, "1", null, file(zip(manifest)))
        assertEquals("{\"s\":\"Store\"}", l.capture()["ext/$store"])
        l.uninstall(store, everywhere = true)
        assertEquals(setOf("ext/bad"), l.capture().keys)
        assertEquals(0, forgotten)
        File(root, "library.json").writeText("broken")
        open()
        assertEquals(1, forgotten)
    }

    @Test fun reinstalledIsNotTheSame() {
        val l = ExtensionLibrary(folder.newFolder(), {})
        val id = "a".repeat(32)
        val first = l.install(id, true, "1", null, file(zip(manifest)))
        l.uninstall(id, false)
        Thread.sleep(2)
        assertNotEquals(first.stamp, l.install(id, true, "1", null, file(zip(manifest))).stamp)
    }

    @Test fun nameAndIconAreAddedButNeverChanged() {
        val png = byteArrayOf(1, 2, 3)
        val full = SharedExtension.describe("""{"s":"Store"}""", "Name", png)
        assertEquals("""{"s":"Store","n":"Name","i":"AQID"}""", full)
        assertEquals("Name", SharedExtension.nameIn(full))
        assertTrue(png.contentEquals(SharedExtension.iconIn(full)))
        assertEquals(full, SharedExtension.describe(full, "Name", byteArrayOf(9)))
        assertEquals("""{"s":"Store","n":"Name"}""", SharedExtension.describe("""{"s":"Store"}""", "Name", ByteArray(SharedExtension.ICON_BYTES + 1)))
        assertNull(SharedExtension.nameIn("""{"s":"Store","n":" "}"""))
        assertNull(SharedExtension.nameIn("{"))
        assertNull(SharedExtension.iconIn("""{"i":"not base64"}"""))
    }
}
