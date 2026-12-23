package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** `optString` turns a JSON null into the word "null" on Android; here it is no value. */
fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else optString(key)

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }
