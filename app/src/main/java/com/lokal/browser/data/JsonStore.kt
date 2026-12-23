package com.lokal.browser.data

import org.json.JSONObject

/**
 * One JSON data file (from VideoPlayer_Android data/JsonStore.kt, over [ProfileFiles]):
 * - the object carries `Version`; an older file goes through [migrate] step by step up to [version];
 * - a file that can't be read (broken JSON, a newer version) is kept as `<name>.broken-<time>` and the store starts over
 *   from [defaults], so the app always starts.
 */
class JsonStore(
    private val files: ProfileFiles,
    private val path: String,
    private val version: Int = 1,
    private val defaults: () -> JSONObject = { JSONObject() },
    /** Turns a file of version `from` into version `from + 1`. */
    private val migrate: (obj: JSONObject, from: Int) -> JSONObject = { o, _ -> o },
    /** The file couldn't be read and everything starts over from [defaults]. */
    private val onBroken: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Synchronized
    fun read(): JSONObject {
        val bytes = files.read(path) ?: return fresh()
        val obj = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
        val fileVersion = obj?.optInt(VERSION_KEY, 0) ?: -1
        if (obj == null || fileVersion > version) {
            files.write("$path.broken-${now()}", bytes)
            // First: broken off right after it, the file is still here and all this happens again.
            onBroken()
            files.delete(path)
            return fresh()
        }
        var o: JSONObject = obj
        for (v in fileVersion until version) o = migrate(o, v)
        if (fileVersion != version) write(o)
        return o
    }

    @Synchronized
    fun write(obj: JSONObject) {
        obj.put(VERSION_KEY, version)
        files.write(path, obj.toString().toByteArray(Charsets.UTF_8))
    }

    private fun fresh(): JSONObject = defaults().also { it.put(VERSION_KEY, version) }

    companion object {
        const val VERSION_KEY = "Version"
    }
}
