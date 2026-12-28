package com.lokal.browser.sync

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.MainName
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.profiles.ProfileVault
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Not a test: the second device for checks on the phone (docs/agents/SYNC.md, "Проверка на телефоне"). A "PC" in memory that talks to the
 * storage of tools/fake_s3.py. Started by tools/sync_check.sh; takes one command per connection to 127.0.0.1:9101.
 */
object SyncPeer {
    @JvmStatic fun main(args: Array<String>) {
        val o = File(args[0]).readLines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val c = SyncConnection(o.getValue("endpoint"), o.getValue("region"), "", o.getValue("bucket"), o.getValue("folder"), o.getValue("key"), o.getValue("secret"), o.getValue("password"), allowLocal = true)
        val clock = TestDevice.Clock()
        val pc = TestDevice(TestCloud(), args.getOrElse(1) { "aaaaaaaaaaaa" }, pc = true, clock)
        store = c.store()
        key = c.deriveKey()
        root = c.folder.ifEmpty { "." }
        pc.engine = pc.engine(key, store, folder = c.folder)
        ServerSocket(9101, 5, InetAddress.getLoopbackAddress()).use { server ->
            println("ready")
            while (true) server.accept().use { s ->
                val line = s.getInputStream().bufferedReader().readLine() ?: return@use
                if (line == "exit") return
                val answer = try { run(pc, clock, line.split(' ')) } catch (e: Exception) { "$e" }
                s.getOutputStream().write("$answer\n".toByteArray())
            }
        }
    }

    private val packages = LinkedHashMap<String, ByteArray>()
    private val shared = LinkedHashMap<String, ByteArray>()
    private lateinit var store: ObjectStore
    private lateinit var key: ByteArray
    private lateinit var root: String

    /** The engine of the phone doesn't send packages, so one more device has them: only files, written by hand. */
    private fun publishPackages() {
        val files = LinkedHashMap<String, String>()
        fun put(name: String, data: ByteArray, listed: Boolean = true) {
            val path = "$root/devices/eeeeeeeeeeee/$name"
            store.put(path, SyncCrypto.seal(key, path, if (name == "manifest") data else byteArrayOf(0) + data))
            if (listed) files[name] = SyncCrypto.hash(data)
        }
        for ((hash, data) in packages) put("k-$hash", data, listed = false)
        for ((name, data) in shared) put(name, data)
        put("b-c", BlobPlace.write(packages.entries.associate { (hash, data) -> hash to BlobPlace("k-$hash", 0, data.size) }).toByteArray())
        put("manifest", SyncManifest("Пакеты", SyncManifest.utc(System.currentTimeMillis()), files).toJson().toByteArray(), listed = false)
    }

    private fun sync(pc: TestDevice, clock: TestDevice.Clock) {
        clock.now = System.currentTimeMillis() - 60_000
        pc.sync(force = true)
    }

    private fun run(pc: TestDevice, clock: TestDevice.Clock, a: List<String>): String {
        val profile = pc.open
        when (a[0]) {
            "use" -> pc.open = a[1]
            "sync" -> {}
            "links" -> for (i in 1..a[2].toInt()) pc.edit(profile) { it.put(Bookmark("${a[1]}$i", "${a[1]} $i", "https://${a[1]}$i.invalid/", "")) }
            "delete" -> pc.edit(profile) { b -> a.drop(1).fold(b) { all, id -> all.remove(id) } }
            "clear" -> pc.edit(profile) { b -> b.items.keys.fold(b) { all, id -> all.remove(id) } }
            "history" -> pc.setHistory(List(a[1].toInt()) { HistoryEntry("${System.currentTimeMillis()}-$it", "https://pc$it.invalid/", "Страница ПК $it", System.currentTimeMillis() - it * 60_000L) } + pc.history(profile), profile)
            "set" -> pc.settings[a[1]] = a.drop(2).joinToString(" ")
            "site" -> pc.site(a[1], a[2], a[3])
            "profile" -> pc.addProfile(ProfileInfo(a[1], a[2], createdUtc = "2026-12-01T00:00:00Z"))
            // The main profile: a name typed on the PC. Not MainName.rename: texts of the app need classes this process doesn't have.
            "name" -> pc.changeProfile(ProfileInfo.DEFAULT_ID) { it.copy(storedName = a[1], typedName = a[1].takeIf(MainName.WORDS::contains) ?: it.typedName) }
            "remove" -> pc.removeProfile(a[1])
            "password" -> ProfileVault.create(a[2]).let { pc.setPassword(a[1], it.crypto, it.privateKey) }
            "unlock" -> pc.keys[a[1]] = ProfileVault.unlock(pc.profile(a[1])!!.crypto!!, a[2]) ?: return "wrong password"
            "restore" -> pc.engine.restoreProfile(a[1])
            "avatar" -> pc.avatars[a[1]] = File(a[2]).readBytes()
            "icon" -> pc.files.getValue(profile).write("tab-icons/${a[1]}.png", File(a[2]).readBytes())
            "answer" -> pc.answer = a[1] == "delete"
            "show" -> {}
            // Files of a profile in the folders of all devices: closed with its key or open to whoever knows the password of the sync.
            "seals" -> return store.list("$root/devices/").filter { it.endsWith("-${a[1]}") || "/k-" in it }.joinToString("\n") { path ->
                "${path.removePrefix("$root/devices/")} ${if (SyncCrypto.open(key, path, store.get(path).data!!)[0].toInt() == 1) "закрыт" else "ОТКРЫТ"}"
            }
            "ext" -> pc.settings["ext/${a[1]}"] = "{\"s\":\"Store\"}"
            "unext" -> pc.settings.remove("ext/${a[1]}")
            // ext-own id key zip [x-zip profile]: an own extension of the user, its package and data.
            "ext-own" -> {
                val zip = File(a[3]).readBytes()
                pc.settings["ext/${a[1]}"] = "{\"s\":\"Unpacked\",\"k\":\"${a[2]}\",\"h\":\"b:${SyncCrypto.hash(zip)}\"}"
                packages[SyncCrypto.hash(zip)] = zip
                if (a.size > 5) shared["x-${a[5]}-${a[1]}"] = File(a[4]).readBytes()
                publishPackages()
            }
            else -> return "?"
        }
        if (a[0] == "use") return "ok"
        if (a[0] != "show") sync(pc, clock)
        val shown = pc.open
        val b = pc.bookmarks(shown)
        return listOf(
            "профиль $shown: закладок ${b.items.size}: ${b.items.values.take(12).joinToString { it.title }}",
            "история ${pc.history(shown).size}: ${pc.history(shown).take(4).joinToString { it.title.ifEmpty { it.url } }}",
            "настройки ${pc.settings}", "приложения ${pc.sites().values}", "аватарки ${pc.avatars.mapValues { SyncCrypto.hash(it.value) }}",
            "профили ${pc.profiles().map { "${it.id}=${it.storedName}${it.typedName?.let { n -> " (набрано $n)" }.orEmpty()}${if (it.hasPassword) " (пароль)" else ""}" }}",
            "значки ${pc.files[shown]?.files?.keys?.filter { "icons" in it }}",
            "устройства ${pc.engine.devices.map { it.name }}, пропущено ${pc.engine.skipped}, удалены в другом месте ${pc.engine.deletedElsewhere("profile/")}, вопросов ${pc.asked}",
        ).joinToString("\n")
    }
}
