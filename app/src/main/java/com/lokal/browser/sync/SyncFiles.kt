package com.lokal.browser.sync

import java.time.Instant

/** The main file of a device: written last, says which versions of its other files are in force (SYNC.md, 4). */
class SyncManifest(val name: String = "", val utc: String = "", val files: Map<String, String> = emptyMap(), val format: Int = FORMAT, /** For the statistics; null — an old version. */ val requests: RequestCounts? = null,
    /** The last call to the others to sync now: every new one has its own value (the time); only compared. */ val call: String? = null) {
    fun toJson(): String = JsonText.of(
        "Format" to "$format", "Name" to JsonText.quote(name), "Utc" to JsonText.quote(utc),
        "Files" to JsonText.of(files.map { it.key to JsonText.quote(it.value) }), "Requests" to requests?.toJson(), "Call" to call?.let(JsonText::quote),
    )

    companion object {
        const val FORMAT = 1

        fun fromJson(text: String): SyncManifest {
            val f = JsonText.fields(text)
            return SyncManifest(
                JsonText.string(f["Name"]).orEmpty(), JsonText.string(f["Utc"]).orEmpty(),
                JsonText.fields(f["Files"] ?: "{}").mapValues { JsonText.string(it.value).orEmpty() }, JsonText.long(f["Format"])?.toInt() ?: FORMAT, RequestCounts.read(f["Requests"]), JsonText.string(f["Call"]),
            )
        }

        /** Whole seconds: .NET doesn't read more than seven digits after them. */
        fun utc(now: Long): String = Instant.ofEpochSecond(now / 1000).toString()
    }
}

/** Where a picture lies in a pack `k-…`. */
data class BlobPlace(val pack: String, val offset: Int, val length: Int) {
    companion object {
        fun write(index: Map<String, BlobPlace>): String = JsonText.of(index.map { (hash, p) ->
            hash to JsonText.of("Pack" to JsonText.quote(p.pack), "Offset" to "${p.offset}", "Length" to "${p.length}")
        })

        fun read(text: String): LinkedHashMap<String, BlobPlace> {
            val found = LinkedHashMap<String, BlobPlace>()
            for ((hash, place) in JsonText.fields(text)) {
                val f = JsonText.fields(place)
                found[hash] = BlobPlace(JsonText.string(f["Pack"]).orEmpty(), JsonText.long(f["Offset"])?.toInt() ?: -1, JsonText.long(f["Length"])?.toInt() ?: -1)
            }
            return found
        }
    }
}

/** What of this device is in the cloud. */
internal class Published(
    /** The mark of the sync key: another password, bucket or folder — everything is sent anew. */
    val key: String,
    val files: LinkedHashMap<String, String> = LinkedHashMap(),
    /** "c" or a profile → hash → place. */
    val blobs: LinkedHashMap<String, Map<String, BlobPlace>> = LinkedHashMap(),
    /** Files are being sent and the manifest doesn't know of them yet: it has to be written even if nothing changes any more. */
    var unfinished: Boolean = false,
    /** File of a profile → the mark of the key it is closed with (or it isn't there at all): such ones aren't looked at again. The PC keeps the same. */
    val sealed: LinkedHashMap<String, String> = LinkedHashMap(),
) {
    fun toJson(without: Set<String> = emptySet()): String = JsonText.of(
        "Key" to JsonText.quote(key), "Files" to JsonText.of(files.filterKeys { it !in without }.map { it.key to JsonText.quote(it.value) }),
        "Blobs" to JsonText.of(blobs.map { it.key to BlobPlace.write(it.value) }), "Unfinished" to if (unfinished) "true" else null,
        "Sealed" to JsonText.of(sealed.filterKeys { it !in without }.map { it.key to JsonText.quote(it.value) }),
    )

    companion object {
        fun fromJson(text: String): Published {
            val f = JsonText.fields(text)
            return Published(
                JsonText.string(f["Key"]).orEmpty(),
                JsonText.fields(f["Files"] ?: "{}").mapValuesTo(LinkedHashMap()) { JsonText.string(it.value).orEmpty() },
                JsonText.fields(f["Blobs"] ?: "{}").mapValuesTo(LinkedHashMap()) { BlobPlace.read(it.value) },
                f["Unfinished"] == "true",
                JsonText.fields(f["Sealed"] ?: "{}").mapValuesTo(LinkedHashMap()) { JsonText.string(it.value).orEmpty() },
            )
        }
    }
}
