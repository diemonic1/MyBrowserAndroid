package com.lokal.browser.errors

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Versions that go with every report. Nothing else about the phone is sent: see [ErrorConsentText.WHAT]. */
data class ErrorSource(val appVersion: String, val osVersion: String, val apiLevel: Int, val webView: String?)

/** Builds BugSnag events (Error Reporting API, payload version 5). `app.type` tells the phone from the PC in one project. */
object ErrorEvent {
    private const val MAX_FRAMES = 100
    private const val OWN_CODE = "com.lokal.browser."

    /** The event and the key by which repeats are recognised: the type and the place. */
    class Built(val event: JSONObject, val key: String)

    fun of(error: Throwable, source: ErrorSource, time: Long, unhandled: Boolean, fatal: Boolean, kind: String?, names: List<String>): Built {
        val chain = JSONArray()
        var e: Throwable? = error
        while (e != null && chain.length() < 5) {
            val type = if (chain.length() == 0 && kind != null) kind else e.javaClass.name
            chain.put(exception(type, ErrorText.clean(e.message, names), frames(e.stackTrace)))
            e = e.cause?.takeIf { it !== e }
        }
        val first = chain.getJSONObject(0)
        val place = first.getJSONArray("stacktrace").optJSONObject(0)
        val key = first.getString("errorClass") + "|" + place?.let { it.getString("method") + ":" + it.getInt("lineNumber") }
        return Built(event(chain, source, time, unhandled, if (fatal) "error" else "warning"), key)
    }

    /** A death the app couldn't catch (native code, "not responding"), found at the next start. */
    fun ofExit(kind: String, description: String?, source: ErrorSource, time: Long, names: List<String>): Built {
        val text = ErrorText.clean(description, names)
        val e = event(JSONArray().put(exception(kind, text, JSONArray())), source, time, unhandled = true, severity = "error")
        return Built(e.put("groupingHash", "$kind $text"), "$kind|$text")
    }

    fun payload(event: JSONObject): JSONObject = JSONObject()
        .put("payloadVersion", "5")
        .put("notifier", JSONObject().put("name", "MyBrowser").put("version", "1.0").put("url", "https://www.bugsnag.com"))
        .put("events", JSONArray().put(event))

    fun isoTime(ms: Long): String = Instant.ofEpochMilli(ms).truncatedTo(ChronoUnit.SECONDS).toString()

    private fun exception(type: String, message: String, stack: JSONArray) =
        JSONObject().put("errorClass", type).put("message", message).put("type", "android").put("stacktrace", stack)

    private fun frames(stack: Array<StackTraceElement>) = JSONArray(stack.take(MAX_FRAMES).map {
        JSONObject().put("file", it.fileName ?: "?").put("lineNumber", it.lineNumber.coerceAtLeast(0))
            .put("method", it.className + "." + it.methodName).put("inProject", it.className.startsWith(OWN_CODE))
    })

    private fun event(chain: JSONArray, source: ErrorSource, time: Long, unhandled: Boolean, severity: String) = JSONObject()
        .put("exceptions", chain)
        .put("unhandled", unhandled)
        .put("severity", severity)
        .put("severityReason", JSONObject().put("type", if (unhandled) "unhandledException" else "handledException"))
        .put("app", JSONObject().put("type", "android").put("version", source.appVersion).put("releaseStage", "production"))
        .put(
            "device",
            JSONObject().put("osName", "Android").put("osVersion", source.osVersion).put("time", isoTime(time))
                .put("runtimeVersions", JSONObject().put("androidApiLevel", source.apiLevel.toString()).putOpt("webView", source.webView)),
        )
}
