package com.lokal.browser.ext

import com.lokal.browser.sync.JsonError
import com.lokal.browser.sync.JsonText
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** What a rule does. The order is that of Chrome: of two rules with the same priority the one that stands first here wins. */
enum class RuleAction { Allow, AllowAll, Block, Redirect }

/** The rule that has won so far. */
class RuleMatch {
    var priority = 0
    var action: RuleAction? = null
    var id = 0
    var redirect: String? = null

    fun beats(priority: Int, action: Int) = this.action.let { it != null && (this.priority > priority || this.priority == priority && it.ordinal <= action) }
}

/**
 * Rules of `declarativeNetRequest` made ready for quick search: a file that is mapped into memory, not read (docs/agents/EXTENSIONS.md). Each rule
 * is filed under one word or four letters of its pattern, or under its domains, so for an address only a few are compared. Any thread, pure.
 */
class RuleIndex private constructor(private val b: ByteBuffer) {
    val size: Int
    private val mask: Int
    private val table: Int
    private val lists: Int
    private val rules: Int
    private val extras: Int
    private val longs: Int
    private val texts: Int

    init {
        b.order(ByteOrder.LITTLE_ENDIAN)
        if (b.capacity() < HEADER * 4 || b.getInt(0) != MAGIC || b.getInt(4) != b.capacity()) throw IOException("Not an index of rules")
        size = b.getInt(8)
        mask = b.getInt(12)
        table = b.getInt(16)
        lists = b.getInt(20)
        rules = b.getInt(24)
        extras = b.getInt(28)
        longs = b.getInt(32)
        texts = b.getInt(36)
    }

    /** Compiled when first needed; null inside — it can't be. */
    private val patterns = ConcurrentHashMap<Int, java.util.Optional<Pattern>>()

    /** Looks for a rule better than [best]. [onlyFrames] — only `allowAllRequests`. [off] — ids of rules turned off by the extension. */
    fun find(r: NetRequest, best: RuleMatch, onlyFrames: Boolean = false, off: Set<Int>? = null) {
        for (key in r.keys) {
            var slot = key and mask
            while (true) {
                val at = table + slot * 8
                val k = b.getInt(at)
                if (k == 0) break
                if (k == key) { look(lists + b.getInt(at + 4) * 4, r, best, onlyFrames, off); break }
                slot = slot + 1 and mask
            }
        }
    }

    private fun look(list: Int, r: NetRequest, best: RuleMatch, onlyFrames: Boolean, off: Set<Int>?) {
        for (i in 1..b.getInt(list)) {
            val n = b.getInt(list + i * 4)
            val at = rules + n * RULE
            val priority = b.getInt(at + 4)
            val flags = b.getInt(at + 8)
            val action = flags and 7
            // The best ones stand first in a list.
            if (best.beats(priority, action)) return
            if (onlyFrames && action != RuleAction.AllowAll.ordinal) continue
            if (flags ushr 16 and r.types == 0 || !fits(n, at, flags, r)) continue
            val id = b.getInt(at)
            if (off != null && id in off) continue
            best.priority = priority
            best.action = RuleAction.entries[action]
            best.id = id
            best.redirect = if (action == RuleAction.Redirect.ordinal) extra(at, 6).let { text(it, extra(at, 7)) } else null
        }
    }

    private fun extra(rule: Int, n: Int): Int = b.getInt(rule + 20).let { if (it == 0) 0 else b.getInt(extras + (it - 1) * 4 + n * 4) }
    private fun text(at: Int, length: Int) = String(ByteArray(length) { b.get(texts + at + it) }, Charsets.UTF_8)

