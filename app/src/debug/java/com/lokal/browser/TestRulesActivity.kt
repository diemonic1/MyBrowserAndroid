package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.util.Log
import com.lokal.browser.data.AppData
import com.lokal.browser.ext.ExtManifest
import com.lokal.browser.ext.ExtPackage
import com.lokal.browser.ext.ExtRules
import com.lokal.browser.ext.NetRequest
import com.lokal.browser.ext.NetType
import java.io.File
import kotlin.concurrent.thread

/**
 * How quick the rules of installed extensions are: `am start -n com.diemonic.myBrowser/com.lokal.browser.TestRulesActivity`, the answer — in logcat, tag `TestRules`.
 * Indexes are built aside and deleted; nothing of the user's is changed.
 */
class TestRulesActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thread {
            for (e in AppData.extensions.installed) try { measure(e.id, AppData.extensions.packageOf(e)) } catch (x: Exception) { Log.w(TAG, e.id, x) }
            Log.i(TAG, "done")
            runOnUiThread(::finish)
        }
    }

    private fun measure(id: String, file: File): Unit = ExtPackage(file).use { p ->
        val m = ExtManifest.parse(p::read)
        if (!m.hasRules) return
        val folder = File(cacheDir, "rules-check-$id")
        folder.deleteRecursively()
        val before = heap()
        val times = List(2) {
            val from = System.nanoTime()
            ExtRules(m, p::open, folder).prepare()
            (System.nanoTime() - from) / 1_000_000
        }
        val rules = ExtRules(m, p::open, folder).also(ExtRules::prepare)
        val after = heap()
        val requests = URLS.map { NetRequest(it, NetType.SCRIPT, "GET", "www.example.com", "www.example.com", 1) }
        val each = ArrayList<Long>()
        repeat(400) { for (r in requests) { val from = System.nanoTime(); rules.decide(NetRequest(r.url, r.types, r.method, r.initiator, r.top, r.tab), emptyList()); each += System.nanoTime() - from } }
        val first = each.take(requests.size).average() / 1000
        each.sort()
        Log.i(TAG, "$id: ${file.length() / 1024} KB package, ${rules.count} rules, index ${folder.listFiles()!!.sumOf(File::length) / 1024} KB, built ${times[0]} ms, opened ${times[1]} ms, heap +${(after - before) / 1024} KB; " +
            "a request: first %.0f, middle %.0f, 99%% %.0f µs".format(first, each[each.size / 2] / 1000.0, each[each.size * 99 / 100] / 1000.0))
        folder.deleteRecursively()
        Unit
    }

    private fun heap(): Long { repeat(2) { Runtime.getRuntime().gc(); Thread.sleep(150) }; return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } + Debug.getNativeHeapAllocatedSize() }

    private companion object {
        const val TAG = "TestRules"
        val URLS = listOf(
            "https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://www.google-analytics.com/analytics.js", "https://static.example.com/assets/js/main.4f3a2b.js?v=12",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a9/Example.jpg/220px-Example.jpg", "https://cdn.example.net/player/v3/chunk-vendors.js", "https://mc.yandex.ru/metrika/tag.js",
            "https://www.example.com/api/v2/items?offset=20&limit=40&sort=date&token=abcdefghijklmnopqrstuvwxyz0123456789&fields=id,title,preview,author,comments,rating", "https://fonts.gstatic.com/s/roboto/v30/KFOmCnqEu92Fr1Mu4mxK.woff2",
        )
    }
}
