package com.lokal.browser.sync

import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo

/** What the sync needs from the app. Everything is called on the thread of [SyncEngine.run]; the host itself goes to the main one where it has to. */
interface SyncHost {
    /** The state of the sync that belongs to no profile. Never in a backup: the id of the device must not be repeated. */
    val stateFiles: ProfileFiles

    /**
     * Whether this phone can show and apply the record. The rest stays as it came and is passed on (SYNC.md, 6.6), and must not be in what is
     * captured. The answer turns from no to yes with an update of the app — first apply, then capture.
     */
    fun supports(key: String): Boolean

    /** Settings, profiles, avatars. [blobs] — contents of the files the records refer to, by their hashes. */
    fun captureCommon(blobs: MutableMap<String, () -> ByteArray?>): Map<String, String>
    /**
     * Null — deleted. Returns what is applied, or deliberately isn't applied here; the rest will be offered again. [shared] — what the
     * cloud says of a record, also one that hasn't changed now.
     */
    fun applyCommon(changes: Map<String, String?>, shared: (key: String) -> String?, blob: (hash: String) -> ByteArray?): Set<String>

    fun profiles(): List<ProfileInfo>
    /**
     * The profile as it is now; null — unavailable (closed with a password, being switched). [ProfileRecords.files] is the same object
     * every time while the profile stays the same.
     */
    fun read(profile: ProfileInfo): ProfileRecords?
    /** Shows and saves [new] if the profile's data ([history] or all the rest) are still those of [old]; false — they have changed, nothing is done. */
    fun commit(profile: ProfileInfo, old: ProfileRecords, new: ProfileRecords, history: Boolean): Boolean
    fun filesChanged(profile: ProfileInfo, paths: List<String>)
    /** Returns when everything is on the disk, or throws: the state of the sync must not get ahead of the data. */
    fun flush()
    /** A copy, the engine wipes it; null — closed or without a password. */
    fun privateKey(profileId: String): ByteArray?
    /** Tabs of an open profile; null — it is closed. */
    fun tabs(profile: ProfileInfo): List<SharedTab>?
    /** Closes those of its tabs that are still at the same address; returns how many. */
    fun closeTabs(profile: ProfileInfo, requests: List<CloseRequest>): Int
    /** What is known of other devices' tabs, of an open profile; null — it is closed. */
    fun otherTabs(profile: ProfileInfo): OtherTabs?
    /** As [commit]: false — the user has changed it meanwhile. */
    fun commitOtherTabs(profile: ProfileInfo, old: OtherTabs, new: OtherTabs): Boolean
    /** Many bookmarks are gone at once: true — delete them everywhere, false — bring them back, null — no answer yet. */
    fun confirmMassDelete(profile: ProfileInfo, count: Int): Boolean?
}
