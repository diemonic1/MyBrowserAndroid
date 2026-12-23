package com.lokal.browser.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/**
 * The app's data (docs/agents/APPDATA.md): common files in `files/data/`, each profile's own in `files/data/profiles/<id>/`.
 * What the screens show is Compose state; change it only through the functions here, on the main thread.
 */
object AppData {
    private lateinit var root: File
    private lateinit var settingsStore: JsonStore
    private lateinit var profilesStore: JsonStore
    private lateinit var tabsStore: JsonStore

    var settings by mutableStateOf(Settings())
        private set
    var profiles by mutableStateOf(emptyList<ProfileInfo>())
        private set
    /** The open profile. */
    var profile by mutableStateOf(ProfileInfo(ProfileInfo.DEFAULT_ID, ""))
        private set
    /** Tabs of the open profile. */
    var tabs by mutableStateOf(Tabs())
        private set

    fun init(filesDir: File) {
        root = File(filesDir, "data")
        val common = FolderFiles(root)
        settingsStore = JsonStore(common, Settings.FILE)
        profilesStore = JsonStore(common, Profiles.FILE)
        settings = Settings.fromJson(settingsStore.read())
        profiles = Profiles.fromJson(profilesStore.read())
        if (common.read(Profiles.FILE) == null) profilesStore.write(Profiles.toJson(profiles))
        openProfile(profiles.first())
    }

    /** Files of a profile without a password. */
    fun filesOf(id: String): ProfileFiles {
        require(ProfileInfo.isValidId(id)) { "Bad profile id" }
        return FolderFiles(File(root, "profiles/$id"))
    }

    private fun openProfile(info: ProfileInfo) {
        profile = info
        tabsStore = JsonStore(filesOf(info.id), Tabs.FILE)
        tabs = Tabs.fromJson(tabsStore.read())
    }

    fun change(update: (Settings) -> Settings) {
        settings = update(settings)
        settingsStore.write(settings.toJson().keepingUnknown(settingsStore))
    }

    fun changeTabs(update: (Tabs) -> Tabs) {
        tabs = update(tabs)
        tabsStore.write(tabs.toJson())
    }

    /** Settings this version doesn't know (a newer build was here) stay in the file. */
    private fun JSONObject.keepingUnknown(store: JsonStore): JSONObject {
        val old = store.read()
        for (key in old.keys()) if (!has(key) && key != "ErrorReports") put(key, old.get(key))
        return this
    }
}
