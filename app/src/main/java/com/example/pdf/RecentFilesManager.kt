package com.example.pdf

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RecentPdfEntry(
    val uriString: String,
    val displayName: String,
    val lastOpenedMs: Long,
    val pageCount: Int
)

class RecentFilesManager(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("recent_pdfs_prefs", Context.MODE_PRIVATE)

    fun getRecentFiles(): List<RecentPdfEntry> {
        val raw = prefs.getString(KEY_RECENTS, "[]") ?: "[]"
        val list = mutableListOf<RecentPdfEntry>()
        try {
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    RecentPdfEntry(
                        uriString = obj.getString("uri"),
                        displayName = obj.getString("name"),
                        lastOpenedMs = obj.getLong("time"),
                        pageCount = obj.optInt("pages", 1)
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun addRecentFile(uri: Uri, displayName: String, pageCount: Int) {
        val current = getRecentFiles().toMutableList()
        // Remove existing if duplicate
        current.removeAll { it.uriString == uri.toString() }
        // Prepend new
        current.add(0, RecentPdfEntry(uri.toString(), displayName, System.currentTimeMillis(), pageCount))
        // Keep max 15
        val trimmed = current.take(15)

        val jsonArray = JSONArray()
        for (item in trimmed) {
            val obj = JSONObject().apply {
                put("uri", item.uriString)
                put("name", item.displayName)
                put("time", item.lastOpenedMs)
                put("pages", item.pageCount)
            }
            jsonArray.put(obj)
        }
        prefs.edit().putString(KEY_RECENTS, jsonArray.toString()).apply()
    }

    fun clearRecents() {
        prefs.edit().remove(KEY_RECENTS).apply()
    }

    companion object {
        private const val KEY_RECENTS = "recent_pdf_list_json"
    }
}
