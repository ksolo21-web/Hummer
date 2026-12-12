package com.kreativstudio.app.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.kreativstudio.app.model.*
import com.kreativstudio.app.ui.canvas.Artwork
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val brushes =
    listOf(
        ToolType.WATERCOLOR,
        ToolType.PENCIL,
        ToolType.PEN,
        ToolType.CHARCOAL,
        ToolType.MARKER,
        ToolType.SMUDGE,
    )
internal val shapes =
    listOf(
        ToolType.LINE,
        ToolType.RECTANGLE,
        ToolType.ELLIPSE,
        ToolType.TRIANGLE,
        ToolType.POLYGON,
        ToolType.STAR,
        ToolType.ARC,
        ToolType.ARROW,
    )

internal fun ToolType.label() =
    when (this) {
        ToolType.WATERCOLOR -> "Round Wash"
        ToolType.SELECT -> "Select / Move"
        ToolType.FILL -> "Region fill"
        else -> name.lowercase().replaceFirstChar(Char::uppercase)
    }

@Composable
internal fun StudioDialog(
    panel: StudioPanel,
    nested: Boolean,
    back: () -> Unit,
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier.safeDrawingPadding()
                .imePadding()
                .padding(12.dp)
                .widthIn(max = 410.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            shadowElevation = 14.dp,
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (nested)
                        Action("Previous menu", Icons.AutoMirrored.Outlined.ArrowBack, click = back)
                    Text(
                        panel.heading,
                        Modifier.weight(1f).padding(start = 6.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Action("Close menu", Icons.Outlined.Close, click = close)
                }
                HorizontalDivider()
                key(panel) {
                    Column(
                        Modifier.weight(1f, false)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun Entry(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    TextButton(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        if (icon != null) {
            Icon(icon, null)
            Spacer(Modifier.width(12.dp))
        }
        Text(label, Modifier.weight(1f))
        Icon(Icons.Outlined.ChevronRight, null)
    }
}

@Composable
private fun Toggle(name: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { change(!on) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f))
        Switch(on, null)
    }
}

@Composable
private fun Adjust(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String = "",
    update: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text((if (unit == "%") value * 100 else value).roundToInt().toString() + unit)
    }
    Slider(
        value.coerceIn(range),
        update,
        Modifier.semantics { contentDescription = label },
        valueRange = range,
    )
}

@Composable
private fun Submit(label: String, enabled: Boolean = true, action: () -> Unit) {
    Button(
        onClick = action,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(label)
    }
}

@Composable
internal fun PanelContents(
    panel: StudioPanel,
    vm: KreativViewModel,
    p: KreativProject,
    settings: AppSettings,
    controller: AdaptiveCanvasController,
    open: (StudioPanel) -> Unit,
    back: () -> Unit,
    close: () -> Unit,
    home: () -> Unit,
    onFocus: () -> Unit,
    onPhoto: () -> Unit,
    onReference: () -> Unit,
    onPng: () -> Unit,
    onProject: () -> Unit,
    at: StrokePoint,
    editingId: String?,
    edit: (String) -> Unit,
) {
    val layer = p.layers.firstOrNull { it.id == p.activeLayerId } ?: p.layers.first()
    val writable = !layer.isLocked && layer.isVisible
    fun tool(t: ToolType) {
        vm.activeTool = t
        close()
    }
    when (panel) {
        StudioPanel.Main -> {
            Text(p.title, style = MaterialTheme.typography.titleMedium)
            Text(
                "${p.widthPx} × ${p.heightPx} px  ·  ${vm.localState}",
                style = MaterialTheme.typography.bodySmall,
            )
            Entry("Artwork and save", Icons.Outlined.Save) { open(StudioPanel.File) }
            Entry("Export artwork", Icons.Outlined.Download) { open(StudioPanel.Export) }
            Entry("Place photo", Icons.Outlined.AddPhotoAlternate, !vm.isBusy, onPhoto)
            Entry("Layers", Icons.Outlined.Layers) { open(StudioPanel.Layers) }
            Entry("Brush library", Icons.Outlined.Brush) { open(StudioPanel.Brushes) }
            Entry("Color studio", Icons.Outlined.Palette) { open(StudioPanel.Color) }
            Entry("Drawing guides", Icons.Outlined.Straighten) { open(StudioPanel.Guides) }
            Entry("Lettering", Icons.Outlined.Title) { open(StudioPanel.Text) }
            Entry("Workspace", Icons.Outlined.Tune) { open(StudioPanel.Workspace) }
            Entry("Hide controls", Icons.Outlined.VisibilityOff, click = onFocus)
            Entry("References", Icons.Outlined.PhotoLibrary) { open(StudioPanel.References) }
            Entry("Journal", Icons.Outlined.Book) { open(StudioPanel.Journal) }
            Entry("Back to Atelier", Icons.Outlined.Home, click = home)
        }
        StudioPanel.File -> {
            var title by rememberSaveable { mutableStateOf(p.title) }
            OutlinedTextField(
                title,
                { title = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Artwork title") },
            )
            Submit("Save locally", title.isNotBlank()) {
                vm.renameProject(title.trim())
                vm.saveNow()
                close()
            }
            Text(vm.localState)
            Text(
                when {
                    !vm.cloudAccessAvailable -> "Cloud unavailable. Use a local project copy."
                    p.syncState == SyncState.SYNCED -> "Snapshot synced"
                    else -> "Local changes pending sync"
                }
            )
            Entry(
                "Sync snapshot",
                Icons.Outlined.CloudSync,
                vm.cloudAccessAvailable && !vm.isBusy && title == p.title,
            ) {
                vm.syncCurrentProject()
                close()
            }
            Entry("Export artwork", Icons.Outlined.Download, title == p.title) {
                open(StudioPanel.Export)
            }
        }
        StudioPanel.Export -> {
            Text(
                "A project keeps editable elements. PNG combines visible layers into one image, up to 4096 px on the longest side."
            )
            Entry("KREATIV project", Icons.Outlined.Save, !vm.isBusy, onProject)
            Entry("PNG image", Icons.Outlined.Image, !vm.isBusy, onPng)
        }
        StudioPanel.Brushes -> {
            Entry("Brush response", Icons.Outlined.Tune) { open(StudioPanel.Brush) }
            brushes.forEach { brush ->
                Entry(
                    brush.label(),
                    if (vm.activeTool == brush) Icons.Outlined.Check else Icons.Outlined.Brush,
                ) {
                    tool(brush)
                }
            }
            HorizontalDivider()
            Text("Project presets", style = MaterialTheme.typography.titleMedium)
            p.brushPresets.forEach { preset ->
                Entry("${preset.name}   ·   ${preset.width.roundToInt()} px") {
                    vm.applyBrush(preset)
                    close()
                }
            }
        }
        StudioPanel.Brush -> {
            if (vm.activeTool == ToolType.SELECT) Text("Select a brush to adjust its stroke.")
            else {
                if (vm.activeTool != ToolType.FILL)
                    Adjust("Size", vm.brushWidth, 1f..500f, " px") { vm.brushWidth = it }
                Adjust("Opacity", vm.brushOpacity, .01f..1f, "%") { vm.brushOpacity = it }
                if (vm.activeTool in brushes) {
                    Adjust("Stabilization", vm.stabilization, 0f..0.95f, "%") {
                        vm.stabilization = it
                    }
                    var name by rememberSaveable { mutableStateOf("") }
                    OutlinedTextField(
                        name,
                        { name = it },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("New preset name") },
                    )
                    Entry("Save brush preset", Icons.Outlined.Add, name.isNotBlank()) {
                        vm.saveBrushPreset(name.trim())
                        close()
                    }
                }
            }
            Submit("Done", action = close)
        }
        StudioPanel.Color -> ColorEditor(vm, p, close)
        StudioPanel.Shapes ->
            shapes.forEach { t ->
                Entry(t.label(), if (vm.activeTool == t) Icons.Outlined.Check else null) { tool(t) }
            }
        StudioPanel.Guides -> {
            var angle by rememberSaveable {
                mutableFloatStateOf(settings.rulerAngle?.toFloat() ?: 0f)
            }
            Adjust("Straightedge", angle, 0f..180f, "°") { angle = it }
            Submit("Draw at ${angle.roundToInt()}°") {
                vm.updateSettings { it.copy(rulerAngle = angle.roundToInt()) }
                if (vm.activeTool !in brushes) vm.activeTool = ToolType.PEN
                close()
            }
            if (settings.rulerAngle != null)
                Entry("Release straightedge") {
                    vm.updateSettings { it.copy(rulerAngle = null) }
                    close()
                }
            Entry("Straight line", Icons.Outlined.HorizontalRule) { tool(ToolType.LINE) }
            Entry("Ellipse", Icons.Outlined.Circle) { tool(ToolType.ELLIPSE) }
            Entry("More shapes", Icons.Outlined.Category) { open(StudioPanel.Shapes) }
            Toggle("Snap lines every 15°", settings.shapeSnapEnabled) { on ->
                vm.updateSettings { it.copy(shapeSnapEnabled = on) }
            }
            Toggle("Mirror symmetry", settings.symmetryEnabled) { on ->
                vm.updateSettings { it.copy(symmetryEnabled = on) }
            }
            Toggle("Perspective grid", settings.perspectiveGridEnabled) { on ->
                vm.updateSettings { it.copy(perspectiveGridEnabled = on) }
            }
            Entry("Fit canvas", Icons.Outlined.FitScreen) {
                controller.fit()
                close()
            }
            Entry("Rotate view 15°", Icons.Outlined.RotateRight) {
                controller.rotate()
                close()
            }
        }
        StudioPanel.Workspace -> {
            Text("Studio colors", style = MaterialTheme.typography.titleMedium)
            surfaces.forEach { (name, scheme) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable {
                        vm.updateSettings { it.copy(workspace = name) }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(32.dp)
                            .background(scheme.surface, CircleShape)
                            .border(6.dp, scheme.primary, CircleShape)
                    )
                    Text(name, Modifier.padding(start = 14.dp).weight(1f))
                    if (settings.workspace == name) Icon(Icons.Outlined.Check, "Selected")
                }
            }
            Toggle("Left-handed layout", settings.leftHanded) { on ->
                vm.updateSettings { it.copy(leftHanded = on) }
            }
            Toggle("Neutral gray surround", settings.neutralSurround) { on ->
                vm.updateSettings { it.copy(neutralSurround = on) }
            }
            Toggle("Palm rejection", settings.palmRejectionEnabled) { on ->
                vm.updateSettings { it.copy(palmRejectionEnabled = on) }
            }
            Entry("Reset workspace", Icons.Outlined.Refresh) {
                vm.updateSettings {
                    it.copy(
                        workspace = "Moonstone",
                        neutralSurround = false,
                        rulerAngle = null,
                        leftHanded = false,
                        palmRejectionEnabled = true,
                    )
                }
                controller.fit()
                close()
            }
        }
        StudioPanel.Fill -> {
            Text(
                "Tap inside a closed area. Boundaries come from visible layers. The fill goes onto the active layer."
            )
            Adjust("Tolerance", vm.fillTolerance, 0f..120f) { vm.fillTolerance = it }
            Submit("Use region fill", writable && p.widthPx.toLong() * p.heightPx <= 8388608L) {
                tool(ToolType.FILL)
            }
            if (!writable) Text("Choose a visible, unlocked layer.")
            if (p.widthPx.toLong() * p.heightPx > 8388608L)
                Text("Fill supports up to 8 megapixels.")
            Entry("Set paper to current color") {
                vm.fillBackground(vm.activeColorArgb)
                close()
            }
            Entry("Transparent paper") {
                vm.fillBackground(0)
                close()
            }
        }
        StudioPanel.Layers -> {
            Entry("New layer", Icons.Outlined.Add) { vm.addLayer() }
            p.layers.asReversed().forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Action(
                        if (l.isVisible) "Hide ${l.name}" else "Show ${l.name}",
                        if (l.isVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    ) {
                        vm.toggleLayerVisibility(l.id)
                    }
                    Action(
                        if (l.isLocked) "Unlock ${l.name}" else "Lock ${l.name}",
                        if (l.isLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    ) {
                        vm.toggleLayerLock(l.id)
                    }
                    Box(Modifier.weight(1f)) {
                        Entry(l.name, if (l.id == p.activeLayerId) Icons.Outlined.Check else null) {
                            vm.selectLayer(l.id)
                            open(StudioPanel.Layer)
                        }
                    }
                }
            }
        }
        StudioPanel.Layer -> {
            val index = p.layers.indexOf(layer)
            var name by rememberSaveable(layer.id) { mutableStateOf(layer.name) }
            var alpha by rememberSaveable(layer.id) { mutableFloatStateOf(layer.opacity) }
            OutlinedTextField(
                name,
                { name = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Layer name") },
            )
            Adjust("Layer opacity", alpha, 0f..1f, "%") { alpha = it }
            Submit("Apply layer settings", name.isNotBlank()) {
                vm.updateLayer(layer.copy(name = name.trim(), opacity = alpha))
                close()
            }
            Toggle("Visible", layer.isVisible) { vm.toggleLayerVisibility(layer.id) }
            Toggle("Locked", layer.isLocked) { vm.toggleLayerLock(layer.id) }
            Entry("Raise layer", Icons.Outlined.ArrowUpward, index < p.layers.lastIndex) {
                vm.reorderLayer(1)
                close()
            }
            Entry("Lower layer", Icons.Outlined.ArrowDownward, index > 0) {
                vm.reorderLayer(-1)
                close()
            }
            Entry("Duplicate layer", Icons.Outlined.ContentCopy) {
                vm.duplicateLayer()
                close()
            }
            if (p.elements.any { it.layerId == layer.id && it.raster != null })
                Entry("Image adjustments", Icons.Outlined.Tune, writable) {
                    open(StudioPanel.Photo)
                }
            Entry("Delete layer", Icons.Outlined.Delete, p.layers.size > 1 && !layer.isLocked) {
                open(StudioPanel.Delete)
            }
        }
        StudioPanel.Delete -> {
            Text("Remove “${layer.name}” and its contents?")
            Submit("Delete", !layer.isLocked && p.layers.size > 1) {
                vm.deleteLayer(layer.id)
                close()
            }
            Entry("Cancel", click = back)
        }
        StudioPanel.Photo -> {
            val image =
                p.elements.lastOrNull { it.layerId == layer.id && it.raster != null } ?: return
            ImageAdjustments(p, image) {
                vm.transformElement(it)
                close()
            }
        }
        StudioPanel.Text -> {
            Submit("Tap canvas to add text", writable) { tool(ToolType.TEXT) }
            if (!writable) Text("Choose a visible, unlocked layer to add lettering.")
            p.elements
                .filter { it.tool == ToolType.TEXT }
                .forEach { mark ->
                    Entry(
                        mark.text.orEmpty().take(50),
                        Icons.Outlined.Edit,
                        p.layers.any { it.id == mark.layerId && it.isVisible && !it.isLocked },
                    ) {
                        edit(mark.id)
                    }
                }
        }
        StudioPanel.TypeEdit -> {
            val existing = p.elements.firstOrNull { it.id == editingId }
            val base =
                existing
                    ?: CanvasElement(
                        layerId = layer.id,
                        tool = ToolType.TEXT,
                        points = listOf(at),
                        colorArgb = vm.activeColorArgb,
                        width = vm.brushWidth.coerceAtLeast(14f),
                        opacity = vm.brushOpacity,
                    )
            Lettering(base, vm.activeColorArgb) {
                if (existing == null) vm.addElements(listOf(it)) else vm.transformElement(it)
                close()
            }
        }
        StudioPanel.Journal -> {
            var note by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(
                note,
                { note = it },
                Modifier.fillMaxWidth(),
                label = { Text("Sketch notes") },
            )
            Submit("Add entry", note.isNotBlank()) {
                vm.addJournalEntry(note)
                note = ""
            }
            p.journal.asReversed().forEach {
                Text(it.text)
                HorizontalDivider()
            }
        }
        StudioPanel.References -> {
            Entry("Attach reference", Icons.Outlined.AttachFile, click = onReference)
            val context = LocalContext.current
            p.attachments.forEach { ref ->
                Entry(ref.displayName) {
                    runCatching {
                            val uri = ref.uri.toUri()
                            val resolver = context.contentResolver
                            require(
                                uri.scheme == "content" &&
                                    (uri.authority == "${context.packageName}.files" ||
                                        resolver.persistedUriPermissions.any {
                                            it.uri == uri && it.isReadPermission
                                        })
                            )
                            val mime = resolver.getType(uri).orEmpty()
                            require(
                                mime == "application/pdf" ||
                                    mime.substringBefore('/') in setOf("image", "video", "audio")
                            )
                            val intent =
                                Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(uri, mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(intent, "Open reference"))
                        }
                        .onFailure {
                            vm.showMessage(
                                "Cannot open reference. Reattach the file or install a compatible viewer."
                            )
                        }
                    close()
                }
                Entry("Detach ${ref.displayName}", Icons.Outlined.LinkOff) {
                    vm.removeAttachment(ref.id)
                }
            }
        }
    }
}

@Composable
private fun Lettering(base: CanvasElement, color: Long, apply: (CanvasElement) -> Unit) {
    var words by rememberSaveable { mutableStateOf(base.text.orEmpty()) }
    var font by rememberSaveable { mutableStateOf(base.font) }
    var bold by rememberSaveable { mutableStateOf(base.bold) }
    var italic by rememberSaveable { mutableStateOf(base.italic) }
    var size by rememberSaveable { mutableFloatStateOf(base.width) }
    var tracking by rememberSaveable { mutableFloatStateOf(base.tracking) }
    var leading by rememberSaveable { mutableFloatStateOf(base.leading) }
    var rotation by rememberSaveable { mutableFloatStateOf(base.rotation) }
    var ink by rememberSaveable { mutableStateOf(base.colorArgb) }
    OutlinedTextField(
        words,
        { words = it },
        Modifier.fillMaxWidth(),
        label = { Text("Artwork text") },
        minLines = 2,
        maxLines = 5,
    )
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf("sans-serif", "serif", "monospace", "cursive", "sans-serif-condensed").forEach {
            family ->
            FilterChip(
                font == family,
                { font = family },
                { Text(family) },
                Modifier.padding(end = 5.dp),
            )
        }
    }
    Toggle("Bold", bold) { bold = it }
    Toggle("Italic", italic) { italic = it }
    if (base.colorArgb != color)
        Toggle("Use active color", ink == color) { ink = if (it) color else base.colorArgb }
    Adjust("Text size", size, 8f..600f, " px") { size = it }
    Adjust("Letter spacing", tracking, -.1f..1f, "%") { tracking = it }
    Adjust("Line height", leading, .6f..3f, "%") { leading = it }
    Adjust("Rotation", rotation, -180f..180f, "°") { rotation = it }
    Submit(if (base.text == null) "Place text" else "Update text", words.isNotBlank()) {
        apply(
            base.copy(
                text = words,
                font = font,
                width = size,
                bold = bold,
                italic = italic,
                rotation = rotation,
                tracking = tracking,
                leading = leading,
                colorArgb = ink,
            )
        )
    }
}

@Composable
private fun ImageAdjustments(
    p: KreativProject,
    base: CanvasElement,
    apply: (CanvasElement) -> Unit,
) {
    var brightness by rememberSaveable { mutableFloatStateOf(base.brightness) }
    var contrast by rememberSaveable { mutableFloatStateOf(base.contrast) }
    var saturation by rememberSaveable { mutableFloatStateOf(base.saturation) }
    var scale by rememberSaveable { mutableFloatStateOf(base.scale) }
    var rotation by rememberSaveable { mutableFloatStateOf(base.rotation) }
    val edited =
        base.copy(
            brightness = brightness,
            contrast = contrast,
            saturation = saturation,
            scale = scale,
            rotation = rotation,
        )
    val thumb by
        produceState<ImageBitmap?>(null, edited) {
            value =
                withContext(Dispatchers.Default) {
                    Artwork.bitmap(
                            p.copy(
                                elements = p.elements.map { if (it.id == base.id) edited else it }
                            ),
                            420,
                        )
                        .asImageBitmap()
                }
        }
    thumb?.let { Image(it, "Adjustment preview", Modifier.height(145.dp).fillMaxWidth()) }
    Adjust("Brightness", brightness, -160f..160f) { brightness = it }
    Adjust("Contrast", contrast, 0f..3f, "%") { contrast = it }
    Adjust("Saturation", saturation, 0f..3f, "%") { saturation = it }
    Adjust("Scale", scale, .05f..4f, "%") { scale = it }
    Adjust("Rotation", rotation, -180f..180f, "°") { rotation = it }
    Submit("Apply adjustments") { apply(edited) }
    Entry("Reset adjustments") {
        contrast = 1f
        saturation = 1f
        scale = 1f
        rotation = 0f
        brightness = 0f
    }
}

@Composable
private fun ColorEditor(vm: KreativViewModel, p: KreativProject, close: () -> Unit) {
    val hsv = remember {
        FloatArray(3).also { AndroidColor.colorToHSV(vm.activeColorArgb.toInt(), it) }
    }
    var h by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var s by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var v by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    fun hex(n: Long) = "#%06X".format(n and 0xffffffL)
    var code by rememberSaveable { mutableStateOf(hex(vm.activeColorArgb)) }
    fun read(color: Long) {
        AndroidColor.colorToHSV(color.toInt(), hsv)
        h = hsv[0]
        s = hsv[1]
        v = hsv[2]
        code = hex(color)
    }
    fun color() = AndroidColor.HSVToColor(floatArrayOf(h, s, v)).toLong() and 0xffffffffL
    val valid = code.removePrefix("#").matches(Regex("[0-9a-fA-F]{6}"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(60.dp)
                .background(Color(color()), CircleShape)
                .border(1.dp, Color.Gray, CircleShape)
        )
        OutlinedTextField(
            code,
            {
                code = it.take(7)
                val digits = code.removePrefix("#")
                if (digits.matches(Regex("[0-9a-fA-F]{6}"))) read(digits.toLong(16) or 0xff000000L)
            },
            Modifier.padding(start = 14.dp).weight(1f),
            singleLine = true,
            isError = !valid,
            label = { Text("HEX color") },
        )
    }
    Box(
        Modifier.fillMaxWidth()
            .height(12.dp)
            .background(
                Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f, 1f, 1f) }),
                CircleShape,
            )
    )
    Adjust("Hue", h, 0f..359f, "°") {
        h = it
        code = hex(color())
    }
    Adjust("Saturation", s, 0f..1f, "%") {
        s = it
        code = hex(color())
    }
    Adjust("Value", v, 0f..1f, "%") {
        v = it
        code = hex(color())
    }
    Text("Swatches", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        (p.swatches.asReversed() +
                listOf(
                    0xff17121fL,
                    0xffffffffL,
                    0xff065954L,
                    0xff792bd4L,
                    0xffb86cffL,
                    0xffd7a25fL,
                    0xffb44f64L,
                    0xff4b75b8L,
                    0xff3f8b72L,
                    0xffdb7f45L,
                ))
            .distinct()
            .forEach { swatch ->
                Box(
                    Modifier.size(48.dp)
                        .clickable { read(swatch) }
                        .semantics { contentDescription = hex(swatch) }
                        .padding(6.dp)
                        .background(Color(swatch), CircleShape)
                        .border(1.dp, Color.Gray, CircleShape)
                )
            }
    }
    Entry(if (color() in p.swatches) "Unpin swatch" else "Pin to project", enabled = valid) {
        vm.swatch(color())
    }
    Submit("Use color", valid) {
        vm.activeColorArgb = color()
        close()
    }
}
