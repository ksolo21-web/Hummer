package com.kreativstudio.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kreativstudio.app.model.*
import com.kreativstudio.app.ui.canvas.Artwork
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class StudioPanel(val heading: String) {
    Main("KREATIV Studio"),
    File("Artwork"),
    Brushes("Brush library"),
    Brush("Brush response"),
    Color("Color studio"),
    Layers("Layers"),
    Layer("Layer options"),
    Shapes("Shapes"),
    Guides("Drawing guides"),
    Workspace("Workspace"),
    Export("Export artwork"),
    Text("Lettering"),
    TypeEdit("Edit text"),
    Fill("Region fill"),
    Journal("Journal"),
    Delete("Delete layer?"),
    Photo("Photo adjustments"),
    References("References"),
}

internal val surfaces =
    mapOf(
        "Moonstone" to
            lightColorScheme(
                primary = Color(0xFF792BD4),
                primaryContainer = Color(0xFFEBD8FF),
                onPrimaryContainer = Color(0xFF7226BE),
                surface = Color(0xFFFEFDFF),
                onSurface = Color(0xFF28242D),
                surfaceContainerLow = Color(0xFFF9F5FC),
                background = Color(0xFFF5EEE5),
                secondaryContainer = Color(0xFFF0E6FB),
            ),
        "Linen" to
            lightColorScheme(
                primary = Color(0xFF28563E),
                primaryContainer = Color(0xFFD9EBD6),
                onPrimaryContainer = Color(0xFF163B28),
                surface = Color(0xFFFFFCF2),
                onSurface = Color(0xFF213629),
                background = Color(0xFFE5D8C5),
            ),
        "Walnut" to
            darkColorScheme(
                primary = Color(0xFFFFC57E),
                primaryContainer = Color(0xFF6E3B1A),
                onPrimaryContainer = Color(0xFFFFDBAC),
                surface = Color(0xFF302218),
                onSurface = Color(0xFFFFF2DA),
                background = Color(0xFF473122),
            ),
        "Graphite" to
            darkColorScheme(
                primary = Color(0xFFFFA454),
                primaryContainer = Color(0xFF603516),
                onPrimaryContainer = Color(0xFFFFBD88),
                surface = Color(0xFF28282B),
                onSurface = Color(0xFFFAFAFA),
                background = Color(0xFF19191B),
            ),
        "Royal Owl" to
            darkColorScheme(
                primary = Color(0xFFD3A0FF),
                primaryContainer = Color(0xFF532A7D),
                onPrimaryContainer = Color.White,
                surface = Color(0xFF21182E),
                onSurface = Color(0xFFF9F1FF),
                background = Color(0xFF130E1B),
            ),
    )

@Composable
fun KreativSketchbookStudioHost(viewModel: KreativViewModel, activity: Activity) {
    val settings by viewModel.settings.collectAsState()
    val project = viewModel.currentProject ?: return
    val colors = surfaces[settings.workspace] ?: surfaces.getValue("Moonstone")
    MaterialTheme(colorScheme = colors) { key(project.id) { Studio(viewModel, project, settings) } }
}

