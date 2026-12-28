package com.lokal.browser.ext

import com.lokal.browser.data.TabState
import com.lokal.browser.sync.JsonText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an extension may know of incognito: with the user's permission — its tabs, marked; without — nothing, not even that it is open. */
class ExtTabsTest {
    private fun tabs(vararg ids: String) = ids.map { TabState(it, "https://$it.example/", it) }
    private fun ExtTabs.Seen.text() = "${tab.id}/$index${if (active) "/active" else ""}${if (incognito) "/incognito" else ""}"

    private val profile = tabs("a", "b")
    private val secret = tabs("x", "y")

    @Test fun withoutPermissionNothingChanges() {
        val known = ExtTabs()
        val before = known.seen(profile, "b", emptyList(), null, allowed = false).map { it.text() to it.number }
        known.numberOf("x", incognito = true)
        val during = known.seen(profile, "b", secret, "x", allowed = false).map { it.text() to it.number }
        assertEquals(before, during)
        // The tab the user has left for incognito is still the active one.
        assertEquals(listOf("a/0", "b/1/active"), during.map { it.first })
    }

    @Test fun numbersDontTellThatIncognitoWasOpen() {
        val known = ExtTabs()
        val first = known.numberOf("a", incognito = false)
        repeat(5) { known.numberOf("x$it", incognito = true) }
        assertEquals(first + 1, known.numberOf("b", incognito = false))
    }

    @Test fun withPermissionTabsOfIncognitoAreMarked() {
        val seen = ExtTabs().seen(profile, "b", secret, "y", allowed = true)
        assertEquals(listOf("a/0", "b/1", "x/2/incognito", "y/3/active/incognito"), seen.map { it.text() })
        assertEquals(4, seen.map { it.number }.toSet().size)
        assertEquals(seen.map { it.incognito }, seen.map { ExtTabs.isIncognito(it.number) })
    }

    @Test fun onAUsualPageTheUsualTabIsActive() {
        assertEquals(listOf("a", "x"), ExtTabs().run { listOf(seen(profile, "a", secret, null, true), seen(profile, "a", secret, "x", true)) }.map { l -> l.single { it.active }.tab.id })
    }

    @Test fun incognitoTabsKeepTheirNumbersWhenTheProfileChanges() {
        val known = ExtTabs()
        val x = known.numberOf("x", incognito = true)
        val a = known.numberOf("a", incognito = false)
        known.forgetProfile()
        assertEquals(x, known.numberOf("x", incognito = true))
        assertTrue(known.numberOf("a", incognito = false) > a)
        assertEquals(x, known.remove("x"))
        assertNull(known.remove("x"))
    }

    // ───────────────────────────── the permission itself ─────────────────────────────

    private val id = "a".repeat(32)

    @Test fun itIsOffUntilTheUserTurnsItOn() {
        // Of an earlier version, which knew nothing of it.
        val old = org.json.JSONObject("""{"Items":{"$id":{"Enabled":true,"Stamp":"1","Version":"2","Seeded":true}}}""")
        val read = ProfileExtension.fromJson(old).getValue(id)
        assertFalse(read.incognito)
        assertEquals(ProfileExtension(true, "1", "2", seeded = true), read)
        val allowed = mapOf(id to read.copy(incognito = true))
        assertEquals(allowed, ProfileExtension.fromJson(ProfileExtension.toJson(allowed)))
    }

    @Test fun theAuthorMayForbidIt() {
        fun manifest(more: String) = ExtManifest(org.json.JSONObject("""{"manifest_version":3,"name":"n","version":"1"$more}"""), "ru") { null }
        assertTrue(manifest("").mayIncognito)
        assertTrue(manifest(""","incognito":"split"""").mayIncognito)
        assertFalse(manifest(""","incognito":"not_allowed"""").mayIncognito)
    }

    @Test fun theSharedRecordHasNoPlaceForIt() {
        val fields = JsonText.fields(SharedExtension.describe("""{"s":"Store"}""", "Blocker", ByteArray(4)))
        assertEquals(setOf("s", "n", "i"), fields.keys)
    }
}
