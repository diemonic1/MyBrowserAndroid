package com.lokal.browser.web

import android.Manifest
import android.location.LocationManager
import android.os.Build
import android.webkit.PermissionRequest
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SiteAccess

/**
 * Camera, microphone, location and protected video (DRM) for sites: first our question (once for a site, the answer is kept), then Android's
 * own permission for the whole browser (protected video has none). A frame of another site is asked about every time and never remembered.
 */
object SiteRequests {
    var onBlockedByAndroid: (SiteAccess) -> Unit = {}
    /** Allowed, but the phone's location is switched off as a whole: the site would wait for it forever. */
    var onLocationOff: () -> Unit = {}

    fun camera(page: Page, request: PermissionRequest) {
        val wanted = request.resources.associateWith {
            when (it) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> SiteAccess.Camera
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> SiteAccess.Microphone
                PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> SiteAccess.ProtectedVideo
                else -> null // MIDI
            }
        }.filterValues { it != null }
        if (wanted.isEmpty()) return request.deny()
        ask(page, request.origin.toString(), wanted.values.filterNotNull().toSet()) { allow ->
            if (allow) request.grant(wanted.keys.toTypedArray()) else request.deny()
        }
    }

    fun ask(page: Page, origin: String, wanted: Set<SiteAccess>, done: (Boolean) -> Unit) {
        val site = siteOf(origin)
        if (site == null || !Browser.isShown(page)) return done(false)
        val top = siteOf(page.url)
        val own = site == top
        val known = if (own) AppData.siteAnswers.answer(site, wanted) else null
        if (known != null) return if (known) askAndroid(wanted.toList(), done) else done(false)
        Questions.ask(Question(page, Question.Kind.Access(shortAddress(site), if (own) null else shortAddress(top.orEmpty()), wanted)) { answer ->
            if (answer != null && own) AppData.changeSiteAnswers { it.with(site, wanted, allow = !answer.other) }
            if (answer == null || answer.other) done(false) else askAndroid(wanted.toList(), done)
        })
    }

    /** One after another: Android shows one window at a time. */
    private fun askAndroid(wanted: List<SiteAccess>, done: (Boolean) -> Unit) {
        val first = wanted.firstOrNull() ?: return done(true)
        if (first == SiteAccess.Location && Build.VERSION.SDK_INT >= 28 && !BrowserApp.instance.getSystemService(LocationManager::class.java).isLocationEnabled) {
            onLocationOff()
            return done(false)
        }
        val names = when (first) {
            SiteAccess.Camera -> arrayOf(Manifest.permission.CAMERA)
            SiteAccess.Microphone -> arrayOf(Manifest.permission.RECORD_AUDIO)
            SiteAccess.ProtectedVideo -> return askAndroid(wanted.drop(1), done) // Android has no permission for it
            SiteAccess.Location -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        SystemAsk.permission(*names) { given ->
            if (given) askAndroid(wanted.drop(1), done) else {
                onBlockedByAndroid(first)
                done(false)
            }
        }
    }
}