    private fun fits(n: Int, at: Int, flags: Int, r: NetRequest): Boolean {
        val party = flags shr 3 and 3
        if (party == 1 && r.isThirdParty || party == 2 && !r.isThirdParty) return false
        val more = b.getInt(at + 12)
        if (more and 255 != 0 && more and 255 and METHODS.getOrDefault(r.method, 128) == 0) return false
        if (b.getInt(at + 20) != 0) {
            if (!among(extra(at, 0), r.initiatorDomains, true) || !among(extra(at, 1), r.requestDomains, true) || !among(extra(at, 4), r.topDomains, true)) return false
            if (!among(extra(at, 2), r.initiatorDomains, false) || !among(extra(at, 3), r.requestDomains, false) || !among(extra(at, 5), r.topDomains, false)) return false
            val tab = longArrayOf(r.tab.toLong())
            if (!among(extra(at, 8), tab, true) || !among(extra(at, 9), tab, false)) return false
        }
        val length = more ushr 8
        if (length == 0) return true
        val from = texts + b.getInt(at + 16)
        if (flags and REGEX == 0) return RulePattern.matches(b, from, from + length, flags shr 7 and 3, flags and RIGHT != 0, r, if (flags and CASE != 0) r.bytes else r.lower)
        val p = patterns.getOrPut(n) {
            java.util.Optional.ofNullable(try { Pattern.compile(text(from - texts, length), if (flags and CASE != 0) 0 else Pattern.CASE_INSENSITIVE) } catch (_: PatternSyntaxException) { null })
        }
        return p.isPresent && p.get().matcher(r.url).find()
    }

    /** [wanted] — one of [mine] has to be in the list, otherwise none of them may be. No list — anything goes. */
    private fun among(list: Int, mine: LongArray?, wanted: Boolean): Boolean {
        if (list == 0) return true
        if (mine == null) return !wanted
        val start = longs + (list - 1) * 8
        val count = b.getLong(start).toInt()
        for (x in mine) {
            var l = 1
            var h = count
            while (l <= h) {
                val m = l + h ushr 1
                val v = b.getLong(start + m * 8)
                if (v == x) return wanted
                if (v < x) l = m + 1 else h = m - 1
            }
        }
        return !wanted
    }

    // ───────────────────────────── building ─────────────────────────────

    /** Collects rules, then puts them into the form that is searched. What WebView can't do is left out: [skipped]. */
    class Builder {
        private class Rule(
            val id: Int, val priority: Int, val flags: Int, val methods: Int, val pattern: ByteArray, val lists: List<LongArray?>, val redirect: ByteArray?,
            /** Words, then parts of four letters. */ val words: IntArray, val grams: IntArray,
        )
        private val all = ArrayList<Rule>()
        private val wordCount = HashMap<Int, Int>()
        private val gramCount = HashMap<Int, Int>()
        var skipped = 0
            private set

        /** One rule as an extension gives it. A broken one is skipped: it mustn't take the others with it. */
        fun add(json: String) {
            val rule = try { read(JsonText.parse(json) as? Map<*, *> ?: throw JsonError("Not a rule")) } catch (_: JsonError) { null } catch (_: ArithmeticException) { null }
            if (rule == null) { skipped++; return }
            all += rule
            for (w in rule.words) wordCount[w] = (wordCount[w] ?: 0) + 1
            for (g in rule.grams) gramCount[g] = (gramCount[g] ?: 0) + 1
        }

