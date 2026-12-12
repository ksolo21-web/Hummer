package com.kreativstudio.app.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import com.kreativstudio.app.model.CanvasElement
import com.kreativstudio.app.model.KreativProject
import com.kreativstudio.app.model.ToolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

class ProjectExporter(private val context: Context) {
    private val json = Json { encodeDefaults = true; prettyPrint = false }

    suspend fun exportProject(project: KreativProject, uri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "w")?.use {
            it.write(json.encodeToString(project).encodeToByteArray())
        } ?: error("Could not open the selected file.")
    }

    suspend fun importProject(uri: Uri): KreativProject = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read the selected project.")
        json.decodeFromString<KreativProject>(raw)
    }

    suspend fun exportPng(project: KreativProject, uri: Uri, maxSide: Int = 4096) = withContext(Dispatchers.IO) {
        val bitmap = com.kreativstudio.app.ui.canvas.Artwork.bitmap(project, maxSide)
        try {
            context.contentResolver.openOutputStream(uri, "w")?.use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "PNG export failed." }
            } ?: error("Could not open the selected export file.")
        } finally {
            bitmap.recycle()
        }
    }
}
