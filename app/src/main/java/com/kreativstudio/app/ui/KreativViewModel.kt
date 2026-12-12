package com.kreativstudio.app.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kreativstudio.app.KreativContainer
import com.kreativstudio.app.model.AiAdvice
import com.kreativstudio.app.model.AppSettings
import com.kreativstudio.app.model.AttachmentKind
import com.kreativstudio.app.model.BrushPreset
import com.kreativstudio.app.model.CanvasElement
import com.kreativstudio.app.model.CanvasLayer
import com.kreativstudio.app.model.JournalEntry
import com.kreativstudio.app.model.KreativProject
import com.kreativstudio.app.model.LessonMastery
import com.kreativstudio.app.model.LessonProgress
import com.kreativstudio.app.model.ProjectAttachment
import com.kreativstudio.app.model.StrokePoint
import com.kreativstudio.app.model.StudioThemeId
import com.kreativstudio.app.model.SyncState
import com.kreativstudio.app.model.ToolType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.UUID
import com.kreativstudio.app.ui.canvas.asMark
import com.kreativstudio.app.ui.canvas.region
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.runtime.mutableStateListOf

enum class StudioScreen { HOME, STUDIO, LESSONS, GALLERY, MENTOR, SETTINGS }

class KreativViewModel(private val container: KreativContainer) : ViewModel() {
    val settings = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val projects = container.projectRepository.projects
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val user = container.authRepository.user
    val lessonProgress = container.lessonProgressRepository.progress
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val lessons = container.lessonRepository.lessons
    val onDeviceMentorState = container.aiMentorRepository.onDeviceState
    val isGoogleConfigured: Boolean get() = container.authRepository.isGoogleConfigured
    val isCloudConfigured: Boolean get() = container.cloudSyncRepository.isConfigured
    val cloudFailureDetail: String? get() = container.cloudSyncRepository.lastFailureMessage

    var screen by mutableStateOf(StudioScreen.HOME)
        private set
    var currentProject by mutableStateOf<KreativProject?>(null)
        private set
    var activeTool by mutableStateOf(ToolType.WATERCOLOR)
    var activeColorArgb by mutableStateOf(0xFF065954L)
    var brushWidth by mutableFloatStateOf(32f)
    var brushOpacity by mutableFloatStateOf(.8f)
    var stabilization by mutableFloatStateOf(.25f)
    var selectedLessonId by mutableStateOf<String?>(null)
        private set
    var lessonStepIndex by mutableStateOf(0)
        private set
    var aiAdvice by mutableStateOf<AiAdvice?>(null)
        private set
    var aiPrompt by mutableStateOf("")
    var isBusy by mutableStateOf(false)
        private set
    var cloudAccessAvailable by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var inputStatus by mutableStateOf("Touch precision mode")
    var replayProgress by mutableFloatStateOf(1f)

    var fillTolerance by mutableFloatStateOf(15f)
    private val saves = Mutex()
    var localState by mutableStateOf("Saved locally")
        private set
    private val undoStack = mutableStateListOf<KreativProject>()
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    private val redoStack = mutableStateListOf<KreativProject>()
    private var autosaveJob: Job? = null

    init {
        viewModelScope.launch { container.aiMentorRepository.refreshOnDeviceStatus() }
    }

    fun navigate(target: StudioScreen) {
        screen = target
    }

    fun dismissMessage() {
        message = null
    }

    fun showMessage(text: String) {
        message = text
    }

    fun showHandHealthReminder() {
        message = "Creative pause: relax your grip, roll your shoulders, and look across the room before the next stroke."
    }

    fun useOliviaPreview() {
        container.authRepository.useOliviaPreview()
        message = "Olivia's studio is ready."
    }

    fun useGuestStudio() {
        container.authRepository.useGuestStudio()
    }

    fun signInWithGoogle(activity: Activity) {
        viewModelScope.launch {
            isBusy = true
            container.authRepository.signInWithGoogle(activity)
                .onSuccess { signedIn ->
                    val cloudReady = restoreFromCloud()
                    message = if (cloudReady) {
                        "Welcome home, ${signedIn.displayName}. Cloud backup is connected."
                    } else {
                        "Welcome home, ${signedIn.displayName}. Signed in successfully. Device autosave is active while cloud backup authorization is repaired."
                    }
                }
                .onFailure { message = it.message ?: "Google sign-in failed." }
            isBusy = false
        }
    }

