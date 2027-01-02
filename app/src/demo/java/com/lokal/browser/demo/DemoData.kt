package com.lokal.browser.demo

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import com.lokal.browser.data.City
import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.Home
import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Settings
import com.lokal.browser.data.TabState
import com.lokal.browser.data.Tabs
import com.lokal.browser.data.WeatherSite
import com.lokal.browser.ext.ExtensionId
import com.lokal.browser.ext.ExtensionLibrary
import com.lokal.browser.ext.ProfileExtension
import com.lokal.browser.ext.SharedExtension
import com.lokal.browser.sync.DeviceTabs
import com.lokal.browser.sync.OtherTabs
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.ui.ClockFace
import com.lokal.browser.web.SiteIcons
import com.lokal.browser.web.Weather
import com.lokal.browser.web.hostOf
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Everything the screenshots show is invented here. It is a provider only because Android creates those before `BrowserApp.onCreate`: by the time the
 * app reads its files they are already written, and its own code needs no exceptions for the demo version.
 */
class DemoData : ContentProvider() {
    private class Site(val name: String, val host: String, val icon: String)

    private val sites = listOf(
        Site("Telegram", "web.telegram.org", "telegram"), Site("YouTube", "www.youtube.com", "youtube"), Site("ChatGPT", "chatgpt.com", "chatgpt"), Site("Mail", "mail.example", "mail"),
        Site("Maps", "maps.example", "maps"), Site("Calendar", "calendar.example", "calendar"), Site("Notes", "notes.example", "notes"), Site("Music", "music.example", "music"),
        Site("Travel", "wander.example", "travel"), Site("News", "paper.example", "news"), Site("Budget", "sheets.example", "budget"), Site("Recipes", "recipes.example", "recipes"),
    )

    /** The icon of the site and the title of its page, oldest first; the pictures of the pages are made from tools/screenshots/tab-pages.html. */
    private val tabs = listOf(
        "budget" to "Trip budget, May", "music" to "Evening Tide \u2013 Music", "maps" to "Old Lighthouse \u2013 Maps",
        "news" to "Morning Paper: today's stories", "recipes" to "Fluffy pancakes with berries", "travel" to "Five coastal towns to visit in May",
    )

    private class Extension(val name: String, val about: String, val version: String, val icon: String, val on: Boolean = true, val incognito: Boolean = false)

    private val extensions = listOf(
        Extension("Ad Shield", "Blocks ads and trackers", "4.12.0", "ext-ads", incognito = true),
        Extension("Key Vault", "Fills in your passwords", "2.8.1", "ext-keys"),
        Extension("Night Pages", "Dark theme for every site", "3.4.2", "ext-night", incognito = true),
        Extension("Page Reader", "Articles without distractions", "1.9.0", "ext-reader"),
        Extension("Price Watch", "Tells when it gets cheaper", "5.0.3", "ext-price", on = false),
        Extension("Sticky Notes", "Notes on any page", "1.3.7", "ext-sticky"),
    )
    private val elsewhere = listOf(Extension("Grammar Helper", "", "", "ext-grammar"), Extension("Screen Capture", "", "", "ext-capture"))

    override fun onCreate(): Boolean {
        val context = context!!
        val root = File(context.filesDir, "data")
        root.deleteRecursively()
        val common = FolderFiles(root)
        val profile = FolderFiles(File(root, "profiles/${ProfileInfo.DEFAULT_ID}"))

        val city = City("Lisbon", "Portugal", 38.72, -9.14)
        JsonStore(common, Settings.FILE).write(
            Settings(errorReports = false, language = "en", weatherOn = true, weatherCity = city, weatherSite = WeatherSite.WeatherCom, checkUpdates = false).toJson(),
        )
        // Fresh, so nobody asks for a newer one.
        JsonStore(common, "weather.json").write(JSONObject().put("City", city.toJson()).put("Weather", Weather(18.0, 0, true, System.currentTimeMillis()).toJson()))

        JsonStore(profile, Home.FILE).write(Home.toJson(sites.map { HomeButton(it.icon, "https://${it.host}/", it.name) }))
        for (s in sites) profile.write(SiteIcons.path(hostOf("https://${s.host}/")), picture(context, s.icon))
        JsonStore(profile, Tabs.FILE).write(Tabs(tabs.map { (icon, title) -> TabState("tab-$icon", "https://${sites.first { it.icon == icon }.host}/", title) }, "tab-${tabs.last().first}").toJson())
        for ((icon, _) in tabs) profile.write("tab-shots/tab-$icon", picture(context, "tab-$icon"))
        // Another device with tabs: then the tabs screen shows whose tabs these are (DemoActivity turns that on).
        JsonStore(profile, OtherTabs.FILE).write(OtherTabs(mapOf("pc" to DeviceTabs("My PC", "1", listOf(SharedTab("1", "https://paper.example/", "Morning Paper"))))).toJson())
        writeExtensions(context, File(root, "extensions"), profile)

        ClockFace.now = { LocalDateTime.of(2027, 5, 14, 10, 9) }
        return true
    }

    private fun writeExtensions(context: Context, root: File, profile: FolderFiles) {
        val library = ExtensionLibrary(root, {})
        val states = extensions.associate { e ->
            val zip = File.createTempFile("ext", ".zip", context.cacheDir)
            ZipOutputStream(zip.outputStream()).use { z ->
                fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
                put("manifest.json", JSONObject().put("manifest_version", 3).put("name", e.name).put("description", e.about).put("version", e.version)
                    .put("icons", JSONObject().put("128", "icon.png")).toString().toByteArray())
                put("icon.png", picture(context, e.icon))
            }
            val installed = library.install(id(e), true, e.version, null, zip)
            installed.id to ProfileExtension(e.on, installed.stamp, e.version, seeded = true, incognito = e.incognito)
        }
        library.apply(elsewhere.associate { e -> ExtensionLibrary.KEY + id(e) to SharedExtension.describe("{\"s\":\"Store\"}", e.name, picture(context, e.icon)) })
        JsonStore(profile, ProfileExtension.FILE).write(ProfileExtension.toJson(states))
    }

    private fun id(e: Extension) = ExtensionId.ofKey(e.name.toByteArray())
    private fun picture(context: Context, name: String): ByteArray = context.assets.open("demo/$name.png").use { it.readBytes() }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
