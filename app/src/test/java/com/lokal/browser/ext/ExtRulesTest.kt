package com.lokal.browser.ext

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExtRulesTest {
    /** [RuleIndex] maps its files into memory, and Windows deletes such a file only after the garbage collector has let the map go: otherwise every run left the packages behind. */
    @get:Rule val folder = object : TemporaryFolder() {
        override fun delete() {
            super.delete()
            repeat(20) {
                if (!root.exists()) return
                System.gc()
                Thread.sleep(50)
                root.deleteRecursively()
            }
        }
    }

    private fun request(url: String, types: Int = NetType.SCRIPT, from: String? = "site.com", method: String = "GET", tab: Int = 1) = NetRequest(url, types, method, from, from, tab)
    private fun rule(condition: String, action: String = "block", priority: Int = 1, id: Int = 1) =
        "{\"id\":$id,\"priority\":$priority,\"action\":${if (action.startsWith("{")) action else "{\"type\":\"$action\"}"},\"condition\":$condition}"
    private fun find(r: NetRequest, vararg rules: String): RuleMatch = RuleMatch().also { RuleIndex.of(rules.asList()).find(r, it) }
    private fun hits(filter: String, url: String) = find(request(url), rule("{\"urlFilter\":${JSONObject.quote(filter)}}")).action != null

    @Test fun urlFilter() {
        for ((filter, yes, no) in listOf(
            Triple("||ads.com^", listOf("https://ads.com/a", "https://x.ads.com", "http://ads.com:8080/"), listOf("https://badads.com/", "https://ads.com.ru/", "https://a.b/?u=ads.com/")),
            Triple("||ads.", listOf("https://ads.x.com/", "https://a.ads.com/"), listOf("https://uploads.com/")),
            Triple("|https://a.com/", listOf("https://a.com/x"), listOf("https://b.com/?https://a.com/")),
            Triple(".swf|", listOf("https://a.com/x.swf"), listOf("https://a.com/x.swf?1")),
            Triple("/banner/*/img^", listOf("https://a.com/banner/1/2/img?x", "https://a.com/banner/q/img"), listOf("https://a.com/banner/img", "https://a.com/banner/1/imgs")),
            Triple("^ad^", listOf("https://a.com/ad/", "https://a.com/?ad=1", "https://a.com/ad"), listOf("https://a.com/ad.js", "https://a.com/ad-1", "https://a.com/bad/")),
            Triple("a*b", listOf("https://a.com/b"), listOf("https://c.net/zz")),
            Triple("AdS/", listOf("https://a.com/ADS/1"), listOf("https://a.com/1")),
            Triple("*", listOf("https://any.com/"), emptyList()),
            Triple("||a.com^*/x^|", listOf("https://a.com/1/x"), listOf("https://a.com/1/x/y")),
        )) {
            for (u in yes) assertTrue("$filter $u", hits(filter, u))
            for (u in no) assertFalse("$filter $u", hits(filter, u))
        }
        assertFalse("the part after # is not looked at", hits("tail", "https://a.com/#tail"))
        val exact = rule("{\"urlFilter\":\"/Ads/\",\"isUrlFilterCaseSensitive\":true}")
        assertNotNull(find(request("https://a.com/Ads/"), exact).action)
        assertNull(find(request("https://a.com/ads/"), exact).action)
    }

    @Test fun regexFilter() {
        val r = rule("{\"regexFilter\":${JSONObject.quote("^https?:\\/\\/[a-z]{3}\\.com\\/(ad|x)+\\/banner[0-9]")}}")
        assertNotNull(find(request("https://abc.com/adx/Banner7"), r).action)
        assertNull(find(request("https://abcd.com/ad/banner7"), r).action)
        assertNull(find(request("https://abc.com/"), rule("{\"regexFilter\":\"(\"}"), rule("{\"regexFilter\":\"a(?<\"}")).action)
        assertEquals(listOf("/banner"), RulePattern.requiredIn("^https?:\\/\\/[a-z]{3}\\.com(ad|x)+\\/banner[0-9]").filter { "banner" in it })
        assertEquals(emptyList<String>(), RulePattern.requiredIn("abcde|fghij"))
        assertEquals(listOf("abcd"), RulePattern.requiredIn("abcde?(x|y)*q"))
    }

    @Test fun domainsTypesAndMethods() {
        val c = rule("{\"urlFilter\":\"/p.js\",\"initiatorDomains\":[\"site.com\"],\"excludedInitiatorDomains\":[\"good.site.com\"]}")
        assertNotNull(find(request("https://a.com/p.js", from = "www.site.com"), c).action)
        for (from in listOf("a.good.site.com", "othersite.com", null)) assertNull("$from", find(request("https://a.com/p.js", from = from), c).action)
        val d = rule("{\"requestDomains\":[\"b.net\",\"a.com\"],\"excludedRequestDomains\":[\"cdn.a.com\"]}")
        assertNotNull(find(request("https://x.a.com/1"), d).action)
        assertNull(find(request("https://cdn.a.com/1"), d).action)
        assertNull(find(request("https://com/1"), d).action)

        val third = rule("{\"urlFilter\":\"/p\",\"domainType\":\"thirdParty\"}")
        assertNull(find(request("https://cdn.site.co.uk/p", from = "www.site.co.uk"), third).action)
        assertNotNull(find(request("https://other.co.uk/p", from = "www.site.co.uk"), third).action)
        assertNotNull(find(request("https://one.github.io/p", from = "two.github.io"), third).action)

        val any = rule("{\"urlFilter\":\"/p\"}")
        assertNull("a page itself only when it is named", find(request("https://a.com/p", NetType.MAIN), any).action)
        assertNotNull(find(request("https://a.com/p", NetType.MAIN), rule("{\"urlFilter\":\"/p\",\"resourceTypes\":[\"main_frame\"]}")).action)
        val image = rule("{\"urlFilter\":\"/p\",\"resourceTypes\":[\"image\"]}")
        assertNull(find(request("https://a.com/p"), image).action)
        assertNotNull("not sure of the type", find(request("https://a.com/p", NetType.IMAGE or NetType.XHR), image).action)
        assertNull(find(request("https://a.com/p"), rule("{\"urlFilter\":\"/p\",\"excludedResourceTypes\":[\"script\"]}")).action)
        val post = rule("{\"urlFilter\":\"/p\",\"requestMethods\":[\"post\"]}")
        assertNull(find(request("https://a.com/p"), post).action)
        assertNotNull(find(request("https://a.com/p", method = "POST"), post).action)
        val worker = rule("{\"tabIds\":[-1]}")
        assertNull(find(request("https://a.com/p"), worker).action)
        assertNotNull(find(request("https://a.com/p", tab = -1), worker).action)
    }

    @Test fun prioritiesAndWhatIsSkipped() {
        val block = rule("{\"urlFilter\":\"||a.com^\"}", id = 1)
        val allow = rule("{\"urlFilter\":\"/ok/\"}", "allow", id = 2)
        assertEquals(RuleAction.Allow, find(request("https://a.com/ok/"), block, allow).action)
        assertEquals(RuleAction.Block, find(request("https://a.com/no/"), block, allow).action)
        val strong = rule("{\"urlFilter\":\"/ok/x\"}", priority = 5, id = 3)
        assertEquals(3, find(request("https://a.com/ok/x"), block, allow, strong).id)
        val redirect = rule("{\"urlFilter\":\"/ok/x\"}", "{\"type\":\"redirect\",\"redirect\":{\"extensionPath\":\"/w/noop.js\"}}", 5, 4)
        assertEquals("block before redirect", 3, find(request("https://a.com/ok/x"), redirect, strong).id)
        assertEquals("w/noop.js", find(request("https://a.com/ok/x"), redirect, block).redirect)

        val b = RuleIndex.Builder()
        for (r in listOf(
            rule("{}", "{\"type\":\"redirect\",\"redirect\":{\"extensionPath\":\"/../../data.json\"}}"), rule("{}", "{\"type\":\"redirect\",\"redirect\":{\"extensionPath\":\"/w/..\\\\..\\\\x\"}}"),
            rule("{}", "{\"type\":\"redirect\",\"redirect\":{\"url\":\"https://evil.com/\"}}"), rule("{}", "{\"type\":\"redirect\",\"redirect\":{\"transform\":{}}}"),
            rule("{}", "modifyHeaders"), rule("{\"responseHeaders\":[{\"header\":\"x\"}]}"), "{\"id\":1}", "nonsense",
        )) b.add(r)
        assertEquals(8, b.skipped)
    }

    private fun rules(saved: JSONObject = JSONObject(), version: String = "1", save: (JSONObject) -> Unit = {}): ExtRules {
        val files = mapOf(
            "manifest.json" to "{\"manifest_version\":3,\"version\":\"$version\",\"permissions\":[\"declarativeNetRequest\"],\"declarative_net_request\":{\"rule_resources\":[" +
                "{\"id\":\"one\",\"enabled\":true,\"path\":\"one.json\"},{\"id\":\"two\",\"enabled\":false,\"path\":\"/two.json\"},{\"id\":\"out\",\"enabled\":true,\"path\":\"../x\"}]}}",
            "one.json" to "[${rule("{\"urlFilter\":\"/one\"}", id = 7)}, ${rule("{\"urlFilter\":\"/both\"}", id = 8)}]", "two.json" to "[${rule("{\"urlFilter\":\"/two\"}")}]",
        ).mapValues { it.value.toByteArray() }
        return ExtRules(ExtManifest.parse(files::get), { files[it]?.inputStream() }, File(folder.root, "v$version"), saved, save).also(ExtRules::prepare)
    }
    private fun ExtRules.on(path: String, frames: List<NetRequest> = emptyList()) = decide(request("https://a.com$path"), frames)?.action

    @Test fun listsAndOwnRules() {
        var saved = JSONObject()
        val r = rules { saved = it }
        assertEquals(setOf("one"), r.enabledLists())
        assertEquals(RuleAction.Block, r.on("/one"))
        assertNull(r.on("/two"))
        r.setLists(listOf("two"), emptyList())
        r.setOff("one", listOf(7), emptyList())
        r.change(false, emptyList(), listOf(rule("{\"urlFilter\":\"/dyn\"}", id = 1)))
        r.change(true, emptyList(), listOf(rule("{\"urlFilter\":\"/ses\"}", id = 1)))
        fun look(x: ExtRules) = listOf("/one", "/both", "/two", "/dyn", "/ses").map { x.on(it) != null }
        assertEquals(listOf(false, true, true, true, true), look(r))
        assertThrows(IllegalArgumentException::class.java) { r.change(false, emptyList(), listOf(rule("{}", id = 1))) }
        assertThrows(IllegalArgumentException::class.java) { r.setLists(listOf("three"), emptyList()) }
        // After a restart; and after an update, which brings back the lists of the package.
        assertEquals(listOf(false, true, true, true, false), look(rules(JSONObject(saved.toString()))))
        assertEquals(listOf(true, true, false, true, false), look(rules(JSONObject(saved.toString()), "2")))
        r.change(false, listOf(1), emptyList())
        assertNull(r.on("/dyn"))
    }

    @Test fun pageLetThroughWhole() {
        val r = rules()
        r.change(false, emptyList(), listOf(rule("{\"requestDomains\":[\"site.com\"],\"resourceTypes\":[\"main_frame\"]}", "allowAllRequests", 100)))
        assertEquals(RuleAction.AllowAll, r.on("/one", listOf(request("https://www.site.com/", NetType.MAIN, null))))
        assertEquals(RuleAction.Block, r.on("/one", listOf(request("https://www.other.com/", NetType.MAIN, null))))
    }

    @Test fun types() {
        fun guess(url: String, accept: String, vararg more: Pair<String, String>, other: Boolean = true, method: String = "GET") = NetType.guess(url, method, false, other) { (mapOf("Accept" to accept) + more)[it] }
        assertEquals(NetType.FRAME, guess("https://a.com/", "text/html,*/*"))
        assertEquals(NetType.IMAGE, guess("https://a.com/x.js", "image/avif,*/*"))
        assertEquals(NetType.SCRIPT, guess("https://a.com/x.js?y=1.png", "*/*"))
        assertEquals(0, guess("https://a.com/tag", "*/*") and NetType.XHR)
        assertNotEquals(0, guess("https://a.com/tag", "*/*", "Origin" to "https://b.com") and NetType.XHR)
        assertEquals(NetType.PING, guess("https://a.com/tag", "*/*", "Content-Type" to "text/ping", method = "POST"))
        assertEquals(NetType.XHR, guess("https://a.com/tag", "*/*", method = "POST"))
    }

    /** EasyPrivacy forbids every ping to another site; pieces of a YouTube video are asked for with POST. */
    @Test fun videoIsNotPing() {
        val r = rules()
        r.change(false, emptyList(), listOf(rule("{\"domainType\":\"thirdParty\",\"resourceTypes\":[\"ping\"]}", "block", 100)))
        val url = "https://rr5---sn-5hne6nsd.googlevideo.com/videoplayback?expire=1"
        val type = NetType.guess(url, "POST", false, true) { mapOf("Accept" to "*/*", "Origin" to "https://m.youtube.com")[it] }
        assertNull(r.decide(request(url, type, "m.youtube.com"), emptyList()))
    }

    @Test fun onlyNeededListsAreKept() {
        val zip = folder.newFile()
        val lists = "[{\"id\":\"AR\",\"languages\":[\"ar\"]},{\"id\":\"RU\",\"languages\":[\"ru\",\"uk\"]},{\"id\":\"ALL\"},{\"id\":\"ON\",\"languages\":[\"fr\"]}]"
        val manifest = "{\"manifest_version\":3,\"version\":\"1\",\"permissions\":[\"declarativeNetRequest\"],\"declarative_net_request\":{\"rule_resources\":[{\"id\":\"ON\",\"enabled\":true,\"path\":\"data/rules/dnr/ON\"}]}}"
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            for ((n, t) in listOf("manifest.json" to manifest, "data/rules/index.json" to lists, "a.js" to "", "a.js.map" to "") + listOf("AR", "RU", "ALL", "ON").flatMap { listOf("data/rules/dnr/$it" to "", "data/rules/dnr/$it.map" to "", "data/rules/abp/$it" to "") }) {
                z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry()
            }
        }
        ExtPackage(zip).use { assertEquals(setOf("a.js.map", "data/rules/dnr/AR", "data/rules/dnr/AR.map", "data/rules/abp/AR"), SlimPackage.extra(it, setOf("ru"))) }
    }

    /** With the packages from the store, if they are here (.cache/ext/crx): what is left out and how long it takes. */
    @Test fun realPackages() {
        val cache = File("../.cache/ext/crx")
        assumeTrue(cache.isDirectory)
        for (id in listOf("ddkjiahejlhfcafbddmgiahcphecmpfh", "gighmmpiobklfepjocnamgkkbiglidom")) {
            val crx = File(cache, "$id.crx").takeIf(File::isFile) ?: continue
            val whole = folder.newFile().also { CrxFile.check(crx, id).writeZip(it) }
            val slim = folder.newFile()
            val zip = if (SlimPackage.make(whole, slim, setOf("ru"))) slim else whole
            println("$id rules package ${whole.length() / 1024} KB -> ${zip.length() / 1024} KB")
            ExtPackage(zip).use { p ->
                val m = ExtManifest.parse(p::read)
                val dir = File(folder.root, id)
                val r = ExtRules(m, p::open, dir)
                val from = System.nanoTime()
                r.prepare()
                val built = System.nanoTime()
                val urls = listOf(
                    "https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://www.google-analytics.com/analytics.js", "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                    "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a9/Example.jpg/220px-Example.jpg", "https://static.site.com/assets/js/main.4f3a2b.js?v=12",
                ).map { it to NetType.SCRIPT }
                for ((u, t) in urls) println("$id ${r.decide(request(u, t), emptyList())?.action} $u")
                repeat(3000) { for ((u, t) in urls) r.decide(request(u, t), emptyList()) }
                val end = System.nanoTime()
                println("$id rules ${r.count}, index ${dir.walk().sumOf { if (it.isFile) it.length() else 0 } / 1024} KB, built in ${(built - from) / 1_000_000} ms, ${(end - built) / 15_000_000_000.0} ms a request")
                assertTrue(r.decide(request(urls[2].first), emptyList())?.action in setOf(RuleAction.Redirect, RuleAction.Block))
                assertNull(r.decide(request(urls[4].first), emptyList()))
            }
        }
    }
}