        private fun read(o: Map<*, *>): Rule? {
            fun int(v: Any?, other: Int) = (v as? Number)?.toInt() ?: other
            val c = o["condition"] as? Map<*, *> ?: return null
            val action = o["action"] as? Map<*, *> ?: return null
            // Known only when the answer has come, and then it is too late.
            if (c.keys.any { it == "responseHeaders" || it == "excludedResponseHeaders" }) return null
            var redirect: String? = null
            val what = when (action["type"]) {
                "allow" -> RuleAction.Allow
                "allowAllRequests" -> RuleAction.AllowAll
                "block" -> RuleAction.Block
                "redirect" -> {
                    val to = action["redirect"] as? Map<*, *> ?: return null
                    // Another answer can be given, but the request can't be sent elsewhere.
                    redirect = (to["extensionPath"] as? String)?.let { ExtManifest.path(it) } ?: (to["url"] as? String)?.takeIf { it.startsWith("data:") } ?: return null
                    RuleAction.Redirect
                }
                else -> return null
            }
            fun names(key: String) = (c[key] as? List<*>)?.takeIf { it.isNotEmpty() }
            val types = names("resourceTypes")?.let(NetType::mask) ?: (NetType.ALL and NetType.MAIN.inv() and NetType.mask(names("excludedResourceTypes").orEmpty()).inv())
            if (types == 0) return null
            fun methods(key: String) = names(key).orEmpty().fold(0) { m, n -> m or (METHODS[(n as? String)?.uppercase()] ?: 128) }
            val methods = methods("requestMethods").let { if (it != 0) it else methods("excludedRequestMethods").let { x -> if (x == 0) 0 else 255 and x.inv() } }
            fun domains(vararg keys: String) = keys.firstNotNullOfOrNull { c[it] as? List<*> }?.takeIf { it.isNotEmpty() }?.map { RuleHash.domain((it as? String).orEmpty().lowercase()) }?.toLongArray()?.also(LongArray::sort)
            fun tabs(key: String) = names(key)?.map { int(it, -2).toLong() }?.toLongArray()?.also(LongArray::sort)
            val lists = listOf(
                domains("initiatorDomains", "domains"), domains("requestDomains"), domains("excludedInitiatorDomains", "excludedDomains"), domains("excludedRequestDomains"),
                domains("topDomains"), domains("excludedTopDomains"), tabs("tabIds"), tabs("excludedTabIds"),
            )
            val party = when (c["domainType"]) { "firstParty" -> 1; "thirdParty" -> 2; else -> 0 }
            val exact = c["isUrlFilterCaseSensitive"] == true
            var flags = what.ordinal or (party shl 3) or (if (exact) CASE else 0) or (types shl 16)
            val regex = c["regexFilter"] as? String
            val filter = c["urlFilter"] as? String
            var words = NONE
            var grams = NONE
            val pattern: ByteArray
            if (regex != null) {
                flags = flags or REGEX
                pattern = regex.toByteArray()
                grams = RulePattern.requiredIn(regex).flatMap { RulePattern.grams(it.lowercase().toByteArray()).asIterable() }.toIntArray()
            } else {
                var f = filter.orEmpty()
                // Not ASCII: no address looks so.
                if (f.any { it.code > 127 }) return null
                val left = if (f.startsWith("||")) 2 else if (f.startsWith("|")) 1 else 0
                f = f.drop(left)
                val right = f.endsWith("|")
                if (right) f = f.dropLast(1)
                if (left == 0) f = f.trimStart('*')
                if (!right) f = f.trimEnd('*')
                flags = flags or (left shl 7) or (if (right) RIGHT else 0)
                val low = f.lowercase().toByteArray()
                pattern = if (exact) f.toByteArray() else low
                words = RulePattern.words(low, left != 0, right)
                grams = RulePattern.grams(low)
            }
            return Rule(int(o["id"], 0), int(o["priority"], 1), flags, methods, pattern, lists, redirect?.toByteArray(), words, grams)
        }

        /** What the rule is filed under: the rarest there is. */
        private fun keysOf(r: Rule): List<Int> {
            val word = r.words.minByOrNull { wordCount[it]!! }
            val often = word?.let { wordCount[it]!! } ?: Int.MAX_VALUE
            if (often <= FEW) return listOf(word!!)
            val gram = r.grams.minByOrNull { gramCount[it]!! }
            if (gram != null && gramCount[gram]!! <= FEW) return listOf(gram)
            r.lists[1]?.let { l -> return l.map { RuleHash.domainKey(it, RuleHash.REQUEST) } }
            r.lists[0]?.let { l -> return l.map { RuleHash.domainKey(it, RuleHash.INITIATOR) } }
            return listOf(if (word != null && (gram == null || often <= gramCount[gram]!!)) word else gram ?: RuleHash.ANY)
        }