    fun signOut() {
        viewModelScope.launch {
            container.authRepository.signOut()
            cloudAccessAvailable = false
            currentProject = null
            screen = StudioScreen.HOME
        }
    }

    fun openSample(context: Context) {
        if (isBusy) return
        viewModelScope.launch {
            isBusy = true
            try {
                val sample = withContext(Dispatchers.IO) {
                    val image = context.assets.open("Wildflower.png").use {
                        android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP)
                    }
                    val base = CanvasLayer(name = "Wildflower", isLocked = true)
                    val paint = CanvasLayer(name = "Paint")
                    val art = CanvasElement(layerId = base.id, tool = ToolType.FILL,
                        points = listOf(StrokePoint(0f,0f), StrokePoint(1729f,910f)),
                        width = 1f, colorArgb = 0L, raster = image)
                    KreativProject(title = "Wildflower", widthPx = 1729, heightPx = 910,
                        layers = listOf(base,paint), activeLayerId = paint.id, elements = listOf(art))
                }
                openProjectInternal(container.projectRepository.save(sample))
                screen = StudioScreen.STUDIO
            } catch (e: Exception) {
                showMessage("Could not open the study. Check available storage.")
            } finally { isBusy = false }
        }
    }

    fun createProject(
        title: String,
        width: Int = 2048,
        height: Int = 2048,
        background: Long = 0xFFFFFFFF,
        lessonId: String? = null,
    ) {
        viewModelScope.launch {
            isBusy = true
            runCatching {
                container.projectRepository.create(title, width, height, background, lessonId)
            }.onSuccess {
                openProjectInternal(it)
                screen = StudioScreen.STUDIO
            }.onFailure { message = it.message ?: "Could not create the project." }
            isBusy = false
        }
    }

    fun openProject(projectId: String) {
        viewModelScope.launch {
            isBusy = true
            runCatching { container.projectRepository.get(projectId) }
                .onSuccess { project ->
                    if (project != null) {
                        openProjectInternal(project)
                        screen = StudioScreen.STUDIO
                    }
                }
                .onFailure { message = it.message ?: "Could not open the project." }
            isBusy = false
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch {
            container.projectRepository.duplicate(projectId)
                ?.let { message = "Created ${it.title}." }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            container.projectRepository.delete(projectId)
            if (currentProject?.id == projectId) currentProject = null
            message = "Project deleted."
        }
    }

    fun renameProject(title: String) = changeProject { it.copy(title = title.ifBlank { "Untitled Artwork" }) }

    fun addElements(elements: List<CanvasElement>) {
        val project = currentProject ?: return
        if (project.layers.none { it.id == project.activeLayerId && it.isVisible && !it.isLocked }) {
            message = "Choose a visible, unlocked layer."
            return
        }
        if (elements.firstOrNull()?.tool == ToolType.SMUDGE) {
            preparePixels(false) { com.kreativstudio.app.ui.canvas.draggedPaint(it,elements) }
        } else changeProject { it.copy(elements = it.elements + elements) }
    }

    fun addText(text: String, at: StrokePoint) {
        val project = currentProject ?: return
        if (text.isBlank()) return
        if (project.layers.none { it.id == project.activeLayerId && it.isVisible && !it.isLocked }) {
            message = "Choose a visible, unlocked layer."
            return
        }
        val element = CanvasElement(
            layerId = project.activeLayerId,
            tool = ToolType.TEXT,
            points = listOf(at),
            colorArgb = activeColorArgb,
            width = brushWidth.coerceIn(14f, 360f),
            opacity = brushOpacity,
            stabilization = 0f,
            text = text.trim(),
        )
        changeProject { it.copy(elements = it.elements + element) }
    }

    fun transformElement(updated: CanvasElement) {
        val project = currentProject ?: return
        val layer = project.layers.firstOrNull { it.id == updated.layerId } ?: return
        if (layer.isLocked) {
            message = "Choose a visible, unlocked layer."
            return
        }
        changeProject { current ->
            current.copy(elements = current.elements.map { if (it.id == updated.id) updated else it })
        }
    }

    fun erase(points: List<StrokePoint>, width: Float) {
        val layer = currentProject?.activeLayerId ?: return
        addElements(listOf(CanvasElement(layerId = layer, tool = ToolType.ERASER,
            points = points, colorArgb = 0xff000000, width = width, opacity = brushOpacity)))
    }

    private fun preparePixels(newLayer: Boolean, work: (KreativProject) -> CanvasElement) {
        val project = currentProject ?: return
        if (isBusy) return showMessage("Finish the active operation first.")
        viewModelScope.launch {
            isBusy = true
            try {
                val mark = withContext(Dispatchers.Default) { work(project) }
                if (currentProject != project) return@launch showMessage("Canvas changed. Please try again.")
                if (newLayer) {
                    val layer = CanvasLayer(name = "Photo")
                    changeProject { it.copy(layers = it.layers + layer, activeLayerId = layer.id,
                        elements = it.elements + mark.copy(layerId = layer.id)) }
                } else addElements(listOf(mark))
            } catch (e: Exception) {
                showMessage(e.message ?: "Image operation failed.")
            } finally { isBusy = false }
        }
    }

    fun fillRegion(point: StrokePoint) {
        val color = activeColorArgb.toInt()
        val opacity = brushOpacity
        val tolerance = fillTolerance.toInt()
        preparePixels(false) { region(it, point, color, opacity, tolerance) }
    }

    fun placePhoto(context: Context, uri: Uri) = preparePixels(true) { p ->
        val src = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val scale = minOf(1f, 2048f / maxOf(size.width, size.height))
            decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
        }
        try { bitmap.asMark(p) } finally { bitmap.recycle() }
    }

    fun swatch(color: Long) = changeProject {
        it.copy(swatches = if (color in it.swatches) it.swatches - color else it.swatches + color)
    }

    fun updateLayer(layer: CanvasLayer) = changeProject { p ->
        p.copy(layers = p.layers.map { if (it.id == layer.id) layer else it })
    }

    fun reorderLayer(delta: Int) = changeProject { p ->
        val layers = p.layers.toMutableList()
        val i = layers.indexOfFirst { it.id == p.activeLayerId }
        if (i !in layers.indices || i+delta !in layers.indices) return@changeProject p
        layers.add(i+delta, layers.removeAt(i))
        p.copy(layers = layers)
    }

    fun duplicateLayer() = changeProject { p ->
        val i = p.layers.indexOfFirst { it.id == p.activeLayerId }
        if (i < 0) return@changeProject p
        val l = p.layers[i].copy(id = UUID.randomUUID().toString(), name = p.layers[i].name + " copy", isLocked = false)
        val marks = p.elements.filter { it.layerId == p.activeLayerId }
            .map { it.copy(id = UUID.randomUUID().toString(), layerId = l.id) }
        p.copy(layers = p.layers.toMutableList().apply { add(i+1, l) },
            activeLayerId = l.id, elements = p.elements + marks)
    }

    fun fillBackground(argb: Long) = changeProject { it.copy(backgroundArgb = argb) }

    fun undo() {
        if (undoStack.isEmpty()) return
        currentProject?.let { redoStack.add(it) }
        currentProject = undoStack.removeAt(undoStack.lastIndex).copy(syncState = SyncState.PENDING, cloudRevision = currentProject?.cloudRevision)
        scheduleSave()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        currentProject?.let { undoStack.add(it) }
        currentProject = redoStack.removeAt(redoStack.lastIndex).copy(syncState = SyncState.PENDING, cloudRevision = currentProject?.cloudRevision)
        scheduleSave()
    }

    fun addLayer() = changeProject { project ->
        val layer = CanvasLayer(name = "Layer ${project.layers.size + 1}")
        project.copy(layers = project.layers + layer, activeLayerId = layer.id)
    }

    fun selectLayer(layerId: String) {
        val p = currentProject ?: return
        if (p.layers.any { it.id == layerId } && p.activeLayerId != layerId) {
            currentProject = p.copy(activeLayerId = layerId)
            scheduleSave()
        }
    }

    fun toggleLayerVisibility(layerId: String) = changeProject { project ->
        project.copy(layers = project.layers.map { if (it.id == layerId) it.copy(isVisible = !it.isVisible) else it })
    }

    fun toggleLayerLock(layerId: String) = changeProject { project ->
        project.copy(layers = project.layers.map { if (it.id == layerId) it.copy(isLocked = !it.isLocked) else it })
    }

    fun deleteLayer(layerId: String) = changeProject { project ->
        if (project.layers.any { it.id == layerId && it.isLocked } || project.layers.size <= 1) return@changeProject project
        val layers = project.layers.filterNot { it.id == layerId }
        project.copy(
            layers = layers,
            activeLayerId = if (project.activeLayerId == layerId) layers.first().id else project.activeLayerId,
            elements = project.elements.filterNot { it.layerId == layerId },
        )
    }

    fun addAttachments(context: Context, uris: List<Uri>, kind: AttachmentKind = AttachmentKind.REFERENCE) {
        if (uris.isEmpty()) return
        val attachments = uris.map { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            ProjectAttachment(
                uri = uri.toString(),
                displayName = displayName(context, uri),
                mimeType = context.contentResolver.getType(uri),
                kind = kind,
            )
        }
        changeProject { it.copy(attachments = it.attachments + attachments) }
    }

    fun removeAttachment(id: String) = changeProject { project ->
        project.copy(attachments = project.attachments.filterNot { it.id == id })
    }

    fun addJournalEntry(text: String) {
        if (text.isBlank()) return
        changeProject { it.copy(journal = it.journal + JournalEntry(text = text.trim())) }
    }

    fun saveBrushPreset(name: String) {
        val p = currentProject ?: return
        val preset = BrushPreset(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Custom Brush" },
            tool = activeTool,
            width = brushWidth,
            opacity = brushOpacity,
            stabilization = stabilization,
            textureUri = p.attachments.lastOrNull { it.kind == AttachmentKind.TEXTURE }?.uri,
        )
        changeProject { it.copy(brushPresets = it.brushPresets + preset) }
    }

    fun applyBrush(preset: BrushPreset) {
        activeTool = preset.tool
        brushWidth = preset.width
        brushOpacity = preset.opacity
        stabilization = preset.stabilization
    }

    fun startLesson(lessonId: String) {
        selectedLessonId = lessonId
        val progress = lessonProgress.value.firstOrNull { it.lessonId == lessonId }
        val lesson = lessons.firstOrNull { it.id == lessonId }
        lessonStepIndex = lesson?.steps?.indices
            ?.firstOrNull { it !in progress?.masteredStepIndices.orEmpty() }
            ?: 0
        val project = currentProject
        if (project == null || project.lessonId != lessonId) {
            createProject(
                title = lesson?.title ?: "Lesson Practice",
                width = 1800,
                height = 2400,
                background = 0xFFF8F3EAL,
                lessonId = lessonId,
            )
        } else {
            screen = StudioScreen.STUDIO
        }
        viewModelScope.launch {
            container.lessonProgressRepository.markStep(lessonId, progress?.completedSteps ?: 0, attempted = true)
            backupUserState()
        }
    }

    fun nextLessonStep() {
        val lesson = lessons.firstOrNull { it.id == selectedLessonId } ?: return
        lessonStepIndex = (lessonStepIndex + 1).coerceAtMost(lesson.steps.lastIndex)
    }

    fun previousLessonStep() {
        lessonStepIndex = (lessonStepIndex - 1).coerceAtLeast(0)
    }

    fun recordLessonAssessment(mastery: LessonMastery) {
        val lessonId = selectedLessonId ?: currentProject?.lessonId ?: return
        val step = lessonStepIndex
        viewModelScope.launch {
            container.lessonProgressRepository.recordAssessment(lessonId, step, mastery)
            backupUserState()
            message = when (mastery) {
                LessonMastery.READY_TO_ADVANCE -> "Step mastered. You are ready to advance."
                LessonMastery.NEEDS_PRACTICE -> "This step is saved as Needs Practice. Use the correction, revise, and check again."
                LessonMastery.NOT_ASSESSED -> "The step was not assessed."
            }
        }
    }

    fun requestAiAdvice(prompt: String = aiPrompt) {
        viewModelScope.launch {
            isBusy = true
            container.aiMentorRepository.advise(prompt, currentProject, settings.value.aiLocalFirst)
                .onSuccess { aiAdvice = it }
                .onFailure { message = it.message ?: "KREATIV Mentor could not respond." }
            isBusy = false
        }
    }

    fun prepareOnDeviceMentor() {
        viewModelScope.launch {
            container.aiMentorRepository.downloadOnDeviceModel()
        }
    }

    fun refreshOnDeviceMentorStatus() {
        viewModelScope.launch {
            container.aiMentorRepository.refreshOnDeviceStatus()
        }
    }

    fun syncCurrentProject() {
        val project = currentProject ?: return
        if (!cloudAccessAvailable) {
            message = cloudUnavailableMessage()
            return
        }
        viewModelScope.launch {
            isBusy = true
            container.cloudSyncRepository.upload(project)
                .onSuccess { synced ->
                    cloudAccessAvailable = true
                    if (currentProject === project) {
                        currentProject = synced
                        saveNow()
                    }
                    backupUserState()
                    message = "Snapshot synced. Later edits stay local until the next sync."
                }
                .onFailure {
                    cloudAccessAvailable = false
                    message = cloudUnavailableMessage()
                }
            isBusy = false
        }
    }

    fun syncAllUserData() {
        if (!isCloudConfigured) {
            message = "Sign in with the configured Google account before syncing the full studio."
            return
        }
        if (!cloudAccessAvailable) {
            message = cloudUnavailableMessage()
            return
        }
        viewModelScope.launch {
            isBusy = true
            runCatching {
                projects.value.forEach { saved ->
                    val project = currentProject?.takeIf { it.id == saved.id } ?: saved
                    val synced = container.cloudSyncRepository.upload(project).getOrThrow()
                    if (currentProject === project) {
                        currentProject = synced
                        persist(synced, false)
                    } else if (currentProject?.id != saved.id && container.projectRepository.get(saved.id) == saved) {
                        container.projectRepository.save(synced)
                    }
                }
                backupUserState()
            }.onSuccess {
                cloudAccessAvailable = true
                message = "Every local project, lesson milestone, and studio setting is backed up."
            }.onFailure {
                cloudAccessAvailable = false
                message = cloudUnavailableMessage()
            }
            isBusy = false
        }
    }

    fun saveNow() {
        autosaveJob?.cancel()
        val project = currentProject ?: return
        viewModelScope.launch { persist(project, true) }
    }

    private suspend fun persist(snapshot: KreativProject, explicit: Boolean) = saves.withLock {
        try {
            container.projectRepository.save(snapshot)
            if (currentProject === snapshot) localState = "Saved locally"
            if (explicit) message = "Saved locally."
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (currentProject === snapshot) localState = "Save failed"
            message = "Could not save. Check storage and retry or export a copy."
        }
    }

    fun exportProject(uri: Uri) {
        val project = currentProject ?: return
        viewModelScope.launch {
            isBusy = true
            runCatching { container.projectExporter.exportProject(project, uri) }
                .onSuccess { message = "KREATIV project exported." }
                .onFailure { message = it.message ?: "Project export failed." }
            isBusy = false
        }
    }

    fun exportPng(uri: Uri) {
        val project = currentProject ?: return
        viewModelScope.launch {
            isBusy = true
            runCatching { container.projectExporter.exportPng(project, uri) }
                .onSuccess { message = "PNG exported." }
                .onFailure { message = it.message ?: "PNG export failed." }
            isBusy = false
        }
    }

    fun importProject(uri: Uri) {
        viewModelScope.launch {
            isBusy = true
            runCatching {
                val imported = container.projectExporter.importProject(uri)
                container.projectRepository.importJson(container.projectRepository.encode(imported))
            }.onSuccess {
                openProjectInternal(it)
                screen = StudioScreen.STUDIO
                message = "Project imported."
            }.onFailure { message = it.message ?: "Project import failed." }
            isBusy = false
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            var updated = settings.value
            container.settingsRepository.update { current -> transform(current).also { updated = it } }
            if (isCloudConfigured && cloudAccessAvailable) {
                container.cloudSyncRepository.backupUserState(updated, lessonProgress.value)
                    .onFailure { cloudAccessAvailable = false }
            }
        }
    }

    fun setTheme(theme: StudioThemeId) = updateSettings { it.copy(themeId = theme) }

    fun retryCloudConnection() {
        viewModelScope.launch {
            isBusy = true
            val cloudReady = restoreFromCloud()
            message = if (cloudReady) {
                "Cloud backup is connected."
            } else {
                cloudUnavailableMessage()
            }
            isBusy = false
        }
    }

    private suspend fun restoreFromCloud(): Boolean {
        if (!isCloudConfigured) {
            cloudAccessAvailable = false
            return false
        }
        val restoredProjects = container.cloudSyncRepository.restoreProjects().getOrElse {
            cloudAccessAvailable = false
            return false
        }
        val cloudState = container.cloudSyncRepository.restoreUserState().getOrElse {
            cloudAccessAvailable = false
            return false
        }
        restoredProjects.forEach { remote ->
            val local = container.projectRepository.get(remote.id)
            if (local == null || (local.syncState == SyncState.SYNCED && remote.cloudRevision != local.cloudRevision)) {
                container.projectRepository.save(remote.copy(syncState = SyncState.SYNCED))
            } else if (local.syncState != SyncState.SYNCED && remote.cloudRevision != local.cloudRevision) {
                val copyId = UUID.nameUUIDFromBytes("cloud:${remote.id}:${remote.cloudRevision}".toByteArray()).toString()
                if (container.projectRepository.get(copyId) == null) {
                    container.projectRepository.save(remote.copy(id = copyId, title = remote.title + " (cloud copy)",
                        cloudRevision = null, syncState = SyncState.LOCAL_ONLY))
                }
                message = "Both versions were kept in Gallery."
            }
        }
        cloudState?.let { restoredState ->
            restoredState.settings?.let { restored -> container.settingsRepository.update { restored } }
            if (restoredState.progress.isNotEmpty()) {
                val merged = (lessonProgress.value + restoredState.progress)
                    .groupBy { it.lessonId }
                    .map { (lessonId, entries) ->
                        val mastered = entries.flatMap { it.masteredStepIndices }.toSet()
                        val needsPractice = entries.flatMap { it.needsPracticeStepIndices }.toSet() - mastered
                        LessonProgress(
                            lessonId = lessonId,
                            completedSteps = mastered.size,
                            attempts = entries.maxOfOrNull { it.attempts } ?: 0,
                            masteredStepIndices = mastered,
                            needsPracticeStepIndices = needsPractice,
                            lastOpenedAt = entries.maxOfOrNull { it.lastOpenedAt } ?: System.currentTimeMillis(),
                        )
                    }
                container.lessonProgressRepository.replaceAll(merged)
            }
        }
        cloudAccessAvailable = true
        return true
    }

    private suspend fun backupUserState() {
        if (!isCloudConfigured || !cloudAccessAvailable) return
        container.cloudSyncRepository.backupUserState(settings.value, lessonProgress.value)
            .onFailure { cloudAccessAvailable = false }
    }

    private fun cloudUnavailableMessage(): String =
        (cloudFailureDetail ?: "Cloud access has not been verified yet.") +
            " Your work remains safely stored on this device."

    private fun openProjectInternal(project: KreativProject) {
        localState = "Saved locally"
        currentProject = project
        selectedLessonId = project.lessonId
        lessonStepIndex = project.lessonId?.let { lessonId ->
            val lesson = lessons.firstOrNull { it.id == lessonId }
            val mastered = lessonProgress.value.firstOrNull { it.lessonId == lessonId }?.masteredStepIndices.orEmpty()
            lesson?.steps?.indices?.firstOrNull { it !in mastered } ?: 0
        } ?: 0
        undoStack.clear()
        redoStack.clear()
        replayProgress = 1f
    }

    private fun changeProject(transform: (KreativProject) -> KreativProject) {
        val before = currentProject ?: return
        val after = transform(before)
        if (after == before) return
        undoStack.add(before)
        while (undoStack.size > 80) undoStack.removeAt(0)
        redoStack.clear()
        currentProject = after.copy(syncState = SyncState.PENDING, updatedAt = System.currentTimeMillis())
        scheduleSave()
    }

    private fun scheduleSave() {
        autosaveJob?.cancel()
        val project = currentProject ?: return
        localState = "Unsaved changes"
        autosaveJob = viewModelScope.launch {
            delay(settings.value.autosaveSeconds.coerceIn(2, 60) * 1000L)
            persist(project, false)
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment ?: "Attachment"
    }
}

class KreativViewModelFactory(private val container: KreativContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(KreativViewModel::class.java)) {
            return KreativViewModel(container) as T
        }
        error("Unknown ViewModel class: ${modelClass.name}")
    }
}