@Composable
private fun Studio(vm: KreativViewModel, p: KreativProject, settings: AppSettings) {
    val context = LocalContext.current
    val controller = rememberAdaptiveCanvasController()
    var path by rememberSaveable { mutableStateOf("") }
    val panel = path.substringAfterLast('/').takeIf { it.isNotEmpty() }?.let(StudioPanel::valueOf)
    var focus by rememberSaveable { mutableStateOf(false) }
    var atX by rememberSaveable { mutableFloatStateOf(0f) }
    var atY by rememberSaveable { mutableFloatStateOf(0f) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val closed = { path = "" }
    val open: (StudioPanel) -> Unit = { path = if (path.isBlank()) it.name else "$path/${it.name}" }
    val back = { path = path.substringBeforeLast('/', "") }
    val home = {
        vm.saveNow()
        vm.navigate(StudioScreen.HOME)
    }
    val photo =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.placePhoto(context, uri)
        }
    val refs =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            vm.addAttachments(context, uris, AttachmentKind.REFERENCE)
        }
    val saveProject =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) {
            it?.let(vm::exportProject)
        }
    val savePng =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
            it?.let(vm::exportPng)
        }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            vm.dismissMessage()
            snackbar.showSnackbar(it)
        }
    }
    BackHandler { if (focus) focus = false else home() }
    val surround =
        if (settings.neutralSurround) Color(0xFF858585) else MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(surround)) {
        AdaptiveCanvasArea(
            vm,
            p,
            controller,
            Modifier.fillMaxSize(),
            onTextPlacement = {
                atX = it.x
                atY = it.y
                editingId = null
                open(StudioPanel.TypeEdit)
            },
            surround = surround.toArgb(),
        )
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            val wide =
                maxWidth >= 780.dp && maxHeight >= 370.dp && LocalDensity.current.fontScale <= 1.25f
            val short = maxHeight < 360.dp
            val showTitle = maxWidth.value > 315 && LocalDensity.current.fontScale < 1.3f
            val cellWidth = if (maxWidth >= 1010.dp) 66 else 48
            if (focus) {
                Island(Modifier.align(Alignment.TopStart)) {
                    Action("Show controls", Icons.Outlined.Visibility) { focus = false }
                }
            } else {
                val tools: @Composable () -> Unit = { Tools(vm, settings, open) }
                if (wide) {
                    Island(Modifier.align(Alignment.TopStart)) {
                        Brand(true) { open(StudioPanel.Main) }
                    }
                    Island(Modifier.align(Alignment.TopCenter)) {
                        Tools(vm, settings, open, cellWidth)
                    }
                    Island(Modifier.align(Alignment.TopEnd)) { History(vm) }
                } else if (!short && maxWidth < 540.dp && maxHeight > 465.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Island { Brand(showTitle) { open(StudioPanel.Main) } }
                        Island { History(vm) }
                    }
                    Island(Modifier.align(Alignment.TopCenter).padding(top = 57.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) { tools() }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Island { Brand(false) { open(StudioPanel.Main) } }
                        Island(Modifier.weight(1f, false).padding(horizontal = 5.dp)) {
                            Row(Modifier.horizontalScroll(rememberScrollState())) { tools() }
                        }
                        Island { History(vm) }
                    }
                }
                if (!short) {
                    val left =
                        if (settings.leftHanded) Alignment.CenterEnd else Alignment.CenterStart
                    val right =
                        if (settings.leftHanded) Alignment.CenterStart else Alignment.CenterEnd
                    Column(
                        Modifier.align(left),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Island {
                            Box(
                                Modifier.size(if (wide) 72.dp else 54.dp)
                                    .clickable { open(StudioPanel.Brush) }
                                    .semantics { contentDescription = "Brush settings" },
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    progress = { (vm.brushWidth / 180f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxSize().padding(4.dp),
                                    strokeWidth = 3.dp,
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Nib()
                                    if (wide)
                                        Text("${vm.brushWidth.roundToInt()} px", fontSize = 12.sp)
                                }
                            }
                        }
                        Island { ColorPuck(vm, wide) { open(StudioPanel.Color) } }
                    }
                    Island(
                        Modifier.align(right)
                            .heightIn(
                                max =
                                    maxHeight -
                                        if (maxWidth < 540.dp && maxHeight > 465.dp) 240.dp
                                        else 148.dp
                            ),
                        RoundedCornerShape(24.dp),
                    ) {
                        LayerRail(p, vm, { open(StudioPanel.Layers) }) { open(StudioPanel.Layer) }
                    }
                }
                Island(Modifier.align(Alignment.BottomCenter).widthIn(max = 530.dp)) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (short) {
                            ColorPuck(vm, false) { open(StudioPanel.Color) }
                            Action("Layers", Icons.Outlined.Layers) { open(StudioPanel.Layers) }
                        }
                        if (wide) Wash(Color(vm.activeColorArgb))
                        TextButton(
                            onClick = {
                                open(
                                    if (vm.activeTool == ToolType.FILL) StudioPanel.Fill
                                    else StudioPanel.Brushes
                                )
                            }
                        ) {
                            Text(vm.activeTool.label(), color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (vm.activeTool == ToolType.SELECT) {
                            Text(
                                vm.inputStatus,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(end = 14.dp),
                            )
                        } else {
                            if (vm.activeTool != ToolType.FILL) {
                                if (wide)
                                    MiniSlider("Size", vm.brushWidth, 1f..500f) {
                                        vm.brushWidth = it
                                    }
                                TextButton(onClick = { open(StudioPanel.Brush) }) {
                                    Text("${vm.brushWidth.roundToInt()} px")
                                }
                            }
                            if (wide)
                                MiniSlider("Opacity", vm.brushOpacity, .01f..1f) {
                                    vm.brushOpacity = it
                                }
                            TextButton(onClick = { open(StudioPanel.Brush) }) {
                                Text("${(vm.brushOpacity*100).roundToInt()}%")
                            }
                        }
                    }
                }
            }
            if (vm.isBusy)
                LinearProgressIndicator(Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 66.dp))
        }
    }
    if (panel != null) {
        val filename = p.title.replace(Regex("[^A-Za-z0-9._-]+"), "_").ifBlank { "KREATIV" }
        StudioDialog(panel, '/' in path, back, closed) {
            PanelContents(
                panel,
                vm,
                p,
                settings,
                controller,
                open,
                back,
                closed,
                home,
                onFocus = {
                    focus = true
                    closed()
                },
                onPhoto = {
                    photo.launch(arrayOf("image/*"))
                    closed()
                },
                onReference = {
                    refs.launch(arrayOf("image/*", "application/pdf", "video/*", "audio/*"))
                    closed()
                },
                onPng = {
                    savePng.launch("$filename.png")
                    closed()
                },
                onProject = {
                    saveProject.launch("$filename.kreativ.json")
                    closed()
                },
                at = StrokePoint(atX, atY),
                editingId = editingId,
                edit = {
                    editingId = it
                    open(StudioPanel.TypeEdit)
                },
            )
        }
    }
}

