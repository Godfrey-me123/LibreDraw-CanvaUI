package com.example.pdf

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedProjectEntry(
    val filePath: String,
    val title: String,
    val pageCount: Int,
    val lastEditedMs: Long,
    val fileSizeBytes: Long,
    val classificationLabel: String
) {
    val file: File get() = File(filePath)
}

class SavedProjectsManager(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("saved_projects_prefs", Context.MODE_PRIVATE)

    fun recordSavedProject(
        file: File,
        title: String,
        pageCount: Int,
        classificationLabel: String
    ) {
        val current = getSavedProjects().toMutableList()
        current.removeAll { it.filePath == file.absolutePath }
        current.add(
            0,
            SavedProjectEntry(
                filePath = file.absolutePath,
                title = title,
                pageCount = pageCount,
                lastEditedMs = System.currentTimeMillis(),
                fileSizeBytes = file.length(),
                classificationLabel = classificationLabel
            )
        )
        persist(current.take(25))
    }

    fun getSavedProjects(): List<SavedProjectEntry> {
        val indexed = mutableListOf<SavedProjectEntry>()
        val raw = prefs.getString(KEY_PROJECTS, "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val path = obj.getString("path")
                val f = File(path)
                if (f.exists()) {
                    indexed.add(
                        SavedProjectEntry(
                            filePath = path,
                            title = obj.optString("title", f.nameWithoutExtension),
                            pageCount = obj.optInt("pages", 1),
                            lastEditedMs = obj.optLong("time", f.lastModified()),
                            fileSizeBytes = f.length(),
                            classificationLabel = obj.optString("classification", "Editable PDF")
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Also include any PDF files present in saved_pdfs directory not yet in index
        val savedDir = File(context.filesDir, "saved_pdfs")
        if (savedDir.exists()) {
            val files = savedDir.listFiles { f -> f.isFile && f.extension.equals("pdf", ignoreCase = true) }
                ?: emptyArray()
            for (file in files) {
                if (indexed.none { it.filePath == file.absolutePath }) {
                    indexed.add(
                        SavedProjectEntry(
                            filePath = file.absolutePath,
                            title = file.nameWithoutExtension.replace("_", " "),
                            pageCount = 1,
                            lastEditedMs = file.lastModified(),
                            fileSizeBytes = file.length(),
                            classificationLabel = "Saved PDF"
                        )
                    )
                }
            }
        }

        return indexed.sortedByDescending { it.lastEditedMs }
    }

    fun deleteProject(entry: SavedProjectEntry) {
        try {
            if (entry.file.exists()) {
                entry.file.delete()
            }
        } catch (_: Exception) {
        }
        val remaining = getSavedProjects().filterNot { it.filePath == entry.filePath }
        persist(remaining)
    }

    private fun persist(list: List<SavedProjectEntry>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("path", item.filePath)
                    put("title", item.title)
                    put("pages", item.pageCount)
                    put("time", item.lastEditedMs)
                    put("size", item.fileSizeBytes)
                    put("classification", item.classificationLabel)
                }
            )
        }
        prefs.edit().putString(KEY_PROJECTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_PROJECTS = "saved_projects_json"
    }
}