        fun build(): ByteArray {
            // The best first: so do they stand in every list.
            all.sortWith(compareBy<Rule> { -it.priority }.thenBy { it.flags and 7 })
            val filed = HashMap<Int, IntList>()
            for ((i, r) in all.withIndex()) for (k in keysOf(r).distinct()) filed.getOrPut(k) { IntList() }.add(i)

            val lists = IntList()
            var slots = 16
            while (slots < filed.size * 2) slots *= 2
            val table = IntArray(slots * 2)
            for ((key, items) in filed) {
                var slot = key and slots - 1
                while (table[slot * 2] != 0) slot = slot + 1 and slots - 1
                table[slot * 2] = key
                table[slot * 2 + 1] = lists.size
                lists.add(items.size)
                for (i in 0 until items.size) lists.add(items[i])
            }

            val extras = IntList()
            val longs = LongList()
            val known = HashMap<List<Long>, Int>()
            val texts = java.io.ByteArrayOutputStream()
            fun list(l: LongArray?): Int = if (l == null) 0 else known.getOrPut(l.asList()) { (longs.size + 1).also { longs.add(l.size.toLong()); l.forEach(longs::add) } }
            val rules = IntList()
            for (r in all) {
                var extra = 0
                if (r.redirect != null || r.lists.any { it != null }) {
                    extra = extras.size + 1
                    for (i in 0..5) extras.add(list(r.lists[i]))
                    extras.add(texts.size() + r.pattern.size)
                    extras.add(r.redirect?.size ?: 0)
                    extras.add(list(r.lists[6]))
                    extras.add(list(r.lists[7]))
                }
                for (x in intArrayOf(r.id, r.priority, r.flags, r.methods or (r.pattern.size shl 8), texts.size(), extra)) rules.add(x)
                texts.write(r.pattern)
                r.redirect?.let(texts::write)
            }

            val at = IntArray(7)
            var end = HEADER * 4
            for ((i, bytes) in listOf(table.size * 4, lists.size * 4, rules.size * 4, extras.size * 4, longs.size * 8, texts.size()).withIndex()) { at[i] = end; end += bytes }
            val out = ByteBuffer.allocate(end).order(ByteOrder.LITTLE_ENDIAN)
            for (x in intArrayOf(MAGIC, end, all.size, slots - 1, at[0], at[1], at[2], at[3], at[4], at[5])) out.putInt(x)
            out.position(HEADER * 4)
            table.forEach(out::putInt)
            for (l in listOf(lists, rules, extras)) for (i in 0 until l.size) out.putInt(l[i])
            for (i in 0 until longs.size) out.putLong(longs[i])
            out.put(texts.toByteArray())
            return out.array()
        }
    }

    private class IntList { var a = IntArray(8); var size = 0; fun add(x: Int) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = x }; operator fun get(i: Int) = a[i] }
    private class LongList { var a = LongArray(8); var size = 0; fun add(x: Long) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = x }; operator fun get(i: Int) = a[i] }

    companion object {
        /** The last digits change with the form of the file: an old one is then built anew. */
        private const val MAGIC = 0x4d425201
        private const val HEADER = 16
        private const val RULE = 24
        private const val CASE = 32
        private const val REGEX = 64
        private const val RIGHT = 512
        private const val FEW = 24
        private val NONE = IntArray(0)
        private val METHODS = mapOf("GET" to 1, "POST" to 2, "HEAD" to 4, "PUT" to 8, "DELETE" to 16, "OPTIONS" to 32, "PATCH" to 64, "CONNECT" to 128)

        fun of(rules: Iterable<String>): RuleIndex = RuleIndex(ByteBuffer.wrap(Builder().apply { rules.forEach(::add) }.build()))

        fun open(file: File): RuleIndex = RandomAccessFile(file, "r").use { f -> RuleIndex(f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length())) }

        /** A file of an extension with an array of rules → a file with the index. Written aside first: half of an index must never be found. */
        fun build(from: InputStream, to: File) {
            val b = Builder()
            eachItem(from, b::add)
            to.parentFile?.mkdirs()
            val part = File(to.path + ".part")
            DataOutputStream(part.outputStream()).use { it.write(b.build()) }
            if (!part.renameTo(to)) throw IOException("Can't write the rules")
        }

        /** Texts of the items of a JSON array, one by one: such files are of many megabytes. */
        fun eachItem(from: InputStream, item: (String) -> Unit) {
            val input = from.reader(Charsets.UTF_8)
            val buffer = CharArray(65_536)
            val text = StringBuilder()
            var depth = 0
            var inString = false
            var escaped = false
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                for (i in 0 until n) {
                    val c = buffer[i]
                    if (depth >= 2) text.append(c)
                    if (inString) {
                        if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
                    } else when (c) {
                        '"' -> inString = true
                        '{', '[' -> { if (++depth == 2) { text.setLength(0); text.append(c) }; if (depth > 32) throw JsonError("Too deep") }
                        '}', ']' -> if (--depth == 1) item(text.toString()) else if (depth < 0) throw JsonError("Broken JSON")
                    }
                }
            }
            if (depth != 0 || inString) throw JsonError("Broken JSON")
        }
    }
}

/** Comparing an address with `urlFilter`: `||` — from the beginning of a domain, `|` — from the beginning or to the end, `*` — anything, `^` — a separator. Pure. */
object RulePattern {
    private const val STAR = '*'.code.toByte()
    private const val CARET = '^'.code.toByte()

