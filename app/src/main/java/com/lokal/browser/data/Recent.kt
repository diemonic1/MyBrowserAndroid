package com.lokal.browser.data

/** The last used [limit] keys. Pure, tested in FilesTest. */
class Recent<K>(private val limit: Int) {
    private val keys = LinkedHashSet<K>()

    /** [key] is used now; returns the one that no longer fits. */
    fun touch(key: K): K? {
        keys.remove(key)
        keys.add(key)
        return if (keys.size > limit) keys.first().also(keys::remove) else null
    }

    fun clear() = keys.clear()
}