@Composable
private fun Island(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 9.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .12f)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun Brand(full: Boolean, action: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.heightIn(min = 48.dp)
            .clickable(onClick = action)
            .semantics { contentDescription = "Studio menu" }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(25.dp)) {
            val unit = size.width / 32
            val outline =
                Path().apply {
                    moveTo(2 * unit, 3 * unit)
                    quadraticTo(7 * unit, 9 * unit, 16 * unit, 7 * unit)
                    quadraticTo(25 * unit, 9 * unit, 30 * unit, 3 * unit)
                    cubicTo(27 * unit, 14 * unit, 32 * unit, 23 * unit, 16 * unit, 30 * unit)
                    cubicTo(0f, 23 * unit, 5 * unit, 14 * unit, 2 * unit, 3 * unit)
                    lineTo(16 * unit, 18 * unit)
                    lineTo(30 * unit, 3 * unit)
                }
            drawPath(outline, accent, style = Stroke(1.7f * unit))
            for (x in listOf(10, 22)) drawCircle(
                accent,
                2 * unit,
                androidx.compose.ui.geometry.Offset(x * unit, 16 * unit),
            )
        }
        if (full) Text("KREATIV Studio", Modifier.padding(start = 6.dp), fontSize = 15.sp)
    }
}

@Composable
internal fun Action(
    name: String,
    image: ImageVector,
    selected: Boolean = false,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    IconButton(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.semantics { this.selected = selected },
    ) {
        Box(
            Modifier.size(39.dp)
                .background(
                    if (selected) c.primaryContainer else Color.Transparent,
                    RoundedCornerShape(13.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                image,
                name,
                Modifier.size(23.dp),
                tint =
                    when {
                        !enabled -> c.onSurface.copy(alpha = .35f)
                        selected -> c.onPrimaryContainer
                        else -> c.onSurface
                    },
            )
        }
    }
}

@Composable
private fun History(vm: KreativViewModel) {
    Action("Undo", Icons.AutoMirrored.Outlined.Undo, enabled = vm.canUndo) { vm.undo() }
    Action("Redo", Icons.AutoMirrored.Outlined.Redo, enabled = vm.canRedo) { vm.redo() }
}

// Paths share a 24-unit grid so the eight tools keep the same optical weight.
private val toolPaths =
    listOf(
            "M6 19 C-2 15 6 4 13 3 C23 1 25 13 14 18 Q10 20 6 19 L3 22 M6 17 L8 20",
            "M5 3 H19 M21 5 V19 M19 21 H5 M3 19 V5 M1 1 H5 V5 H1 Z M19 1 H23 V5 H19 Z M19 19 H23 V23 H19 Z M1 19 H5 V23 H1 Z",
            "M9 13 L19 2 Q21 0 22 3 L13 16 Z M8 14 C2 15 6 19 2 21 Q12 23 12 17 Z",
            "M3 14 L14 3 Q15 2 16 3 L21 8 Q22 9 21 10 L11 20 H8 L3 15 Z M8 9 L16 15 M10 20 H21",
            "M4 2 L17 14 L10 21 Q9 22 8 21 L1 14 Z M3 12 H15 M20 14 Q15 21 20 21 Q24 21 20 14",
            "M2 16 L16 2 L22 8 L8 22 Z M6 12 L9 15 M9 9 L11 11 M12 6 L15 9",
            "M12 12 C1 -6 -2 6 6 12 C-2 19 5 25 12 12 C19 25 26 19 18 12 C26 6 23 -6 12 12 M12 6 V18",
            "M4 7 V4 H20 V7 M12 4 V21 M8 21 H16",
        )
        .map { PathParser().parsePathString(it).toPath() }

@Composable
private fun Tools(
    vm: KreativViewModel,
    settings: AppSettings,
    open: (StudioPanel) -> Unit,
    width: Int = 48,
) {
    val t = vm.activeTool
    val c = MaterialTheme.colorScheme
    @Composable
    fun tool(index: Int, name: String, active: Boolean, click: () -> Unit) {
        Box(
            Modifier.width(width.dp).height(50.dp).clickable(onClick = click).semantics {
                contentDescription = name
                selected = active
            },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(45.dp, 40.dp)
                    .background(
                        if (active) c.primaryContainer else Color.Transparent,
                        RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(23.dp)) {
                    scale(size.width / 24f, pivot = Offset.Zero) {
                        val color = if (active) c.onPrimaryContainer else c.onSurface
                        if (index == 2 && active) drawPath(toolPaths[index], color)
                        drawPath(
                            toolPaths[index],
                            color,
                            style =
                                Stroke(
                                    if (active) 1.9f else 1.55f,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect =
                                        if (index == 0)
                                            PathEffect.dashPathEffect(floatArrayOf(3f, 2.7f))
                                        else null,
                                ),
                        )
                    }
                }
            }
        }
    }
    tool(0, "Select / Move", t == ToolType.SELECT) {
        vm.activeTool = ToolType.SELECT
        vm.inputStatus = "Select / Move • tap an object"
    }
    tool(1, "Shapes", t in shapes) { open(StudioPanel.Shapes) }
    tool(2, "Brush library", t in brushes) { open(StudioPanel.Brushes) }
    tool(3, "Eraser", t == ToolType.ERASER) { vm.activeTool = ToolType.ERASER }
    tool(4, "Region fill", t == ToolType.FILL) { open(StudioPanel.Fill) }
    tool(5, "Ruler and guides", settings.perspectiveGridEnabled || settings.rulerAngle != null) {
        open(StudioPanel.Guides)
    }
    tool(6, "Mirror symmetry", settings.symmetryEnabled) {
        vm.updateSettings { it.copy(symmetryEnabled = !it.symmetryEnabled) }
    }
    tool(7, "Lettering", t == ToolType.TEXT) { open(StudioPanel.Text) }
}