    private fun isSeparator(b: Byte) = !(b in 97..122 || b in 65..90 || b in 48..57 || b == '_'.code.toByte() || b == '-'.code.toByte() || b == '.'.code.toByte() || b == '%'.code.toByte())

    /** The pattern is [from]..[to] of [p], without `|` at its ends. [left]: 0 — anywhere, 1 — `|`, 2 — `||`. */
    fun matches(p: ByteBuffer, from: Int, to: Int, left: Int, right: Boolean, r: NetRequest, url: ByteArray): Boolean = when (left) {
        0 -> run(p, from, to, right, url, 0, from)
        1 -> run(p, from, to, right, url, 0, -1)
        else -> {
            var found = false
            var at = r.hostStart
            while (at < r.hostEnd) {
                if (run(p, from, to, right, url, at, -1)) { found = true; break }
                while (at < r.hostEnd && url[at] != '.'.code.toByte()) at++
                at++
            }
            found
        }
    }

    /** [free] — where in the pattern to come back to and try further; -1 — nowhere yet. */
    private fun run(p: ByteBuffer, from: Int, to: Int, right: Boolean, url: ByteArray, start: Int, free: Int): Boolean {
        var i = start
        var j = from
        var back = free
        var backTo = start
        while (true) {
            if (j == to) {
                if (!right || i == url.size) return true
            } else {
                val c = p.get(j)
                if (c == STAR) { back = ++j; backTo = i; continue }
                if (i < url.size) {
                    if (c == url[i] || c == CARET && isSeparator(url[i])) { i++; j++; continue }
                } else if (c == CARET && (j until to).all { p.get(it) == CARET || p.get(it) == STAR }) return true
            }
            if (back < 0 || ++backTo > url.size) return false
            i = backTo
            j = back
        }
    }

    /** Whole words of the pattern: in an address they stand just as separately. */
    fun words(p: ByteArray, left: Boolean, right: Boolean): IntArray {
        val found = ArrayList<Int>()
        var i = 0
        while (i < p.size) {
            if (!RuleHash.isWord(p[i])) { i++; continue }
            val from = i
            while (i < p.size && RuleHash.isWord(p[i])) i++
            if (i - from >= 2 && (if (from == 0) left else p[from - 1] != STAR) && (if (i == p.size) right else p[i] != STAR)) found += RuleHash.word(p, from, i)
        }
        return found.distinct().toIntArray()
    }

    fun grams(p: ByteArray): IntArray = (0..p.size - RuleHash.GRAM).filter { at -> (at until at + RuleHash.GRAM).none { p[it] == STAR || p[it] == CARET } }.map { RuleHash.gram(p, it) }.distinct().toIntArray()

    /** Pieces of text without which a regular expression can't be found; none — nothing is known for sure. */
    fun requiredIn(regex: String): List<String> {
        val found = ArrayList<String>()
        val now = StringBuilder()
        fun cut() { if (now.length >= RuleHash.GRAM) found += now.toString(); now.setLength(0) }
        var i = 0
        while (i < regex.length) {
            when (val c = regex[i]) {
                '|' -> return emptyList()
                '(', '[' -> { cut(); i = skip(regex, i); if (i < 0) return emptyList() }
                '\\' -> { val e = regex.getOrNull(++i) ?: return emptyList(); if (e.isLetterOrDigit()) { if (e in "xucpPQ0123456789") return emptyList(); cut() } else now.append(e) }
                '?', '*', '{' -> { if (now.isNotEmpty()) now.setLength(now.length - 1); cut(); if (c == '{') { i = regex.indexOf('}', i); if (i < 0) return emptyList() } }
                '+', '.', '^', '$' -> cut()
                else -> now.append(c)
            }
            i++
        }
        cut()
        return found
    }

    /** The end of a group or of a class that begins at [from]. */
    private fun skip(s: String, from: Int): Int {
        var i = from
        var depth = 0
        while (i < s.length) {
            when (s[i]) {
                '\\' -> i++
                '[' -> { i++; if (s.getOrNull(i) == '^') i++; if (s.getOrNull(i) == ']') i++; while (i < s.length && s[i] != ']') { if (s[i] == '\\') i++; i++ } }
                '(' -> depth++
                ')' -> depth--
            }
            if (depth == 0) return if (i < s.length) i else -1
            i++
        }
        return -1
    }
}
