package com.lokal.browser.profiles

import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.IncognitoSession
import com.lokal.browser.data.PageStore
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.Settings
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.data.TabState
import com.lokal.browser.downloads.HttpDownload
import com.lokal.browser.downloads.SessionCookies
import com.lokal.browser.ext.ExtensionLibrary
import com.lokal.browser.ext.ProfileExtension
import com.lokal.browser.sync.CommonRecords
import com.lokal.browser.sync.PhoneRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IncognitoTest {
    @get:Rule val tmp = TemporaryFolder()

    private val site = "https://secret-trace.example"

    /** All that a page can leave. */
    private fun browse(store: PageStore) {
        store.changeTabs { it.plus(TabState("one", "$site/a", "secret-trace")).plus(TabState("two", "$site/b", "", opener = "one")) }
        store.changeTabs { it.update("two", "$site/c", "secret-trace").desktop("one", true) }
        for (id in listOf("one", "two")) {
            store.saveTabState(id, "secret-trace".toByteArray())
            store.saveTabShot(id, "secret-trace".toByteArray())
        }
        store.visited("$site/a", "secret-trace")
        store.titled("$site/a", "secret-trace 2")
        store.remember(site, setOf(SiteAccess.Camera), allow = true)
    }

    @Test fun aSessionKeepsItsTabsInMemory() {
        val s = IncognitoSession()
        browse(s)
        assertEquals(listOf("one", "two"), s.tabs.items.map { it.id })
        assertEquals("two", s.tabs.activeId)
        assertEquals("one", s.tabs.openerOf("two"))
        assertEquals("secret-trace", String(s.tabState("one")!!))
        assertEquals(true, s.answer(site, setOf(SiteAccess.Camera)))
        assertNull(s.answer(site, setOf(SiteAccess.Microphone)))
        // Another session knows nothing of it.
        assertNull(IncognitoSession().answer(site, setOf(SiteAccess.Camera)))
    }

    @Test fun aClosedTabComesBackWithWhatItHad() {
        val s = IncognitoSession()
        browse(s)
        val tab = s.tabs.items[0]
        s.changeTabs { it.without("one") }
        var done = false
        s.renameTabFiles("one", "new") { done = true }
        s.changeTabs { it.restore(tab.copy(id = "new"), 0) }
        assertTrue(done)
        assertEquals("secret-trace", String(s.tabState("new")!!))
        assertEquals("secret-trace", String(s.tabShot("new")!!))
        assertNull(s.tabState("one"))
        s.deleteTabFiles("new")
        assertNull(s.tabState("new"))
        assertNull(s.tabShot("new"))
    }

    @Test fun nothingComesIntoASessionThatIsOver() {
        val s = IncognitoSession()
        browse(s)
        s.end()
        for (round in 1..2) {
            assertTrue(s.tabs.items.isEmpty())
            for (id in listOf("one", "two")) { assertNull(s.tabState(id)); assertNull(s.tabShot(id)) }
            assertNull(s.answer(site, setOf(SiteAccess.Camera)))
            // A picture or a page that is late.
            browse(s)
        }
    }

    @Test fun nothingOfASessionGetsToTheDisk() {
        val folder = tmp.newFolder()
        AppData.init(folder)
        val session = IncognitoSession()
        AppData.deleteAtNextStart(session.profile)
        browse(session)
        val files = folder.walkTopDown().filter { it.isFile }.toList()
        assertTrue(files.isNotEmpty())
        for (f in files) assertFalse(f.path, f.readText(Charsets.ISO_8859_1).contains("secret-trace") || "one" in f.name || "two" in f.name)
        // It is marked from its beginning: a killed app finds the mark at the next start.
        assertTrue(File(folder, "data/profiles.json").readText().contains(session.profile))
    }

    @Test fun theMarkOfASessionIsNotForTheSync() {
        val before = Profiles(listOf(ProfileInfo(ProfileInfo.DEFAULT_ID, "Main")))
        val after = before.copy(deleted = setOf(IncognitoSession.newId()))
        assertEquals(CommonRecords.capture(Settings(), before), CommonRecords.capture(Settings(), after))
        val records = PhoneRecords(FolderFiles(tmp.newFolder()), Bookmarks(), emptyList())
        assertTrue((records.capture() + records.captureHistory()).values.none { "secret-trace" in it })
    }

    /** An extension allowed into incognito may have written addresses there into its own data: they stay on this phone, as the permission does. */
    @Test fun neitherThePermissionOfAnExtensionNorItsDataLeaveThePhone() {
        val id = "a".repeat(32)
        val files = FolderFiles(tmp.newFolder())
        files.write(ProfileExtension.FILE, ProfileExtension.toJson(mapOf(id to ProfileExtension(true, "1", "1", incognito = true))).toString().toByteArray())
        files.write("ext/$id/local.json", "{\"Items\":{\"visited\":\"secret-trace\"}}".toByteArray())
        val records = PhoneRecords(files, Bookmarks(), emptyList())
        assertTrue((records.capture() + records.captureHistory()).toString().let { id !in it && "secret-trace" !in it && "ncognito" !in it })
        // The list of extensions itself is shared, but it knows nothing of profiles.
        val zip = tmp.newFile().also { it.writeText("zip") }
        val library = ExtensionLibrary(tmp.newFolder(), {}).also { it.install(id, true, "1", null, zip) }
        assertEquals(mapOf("ext/$id" to "{\"s\":\"Store\"}"), library.capture())
    }

    @Test fun eachSessionHasAProfileOfItsOwn() {
        val ids = List(100) { IncognitoSession.newId() }
        assertEquals(100, ids.toSet().size)
        assertTrue(ids.all { IncognitoSession.isId(it) && ProfileInfo.isValidId(it) })
        for (other in listOf("", ProfileInfo.DEFAULT_ID, ProfileInfo.newId(), "incognito-", "incognito-1", ids[0] + "0", "x" + ids[0], ids[0].uppercase()))
            assertFalse(other, IncognitoSession.isId(other))
        assertThrows(IllegalArgumentException::class.java) { IncognitoSession(ProfileInfo.newId()) }
    }

    @Test fun onlyTheSessionsOwnProfileMayBeErased() {
        val id = IncognitoSession.newId()
        val user = ProfileInfo.newId()
        val profiles = listOf(ProfileInfo.DEFAULT_ID, user)
        assertTrue(Incognito.mayErase(WebProfiles.nameOf(id), id, profiles))
        // The WebView has given another profile than asked for: the default one, the user's, the next session's.
        for (web in listOf("Default", "", WebProfiles.nameOf(user), WebProfiles.nameOf(IncognitoSession.newId()), id)) assertFalse(web, Incognito.mayErase(web, id, profiles))
        // Not a session at all, or one that is somehow a profile of the user.
        for (other in profiles) assertFalse(Incognito.mayErase(WebProfiles.nameOf(other), other, emptyList()))
        assertFalse(Incognito.mayErase(WebProfiles.nameOf(id), id, profiles + id))
        assertNotEquals("Default", WebProfiles.nameOf(id))
    }

    @Test fun theStartDeletesOnlyWhatIsNotInUse() {
        val session = IncognitoSession.newId()
        val gone = ProfileInfo.newId()
        val alive = ProfileInfo(ProfileInfo.newId(), "Work")
        val all = Profiles(listOf(ProfileInfo(ProfileInfo.DEFAULT_ID, "Main"))).let { it.copy(items = it.items + alive, deleted = setOf(session, gone, alive.id, ProfileInfo.DEFAULT_ID)) }
        assertEquals(setOf(session, gone), all.deletable)
    }

    @Test fun aDownloadGoesOnWithoutTheClearedProfile() {
        val real = HashMap<String, String>()
        val jar = SessionCookies(object : HttpDownload.Cookies {
            override fun get(url: String) = real[url]
            override fun set(url: String, cookie: String) { real[url] = cookie }
        })
        jar.set("u", "a=1")
        assertEquals("a=1", jar.get("u"))
        jar.end()
        real.clear()
        assertEquals("a=1", jar.get("u"))
        assertNull(jar.get("other"))
        jar.set("u", "a=2")
        assertTrue(real.isEmpty())
    }

    @Test fun theFolderOfASessionIsRemembered() {
        val folder = tmp.newFolder()
        AppData.init(folder)
        val id = IncognitoSession.newId()
        AppData.rememberFolder(id, "Profile 7")
        assertTrue("not marked", AppData.profiles.folders.isEmpty())
        AppData.deleteAtNextStart(id)
        AppData.rememberFolder(id, "Profile 7")
        AppData.init(folder)
        assertEquals(mapOf(id to "Profile 7"), AppData.profiles.folders)
        AppData.forgetDeleted(setOf(id))
        AppData.init(folder)
        assertTrue(AppData.profiles.deleted.isEmpty() && AppData.profiles.folders.isEmpty())
    }

    @Test fun onlyAFolderOfNobodyIsRemoved() {
        val data = tmp.newFolder()
        val cache = tmp.newFolder()
        val folders = WebFolders(data, cache)
        fun make(name: String) = listOf(data, cache).forEach { File(it, "$name/x").apply { mkdirs() }.resolve("f").writeText(name) }
        listOf("Default", "Profile 1", "Profile 2", "Profile 20").forEach(::make)
        File(data, "pref_store").writeText("""{"profile":{"counter":20,"list":[{"name":"p-1","path":"Profile 1"},{"name":"p-20","path":"Profile 20"}]}}""")
        assertEquals(setOf("Profile 1", "Profile 2", "Profile 20"), folders.all())
        for (name in listOf("Profile 1", "Profile 20", "Default", "", "..", "Profile 2/..", "Profile 9")) assertTrue(name, folders.remove(name))
        assertEquals(setOf("Profile 1", "Profile 2", "Profile 20"), folders.all())
        assertTrue(folders.remove("Profile 2"))
        assertFalse(folders.exists("Profile 2"))
        folders.sweep()
        for (place in listOf(data, cache)) assertEquals(setOf("Default", "Profile 1", "Profile 20"), place.list()!!.toSet() - "pref_store")
        assertEquals("Profile 1", File(cache, "Profile 1/x/f").readText())
    }

    // ───────────────────────────── ordinary profiles the WebView hasn't written down yet ─────────────────────────────

    /** The WebView's part: numbers go one by one, the list is written only by [write]. */
    private inner class FakeWeb {
        val data = tmp.newFolder()
        val cache = tmp.newFolder()
        val folders = WebFolders(data, cache)
        val made = LinkedHashMap<String, String>()
        private var counter = 0

        fun create(id: String): String? {
            if (id in made) return null
            val before = folders.all()
            val folder = "Profile ${++counter}"
            made[id] = folder
            for (place in listOf(data, cache)) File(place, folder).mkdirs()
            return (folders.all() - before).singleOrNull()
        }

        fun put(id: String) = File(data, "${made[id]}/cookies").writeText(id)
        fun has(id: String): String? = File(data, "${made[id]}/cookies").takeIf { it.exists() }?.readText()

        fun write() = File(data, "pref_store").writeText("""{"profile":{"counter":$counter,"list":[${made.entries.joinToString { """{"name":"p-${it.key}","path":"${it.value}"}""" }}]}}""")

        /** Killed and started again: it knows what it has written. */
        fun restart() {
            made.clear()
            val o = File(data, "pref_store").takeIf { it.exists() }?.let { org.json.JSONObject(it.readText()).getJSONObject("profile") }
            counter = o?.getInt("counter") ?: 0
            val list = o?.getJSONArray("list") ?: return
            for (i in 0 until list.length()) made[list.getJSONObject(i).getString("name").removePrefix("p-")] = list.getJSONObject(i).getString("path")
        }

        fun aside(id: String) = data.list()!!.filter { it.startsWith("mb-lost-$id-") }
    }

    @Test fun aNewProfileGetsItsFolderBackBeforeAnyoneElse() {
        for (first in listOf(false, true)) {
            val web = FakeWeb()
            if (!first) { web.create("old"); web.put("old"); web.write() }
            val folder = web.create("new")!!
            web.put("new")
            web.restart()
            // As it was before: the next new one takes the folder with everything in it.
            assertEquals(emptySet<String>(), web.folders.restore(mapOf("new" to folder)) { web.create(it) })
            assertTrue(web.create("session")!! != folder)
            assertEquals("new", web.has("new"))
            assertNull(web.has("session"))
            if (!first) assertEquals("old", web.has("old"))
            web.write()
            web.restart()
            assertEquals(setOf("new"), web.folders.restore(mapOf("new" to folder)) { error("nothing to do") })
            assertEquals("new", web.has("new"))
        }
    }

    @Test fun severalNewProfilesGetTheirOwn() {
        val web = FakeWeb()
        val fresh = listOf("b", "a", "c").associateWith { id -> web.create(id)!!.also { web.put(id) } }
        web.restart()
        web.folders.restore(fresh.toSortedMap()) { web.create(it) }
        for (id in fresh.keys) assertEquals(id, web.has(id))
    }

    /** A session was created before it and is already removed: the number doesn't fit, so nobody gets the folder. */
    @Test fun aFolderThatCannotBeGivenBackIsPutAside() {
        val web = FakeWeb()
        web.write()
        val session = web.create("session")!!
        val folder = web.create("new")!!
        web.put("new")
        web.restart()
        assertTrue(web.folders.remove(session))
        assertEquals(setOf("new"), web.folders.restore(mapOf("new" to folder)) { error("it would get another folder") })
        for (id in listOf("one", "two", "three")) { web.create(id); assertNull(web.has(id)) }
        assertEquals("new", File(web.data, web.aside("new").single() + "/cookies").readText())
        web.folders.sweep(setOf("another"))
        assertEquals(1, web.aside("new").size)
        web.folders.sweep(setOf("new"))
        assertEquals(0, web.aside("new").size)
    }

    @Test fun nothingIsTouchedWhenTheListCannotBeUnderstood() {
        val web = FakeWeb()
        val folder = web.create("new")!!
        web.put("new")
        for (list in listOf("something new", "{\"prof", """{"profile":{}}""", """{"profiles":["Profile 3"]}""")) {
            File(web.data, "pref_store").writeText(list)
            assertEquals(list, setOf("gone", "odd"), web.folders.restore(mapOf("new" to folder, "gone" to "Profile 9", "odd" to "../x")) { error("unknown number") })
            assertEquals("new", web.has("new"))
        }
        // Written before there was any profile.
        File(web.data, "pref_store").writeText("""{"variations_country":"ru"}""")
        var asked = 0
        web.folders.restore(mapOf("new" to folder)) { asked++ }
        assertEquals(1, asked)
    }

    @Test fun aFolderHasOneOwner() {
        val main = ProfileInfo(ProfileInfo.DEFAULT_ID, "Main")
        val user = ProfileInfo("user", "User")
        val s = IncognitoSession.newId()
        val all = Profiles(listOf(main, user), deleted = setOf(s))
        assertEquals(mapOf("user" to "Profile 7"), all.keptIn("user", "Profile 7").fresh)
        // A mark that is still there must not delete what has become the user's.
        val taken = all.keptIn(s, "Profile 7").keptIn("user", "Profile 7")
        assertEquals(emptyMap<String, String>(), taken.folders)
        assertEquals(mapOf("user" to "Profile 7"), taken.fresh)
        val back = taken.keptIn(s, "Profile 7")
        assertEquals(mapOf(s to "Profile 7") to emptyMap<String, String>(), back.folders to back.fresh)
        assertEquals(all, all.keptIn("unknown", "Profile 7"))
        assertEquals(all, all.keptIn(ProfileInfo.DEFAULT_ID, "Profile 7"))
        // Deleted before the WebView has written it down: the folder goes at the next start.
        val gone = taken.without("user")
        assertEquals(mapOf("user" to "Profile 7"), gone.folders)
        assertTrue(gone.fresh.isEmpty() && "user" in gone.deletable)
        for (p in listOf(taken, back, gone)) assertEquals(p, Profiles.fromJson(org.json.JSONObject(p.toJson().toString())))
        assertEquals(CommonRecords.capture(Settings(), all), CommonRecords.capture(Settings(), taken))
        assertFalse("Fresh" in all.toJson().toString())
    }
}
