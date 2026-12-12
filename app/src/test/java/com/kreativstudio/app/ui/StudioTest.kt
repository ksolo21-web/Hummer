package com.kreativstudio.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kreativstudio.app.KreativApplication
import com.kreativstudio.app.model.*
import com.kreativstudio.app.ui.canvas.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1140dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var vm: KreativViewModel

    private fun setup(sample: Boolean = false) {
        val activity = rule.activity
        vm = KreativViewModel((activity.application as KreativApplication).container)
        kotlinx.coroutines.runBlocking {
            (activity.application as KreativApplication).container.settingsRepository.update {
                AppSettings()
            }
        }
        rule.runOnIdle {
            if (sample) vm.openSample(activity) else vm.createProject("Wildflower", 1100, 620)
        }
        rule.waitUntil(10000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            check(vm.message == null) { vm.message.orEmpty() }
            vm.currentProject != null
        }
        rule.setContent { KreativSketchbookStudioHost(vm, activity) }
        rule.waitForIdle()
    }

    private fun button(name: String) = rule.onNodeWithContentDescription(name).performClick()

    private fun item(name: String) = rule.onNodeWithText(name).performScrollTo().performClick()

    private fun close() = button("Close menu")

    @Test
    fun sampleAndPhotoTools() {
        setup(true)
        rule.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            rule
                .onAllNodesWithContentDescription("Preview Wildflower")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.waitForIdle()
        val decor = rule.activity.window.decorView
        rule.runOnIdle {
            val b = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(b))
            File("build/wildflower.png").outputStream().use {
                b.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        button("Layers")
        button("Unlock Wildflower")
        item("Wildflower")
        item("Image adjustments")
        item("Reset adjustments")
        item("Apply adjustments")
        button("Layers")
        item("Wildflower")
        item("Raise layer")
        rule.runOnIdle { assertEquals("Wildflower", vm.currentProject!!.layers.last().name) }
    }

    @Test
    fun textAndLayerChanges() {
        setup()
        button("Lettering")
        item("Tap canvas to add text")
        rule.onRoot().performTouchInput { click(center) }
        rule.onNodeWithText("Artwork text").performTextInput("Studio lettering")
        item("Bold")
        item("Place text")
        button("Lettering")
        item("Studio lettering")
        item("Italic")
        item("Update text")
        rule.runOnIdle {
            val t = vm.currentProject!!.elements.single()
            assertTrue(t.bold && t.italic)
            assertEquals("Studio lettering", t.text)
        }
        button("Add layer")
        button("Layers")
        item("Layer 2")
        item("Delete layer")
        item("Delete")
        rule.runOnIdle { assertEquals(1, vm.currentProject!!.layers.size) }
    }

    @Test
    fun mainAndSubmenus() {
        setup()
        val decor = rule.activity.window.decorView
        rule.runOnIdle {
            val b = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(b))
            File("build/moonstone.png").outputStream().use {
                b.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        button("Studio menu")
        item("Artwork and save")
        item("Export artwork")
        rule.onNodeWithText("PNG image").assertExists()
        button("Previous menu")
        rule.onNodeWithText("Save locally").assertExists()
        close()
        button("Brush library")
        rule.onNodeWithText("Soft Graphite", substring = true).performScrollTo().performClick()
        rule.runOnIdle { assertEquals(ToolType.PENCIL, vm.activeTool) }
        button("Color studio")
        rule.onNodeWithText("HEX color").performTextReplacement("#0C44A0")
        item("Pin to project")
        item("Use color")
        rule.runOnIdle { assertTrue(0xff0c44a0L in vm.currentProject!!.swatches) }
        button("Shapes")
        item("Star")
        rule.runOnIdle { assertEquals(ToolType.STAR, vm.activeTool) }
        button("Ruler and guides")
        item("Straight line")
        button("Lettering")
        item("Tap canvas to add text")
        button("Eraser")
        button("Region fill")
        item("Use region fill")
        rule.runOnIdle { assertEquals(ToolType.FILL, vm.activeTool) }
        button("Studio menu")
        item("Hide controls")
        button("Show controls")
        button("Layers")
        item("Sketch")
        item("Duplicate layer")
        rule.runOnIdle { assertEquals(2, vm.currentProject!!.layers.size) }
        button("Undo")
        rule.runOnIdle { assertEquals(1, vm.currentProject!!.layers.size) }
        button("Redo")
        rule.runOnIdle { assertEquals(2, vm.currentProject!!.layers.size) }
    }

    @Test
    @Config(qualifiers = "w380dp-h780dp-port-mdpi")
    fun narrowMenus() {
        setup()
        button("Studio menu")
        item("Workspace")
        for (name in surfaces.keys) {
            item(name)
            rule.waitUntil(5000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.settings.value.workspace == name
            }
        }
        item("Left-handed layout")
        rule.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.settings.value.leftHanded
        }
        close()
        button("Studio menu")
        item("Journal")
        rule.onNodeWithText("Sketch notes").performTextInput("first study")
        item("Add entry")
        rule.runOnIdle { assertEquals("first study", vm.currentProject!!.journal.single().text) }
        close()
        button("Studio menu")
        item("References")
        rule.onNodeWithText("Attach reference").assertExists()
    }

    @Test
    fun erasingRevealsOnlyLowerLayer() {
        val under = CanvasLayer(name = "Under")
        val over = CanvasLayer(name = "Over")
        val red =
            CanvasElement(
                layerId = under.id,
                tool = ToolType.PEN,
                points = listOf(StrokePoint(0f, 50f), StrokePoint(99f, 50f)),
                colorArgb = 0xffff0000,
                width = 12f,
            )
        val blue = red.copy(layerId = over.id, colorArgb = 0xff0000ff)
        val erase = blue.copy(tool = ToolType.ERASER, points = listOf(StrokePoint(50f, 50f)))
        val p =
            KreativProject(
                widthPx = 100,
                heightPx = 100,
                layers = listOf(under, over),
                elements = listOf(red, blue, erase),
            )
        val rendered = Artwork.bitmap(p, 100)
        assertEquals(Color.RED, rendered.getPixel(50, 50))
        assertEquals(Color.BLUE, rendered.getPixel(15, 50))
        val fill = region(p, StrokePoint(15f, 15f), Color.GREEN, 1f, 0)
        val filled = Artwork.bitmap(p.copy(elements = p.elements + fill), 100)
        assertEquals(Color.GREEN, filled.getPixel(15, 15))
        assertEquals(Color.WHITE, filled.getPixel(15, 85))
    }

    @Test
    fun brushesAndGuides() {
        setup()
        button("Brush settings")
        rule.onNodeWithText("New preset name").performTextInput("Night sky")
        item("Save brush preset")
        button("Brush library")
        rule.onNodeWithText("Night sky", substring = true).performScrollTo().performClick()
        button("Mirror symmetry")
        rule.waitUntil(3000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.settings.value.symmetryEnabled
        }
        button("Ruler and guides")
        item("Draw at 0°")
        rule.waitUntil(3000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.settings.value.rulerAngle == 0
        }
        rule.onRoot().performTouchInput {
            swipe(center, center + androidx.compose.ui.geometry.Offset(120f, 70f))
        }
        rule.runOnIdle {
            val marks = vm.currentProject!!.elements
            assertEquals(2, marks.size)
            assertTrue(marks.first().points.all { it.y == marks.first().points.first().y })
        }
        button("Ruler and guides")
        item("Release straightedge")
        button("Select / Move")
        rule.onNodeWithText("Select / Move").assertExists()
    }

    @Test
    fun projectAndPngRoundTrip() {
        setup()
        val app = rule.activity.application as KreativApplication
        val p = vm.currentProject!!
        val element =
            CanvasElement(
                layerId = p.activeLayerId,
                tool = ToolType.TEXT,
                points = listOf(StrokePoint(30f, 70f)),
                text = "Wildflower",
                width = 34f,
                colorArgb = 0xff123456L,
                font = "serif",
                italic = true,
                rotation = 7f,
                tracking = .2f,
            )
        val mark =
            element.copy(
                tool = ToolType.WATERCOLOR,
                points = listOf(StrokePoint(110f, 250f), StrokePoint(350f, 180f)),
            )
        val project = p.copy(swatches = listOf(0xffabcdef), elements = listOf(element, mark))
        val exporter = app.container.projectExporter
        val out = android.net.Uri.fromFile(File(app.cacheDir, "studio-test.png"))
        val raw = android.net.Uri.fromFile(File(app.cacheDir, "studio-test.kreativ.json"))
        kotlinx.coroutines.runBlocking {
            exporter.exportProject(project, raw)
            assertEquals(project, exporter.importProject(raw))
            exporter.exportPng(project, out)
        }
        val exported = android.graphics.BitmapFactory.decodeFile(out.path)
        val expected = com.kreativstudio.app.ai.ProjectBitmapRenderer.render(project, 1100)
        assertTrue(exported.sameAs(expected))
    }

    @Test
    fun smudgeDoesNotAddActivePigment() {
        val p = KreativProject(widthPx = 90, heightPx = 90)
        val pen =
            CanvasElement(
                layerId = p.activeLayerId,
                tool = ToolType.PEN,
                points = listOf(StrokePoint(30f, 45f)),
                colorArgb = 0xffff0000L,
                width = 28f,
            )
        val source = p.copy(elements = listOf(pen))
        val drag =
            pen.copy(
                tool = ToolType.SMUDGE,
                points = listOf(StrokePoint(30f, 45f), StrokePoint(55f, 45f)),
                colorArgb = 0xff00ff00L,
            )
        val smear = draggedPaint(source, listOf(drag))
        val result = Artwork.bitmap(source.copy(elements = listOf(pen, smear)), 90)
        val pixel = result.getPixel(46, 45)
        assertTrue(Color.red(pixel) > Color.green(pixel))
        assertEquals(Color.blue(pixel), Color.green(pixel))
    }
}
