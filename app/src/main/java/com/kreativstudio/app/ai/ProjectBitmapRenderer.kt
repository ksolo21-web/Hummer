package com.kreativstudio.app.ai

import com.kreativstudio.app.model.KreativProject
import com.kreativstudio.app.ui.canvas.Artwork

object ProjectBitmapRenderer {
    fun render(project: KreativProject, maxEdge: Int = 1280) = Artwork.bitmap(project, maxEdge)
}