@Composable
private fun ColorPuck(vm: KreativViewModel, big: Boolean, click: () -> Unit) {
    val spectrum = Brush.sweepGradient((0..12).map { Color.hsv(it * 30f, .7f, .95f) })
    Box(
        Modifier.size(if (big) 72.dp else 54.dp)
            .clickable(onClick = click)
            .semantics { contentDescription = "Color studio" }
            .padding(4.dp)
            .border(3.dp, spectrum, CircleShape)
            .padding(7.dp)
            .background(Color(vm.activeColorArgb), CircleShape)
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun MiniSlider(
    name: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    change: (Float) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Slider(
        value,
        change,
        Modifier.width(104.dp).semantics { contentDescription = name },
        valueRange = range,
        thumb = { Box(Modifier.size(15.dp).background(primary, CircleShape)) },
        track = {
            Box(
                Modifier.fillMaxWidth()
                    .height(5.dp)
                    .background(primary.copy(alpha = .15f), CircleShape)
            ) {
                Box(
                    Modifier.fillMaxWidth(
                            ((value - range.start) / (range.endInclusive - range.start)).coerceIn(
                                0f,
                                1f,
                            )
                        )
                        .fillMaxHeight()
                        .background(primary, CircleShape)
                )
            }
        },
    )
}

@Composable
private fun LayerRail(
    p: KreativProject,
    vm: KreativViewModel,
    all: () -> Unit,
    options: () -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Action("Add layer", Icons.Outlined.Add) { vm.addLayer() }
        p.layers.asReversed().forEach { layer ->
            val active = layer.id == p.activeLayerId
            key(layer.id) {
                val marks =
                    remember(p.elements, layer.id) { p.elements.filter { it.layerId == layer.id } }
                val thumbnail by
                    produceState<ImageBitmap?>(null, marks, layer, p.backgroundArgb) {
                        value =
                            withContext(Dispatchers.Default) {
                                Artwork.bitmap(
                                        p.copy(
                                            elements = marks,
                                            layers = listOf(layer.copy(isVisible = true)),
                                        ),
                                        112,
                                        false,
                                    )
                                    .asImageBitmap()
                            }
                    }
                Box(
                    Modifier.size(55.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (layer.isVisible) Color(0xFFF3EDE4) else Color.Gray)
                        .border(
                            if (active) 3.dp else 1.dp,
                            if (active) MaterialTheme.colorScheme.primary else Color.LightGray,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable { if (active) options() else vm.selectLayer(layer.id) }
                        .semantics {
                            contentDescription = layer.name + if (active) " options" else ""
                            selected = active
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    thumbnail?.let {
                        Image(
                            it,
                            "Preview ${layer.name}",
                            Modifier.fillMaxSize().padding(4.dp),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    }
                    if (!layer.isVisible || layer.isLocked)
                        Icon(
                            if (layer.isLocked) Icons.Outlined.Lock
                            else Icons.Outlined.VisibilityOff,
                            null,
                            Modifier.align(Alignment.BottomEnd)
                                .background(Color.White, CircleShape)
                                .padding(2.dp)
                                .size(14.dp),
                            tint = Color.Black,
                        )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        Action("Layers", Icons.Outlined.Layers, click = all)
    }
}

@Composable
private fun Nib() {
    Canvas(Modifier.size(24.dp)) {
        val a = androidx.compose.ui.geometry.Offset(size.width * .12f, size.height * .92f)
        val b = androidx.compose.ui.geometry.Offset(size.width * .58f, size.height * .46f)
        drawLine(Color(0xFF757378), a, b, 3.dp.toPx(), StrokeCap.Round)
        drawLine(Color(0xFFDDD6CA), a, b, 1.dp.toPx())
        drawPath(
            Path().apply {
                moveTo(size.width * .45f, size.height * .39f)
                quadraticTo(size.width * .48f, size.height * .12f, size.width * .98f, 0f)
                quadraticTo(
                    size.width * .82f,
                    size.height * .48f,
                    size.width * .62f,
                    size.height * .55f,
                )
                close()
            },
            Brush.linearGradient(listOf(Color(0xFFDE985C), Color(0xFF442718))),
        )
    }
}

@Composable
internal fun Wash(color: Color) {
    Canvas(Modifier.padding(start = 14.dp, end = 4.dp).size(56.dp, 24.dp)) {
        for (i in 0..55) {
            val x = i * size.width / 56
            val y = size.height * (.5f + .14f * kotlin.math.sin(i * .12f))
            drawCircle(
                color.copy(alpha = .16f),
                size.height * (.06f + .23f * kotlin.math.sin(i * 3.14f / 56)),
                androidx.compose.ui.geometry.Offset(x, y),
            )
        }
    }
}
