package com.galaxycleaner.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.galaxycleaner.audio.AudioPreviewPlayer
import com.galaxycleaner.core.logic.BulkDeleteProgress
import com.galaxycleaner.core.logic.BulkDeleteRunner
import com.galaxycleaner.core.logic.BulkDeleteStatus
import com.galaxycleaner.core.logic.BulkDeleteSummary
import com.galaxycleaner.core.logic.ChunkDecision
import com.galaxycleaner.core.logic.ChunkedDeleteSession
import com.galaxycleaner.core.logic.DeleteChunking
import com.galaxycleaner.core.logic.DeletePolicy
import com.galaxycleaner.core.logic.DeleteSummary
import com.galaxycleaner.core.logic.CustomFilter
import com.galaxycleaner.core.logic.FileGrouper
import com.galaxycleaner.core.logic.Selection
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.core.model.CleanupRecord
import com.galaxycleaner.core.model.JunkCategory
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.core.model.ScanFolder
import com.galaxycleaner.data.CleanerPrefs
import com.galaxycleaner.data.DeleteResult
import com.galaxycleaner.data.FolderDeleteResult
import com.galaxycleaner.data.JunkScanResult
import com.galaxycleaner.data.PermissionHelper
import com.galaxycleaner.data.PermissionState
import com.galaxycleaner.data.StorageScanner
import com.galaxycleaner.data.ThumbnailLoader
import com.galaxycleaner.data.TrashController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class CleanerViewModel(application: Application) : AndroidViewModel(application) {

    private val scanner = StorageScanner(application)
    private val trash = TrashController(application)
    private val thumbnails = ThumbnailLoader(scanner)

    /** v1.0.3 — 기간·폴더·추가 필터·최근 정리 기록을 재시작 뒤에도 유지한다. */
    private val prefs = CleanerPrefs(application)

    val audioPreview: AudioPreviewPlayer = AudioPreviewPlayer(application).also { it.attach(viewModelScope) }

    private val _permissions = MutableStateFlow(PermissionHelper.current(application))
    val permissions: StateFlow<PermissionState> = _permissions

    private val _screenshotState = MutableStateFlow(
        ScreenshotState(
            folders = prefs.screenshotFolders,
            filter = prefs.screenshotFilter,
        ),
    )
    val screenshotState: StateFlow<ScreenshotState> = _screenshotState

    private val _junkState = MutableStateFlow(JunkState())
    val junkState: StateFlow<JunkState> = _junkState

    private val _recordingState = MutableStateFlow(
        RecordingState(bucket = prefs.recordingBucket),
    )
    val recordingState: StateFlow<RecordingState> = _recordingState

    /** 사용자가 직접 정하는 추가 필터(최소 크기·제외 확장자·최소 경과 일수). */
    private val _customFilter = MutableStateFlow(prefs.customFilter)
    val customFilter: StateFlow<CustomFilter> = _customFilter

    /** 최근 정리 기록(일시·확보 용량·건수). */
    private val _history = MutableStateFlow(prefs.history)
    val history: StateFlow<List<CleanupRecord>> = _history

    private val _deleteState = MutableStateFlow(DeleteUiState())
    val deleteState: StateFlow<DeleteUiState> = _deleteState

    private var screenshotJob: Job? = null
    private var junkJob: Job? = null
    private var recordingJob: Job? = null
    private var deleteJob: Job? = null

    /** 화면의 '중단' 버튼이 세우는 플래그. 묶음 경계마다 확인한다. */
    private val deleteCancel = AtomicBoolean(false)

    /** MediaStore 시스템 확인 창을 순서대로 띄우는 중이면 그 흐름. */
    private var systemSession: ChunkedDeleteSession? = null
    private var requestSeq = 0L

    fun thumbnailLoader(): ThumbnailLoader = thumbnails

    // ------------------------------------------------------------ 권한

    fun refreshPermissions() {
        val previous = _permissions.value
        val current = PermissionHelper.current(getApplication())
        _permissions.value = current

        if (current.canScanScreenshots && !_screenshotState.value.hasScanned) rescanScreenshots()
        if (current.canScanAudio && !_recordingState.value.hasScanned) rescanRecordings()
        if (current.allFiles && !_junkState.value.hasScanned) rescanJunk()

        if (previous.allFiles != current.allFiles) {
            _junkState.update { it.copy(hasAllFilesAccess = current.allFiles) }
        }
    }

    fun ensureScanned(section: CleanerSection) {
        when (section) {
            CleanerSection.SCREENSHOTS -> if (!_screenshotState.value.hasScanned) rescanScreenshots()
            CleanerSection.JUNK -> if (!_junkState.value.hasScanned) rescanJunk()
            CleanerSection.RECORDINGS -> if (!_recordingState.value.hasScanned) rescanRecordings()
        }
    }

    // ------------------------------------------------------------ 스크린샷

    fun setScreenshotFilter(filter: PeriodFilter) {
        _screenshotState.update { it.copy(filter = filter) }
        prefs.screenshotFilter = filter
    }

    fun toggleScreenshotFolder(folder: ScanFolder) {
        val current = _screenshotState.value.folders
        val updated = if (folder in current) current - folder else current + folder
        if (updated.isEmpty()) return
        _screenshotState.update { it.copy(folders = updated) }
        prefs.screenshotFolders = updated
        _screenshotState.update { it.copy(hasScanned = false) }
        rescanScreenshots()
    }

    /** 추가 필터를 바꾸고 즉시 저장한다. */
    fun updateCustomFilter(transform: (CustomFilter) -> CustomFilter) {
        val updated = transform(_customFilter.value).normalized()
        _customFilter.value = updated
        prefs.customFilter = updated
    }

    fun resetCustomFilter() {
        _customFilter.value = CustomFilter.DEFAULT
        prefs.customFilter = CustomFilter.DEFAULT
    }

    /** 최근 정리 기록을 모두 지운다. */
    fun clearHistory() {
        prefs.clearHistory()
        _history.value = emptyList()
    }

    fun toggleScreenshotSelection(id: String) {
        _screenshotState.update { it.copy(deselected = Selection.toggle(it.deselected, id)) }
    }

    fun selectAllScreenshots() {
        _screenshotState.update { it.copy(deselected = emptySet()) }
    }

    fun clearScreenshotSelection() {
        val state = _screenshotState.value
        val visibleIds = visibleScreenshots(state).map { it.id }
        _screenshotState.update { it.copy(deselected = it.deselected + visibleIds) }
    }

    fun visibleScreenshots(state: ScreenshotState = _screenshotState.value): List<MediaFile> =
        FileGrouper.filter(
            files = state.items,
            filter = state.filter,
            now = state.scannedAt,
            custom = _customFilter.value,
        )

    fun selectedScreenshots(): List<MediaFile> {
        val state = _screenshotState.value
        return visibleScreenshots(state).filter { it.id !in state.deselected }
    }

    fun rescanScreenshots() {
        if (!_permissions.value.canScanScreenshots) return
        screenshotJob?.cancel()
        screenshotJob = viewModelScope.launch {
            _screenshotState.update { it.copy(loading = true, progress = 0f, error = null, notice = null) }
            try {
                val files = scanner.scanScreenshots(_screenshotState.value.folders) { progress ->
                    _screenshotState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
                }
                applyScreenshots(files)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _screenshotState.update {
                    it.copy(loading = false, error = error.message ?: "스캔에 실패했습니다.")
                }
            }
        }
    }

    private fun applyScreenshots(files: List<MediaFile>) {
        val ids = files.mapTo(HashSet()) { it.id }
        _screenshotState.update {
            it.copy(
                loading = false,
                progress = 1f,
                items = files,
                scannedAt = System.currentTimeMillis(),
                deselected = Selection.retain(it.deselected, ids),
                hasScanned = true,
                error = null,
            )
        }
    }

    // ------------------------------------------------------------ 통화 녹음

    fun setRecordingBucket(bucket: RecordingBucket) {
        _recordingState.update { it.copy(bucket = bucket) }
        prefs.recordingBucket = bucket
    }

    fun visibleRecordings(state: RecordingState = _recordingState.value): List<MediaFile> =
        state.items.filter {
            state.bucket.matches(it.lastModified, state.scannedAt) &&
                _customFilter.value.matches(it, state.scannedAt)
        }.sortedByDescending { it.lastModified }

    fun selectedRecordings(): List<MediaFile> {
        val state = _recordingState.value
        return visibleRecordings(state).filter { it.id !in state.deselected }
    }

    fun toggleRecordingSelection(id: String) {
        _recordingState.update { it.copy(deselected = Selection.toggle(it.deselected, id)) }
    }

    fun selectAllRecordings() {
        _recordingState.update { it.copy(deselected = emptySet()) }
    }

    fun clearRecordingSelection() {
        val ids = visibleRecordings().map { it.id }
        _recordingState.update { it.copy(deselected = it.deselected + ids) }
    }

    fun rescanRecordings() {
        if (!_permissions.value.canScanAudio) return
        recordingJob?.cancel()
        recordingJob = viewModelScope.launch {
            _recordingState.update { it.copy(loading = true, progress = 0f, error = null, notice = null) }
            try {
                val files = scanner.scanRecordings { progress ->
                    _recordingState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
                }
                applyRecordings(files)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _recordingState.update {
                    it.copy(loading = false, error = error.message ?: "스캔에 실패했습니다.")
                }
            }
        }
    }

    private fun applyRecordings(files: List<MediaFile>) {
        val ids = files.mapTo(HashSet()) { it.id }
        _recordingState.update {
            it.copy(
                loading = false,
                progress = 1f,
                items = files,
                scannedAt = System.currentTimeMillis(),
                deselected = Selection.retain(it.deselected, ids),
                hasScanned = true,
                error = null,
            )
        }
    }

    // ------------------------------------------------------------ 찌꺼기

    fun rescanJunk() {
        junkJob?.cancel()
        junkJob = viewModelScope.launch {
            val allFiles = _permissions.value.allFiles
            _junkState.update {
                it.copy(loading = true, progress = 0f, error = null, notice = null, hasAllFilesAccess = allFiles)
            }
            try {
                val result = scanner.scanJunk(
                    now = System.currentTimeMillis(),
                    allFilesAccess = allFiles,
                ) { progress ->
                    _junkState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
                }
                applyJunk(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _junkState.update {
                    it.copy(loading = false, error = error.message ?: "스캔에 실패했습니다.")
                }
            }
        }
    }

    private fun applyJunk(result: JunkScanResult) {
        val ids = result.allFiles.mapTo(HashSet()) { it.id }
        _junkState.update {
            it.copy(
                loading = false,
                progress = 1f,
                groups = result.groups,
                emptyFolders = result.emptyFolders,
                checked = it.checked.filter { id -> id in ids }.toSet(),
                checkedFolders = it.checkedFolders.filter { path ->
                    result.emptyFolders.any { folder -> folder.relativePath == path }
                }.toSet(),
                scannedAt = System.currentTimeMillis(),
                hasScanned = true,
                error = null,
            )
        }
    }

    fun toggleJunkChecked(id: String) {
        _junkState.update { it.copy(checked = Selection.toggle(it.checked, id)) }
    }

    fun toggleJunkCategory(category: JunkCategory) {
        val state = _junkState.value
        val ids = state.groups[category].orEmpty().map { it.id }
        val allChecked = ids.isNotEmpty() && ids.all { it in state.checked }
        _junkState.update {
            it.copy(checked = if (allChecked) it.checked - ids.toSet() else it.checked + ids)
        }
    }

    fun toggleEmptyFolder(path: String) {
        _junkState.update { it.copy(checkedFolders = Selection.toggle(it.checkedFolders, path)) }
    }

    fun selectAllJunk() {
        val state = _junkState.value
        _junkState.update {
            it.copy(
                checked = state.groups.values.flatten().map { file -> file.id }.toSet(),
                checkedFolders = state.emptyFolders.map { folder -> folder.relativePath }.toSet(),
            )
        }
    }

    fun clearJunkSelection() {
        _junkState.update { it.copy(checked = emptySet(), checkedFolders = emptySet()) }
    }

    fun selectedJunkFiles(): List<MediaFile> {
        val state = _junkState.value
        return state.groups.values.flatten().filter { it.id in state.checked }
    }

    fun selectedJunkBytes(): Long = selectedJunkFiles().sumOf { it.sizeBytes }

    // ------------------------------------------------------------ 삭제 실행

    fun selectedFiles(section: CleanerSection): List<MediaFile> = when (section) {
        CleanerSection.SCREENSHOTS -> selectedScreenshots()
        CleanerSection.RECORDINGS -> selectedRecordings()
        CleanerSection.JUNK -> selectedJunkFiles()
    }

    fun selectedBytes(section: CleanerSection): Long = when (section) {
        CleanerSection.JUNK -> selectedJunkBytes()
        else -> selectedFiles(section).sumOf { it.sizeBytes }
    }

    /** 화면에서 삭제/휴지통을 확정했을 때. 무거운 작업은 모두 백그라운드 청크로 넘어간다. */
    fun startDelete(section: CleanerSection, toTrash: Boolean) {
        if (_deleteState.value.active) return

        val files = selectedFiles(section)
        val folders = if (section == CleanerSection.JUNK && !toTrash) {
            _junkState.value.checkedFolders.toList()
        } else {
            emptyList()
        }

        if (files.isEmpty() && folders.isEmpty()) {
            setNotice(section, "정리할 항목을 먼저 선택하세요.")
            return
        }

        deleteCancel.set(false)
        audioPreview.stop()

        val trashMode = toTrash && trash.canUseSystemTrash
        val sdk = Build.VERSION.SDK_INT
        val allFiles = _permissions.value.allFiles

        if (files.isEmpty()) {
            deleteFoldersOnly(section, folders)
            return
        }

        if (DeletePolicy.useSystemRequests(sdk, allFiles, trashMode)) {
            startSystemDelete(section, files, trashMode)
        } else {
            startDirectDelete(section, files, trashMode, folders)
        }
    }

    /** 빈 폴더만 선택했을 때. */
    private fun deleteFoldersOnly(section: CleanerSection, folders: List<String>) {
        deleteJob = viewModelScope.launch {
            try {
                val result = trash.deleteEmptyFoldersAsync(folders)
                removeEmptyFolders(result)
                val message = if (result.deleted.isEmpty()) {
                    "삭제한 빈 폴더가 없습니다."
                } else {
                    "빈 폴더 ${result.deleted.size}개를 삭제했습니다."
                }
                if (result.deleted.isNotEmpty()) {
                    recordCleanup(
                        CleanupRecord(
                            finishedAt = System.currentTimeMillis(),
                            freedBytes = 0L,
                            removedCount = result.deleted.size,
                            sectionLabel = sectionLabel(section) + " · 빈 폴더",
                            trash = false,
                        ),
                    )
                }
                setNotice(section, message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                setNotice(section, error.message ?: "빈 폴더를 삭제하지 못했습니다.")
            }
        }
    }

    /** 전체 파일 접근 권한이 있을 때: 200개씩 백그라운드에서 직접 삭제. */
    private fun startDirectDelete(
        section: CleanerSection,
        files: List<MediaFile>,
        toTrash: Boolean,
        folders: List<String>,
    ) {
        _deleteState.value = DeleteUiState(
            phase = DeletePhase.RUNNING,
            section = section,
            trash = toTrash,
            mode = DeleteMode.DIRECT,
            totalCount = files.size,
            totalBytes = files.sumOf { it.sizeBytes },
            chunkSize = DeleteChunking.DEFAULT_CHUNK_SIZE,
            chunkCount = DeleteChunking.chunkCount(files.size),
        )

        deleteJob = viewModelScope.launch {
            var folderResult: FolderDeleteResult? = null
            try {
                if (folders.isNotEmpty()) {
                    folderResult = trash.deleteEmptyFoldersAsync(folders)
                    removeEmptyFolders(folderResult)
                }

                val runner = BulkDeleteRunner(
                    chunkSize = DeleteChunking.DEFAULT_CHUNK_SIZE,
                    stopRequested = { deleteCancel.get() },
                    onProgress = ::publishProgress,
                )
                val result = runner.run(files) { chunk ->
                    val outcome = trash.deleteChunk(chunk)
                    applyDeletedFiles(
                        section = section,
                        result = DeleteResult(deleted = outcome.succeeded, failed = outcome.failed),
                        announce = false,
                    )
                    outcome
                }
                finishDelete(section, files, toTrash, result, folderResult)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                finishWithError(section, files, toTrash, error)
            }
        }
    }

    private fun publishProgress(progress: BulkDeleteProgress) {
        _deleteState.update {
            it.copy(
                processedCount = progress.processedCount,
                deletedCount = progress.deletedCount,
                failedCount = progress.failedCount,
                freedBytes = progress.freedBytes,
                chunkIndex = progress.chunkIndex,
                chunkCount = progress.chunkCount,
            )
        }
    }

    /** MediaStore 모드: 200개짜리 시스템 확인 창을 순서대로 띄운다. */
    private fun startSystemDelete(section: CleanerSection, files: List<MediaFile>, toTrash: Boolean) {
        val session = ChunkedDeleteSession(files, DeleteChunking.DEFAULT_CHUNK_SIZE)
        systemSession = session
        _deleteState.value = DeleteUiState(
            phase = DeletePhase.RUNNING,
            section = section,
            trash = toTrash,
            mode = DeleteMode.MEDIA_STORE,
            totalCount = session.totalCount,
            totalBytes = session.totalBytes,
            chunkSize = session.chunkSize,
            chunkCount = session.chunkCount,
        )
        requestNextSystemChunk()
    }

    private fun requestNextSystemChunk() {
        val session = systemSession ?: return
        val chunk = session.currentChunk
        if (chunk == null) {
            completeSystemSession()
            return
        }
        if (deleteCancel.get()) {
            session.cancel()
            publishSessionProgress(session)
            completeSystemSession()
            return
        }

        viewModelScope.launch {
            val sender = runCatching {
                trash.createRequest(chunk, trash = _deleteState.value.trash)
            }.getOrNull()

            // 기다리는 동안 사용자가 중단했거나 흐름이 바뀌었으면 요청을 버린다.
            if (systemSession !== session || deleteCancel.get()) return@launch

            if (sender == null) {
                session.completeCurrent(ChunkDecision.SKIPPED)
                publishSessionProgress(session, message = "일부 항목의 시스템 확인 창을 만들지 못해 건너뛰었습니다.")
                requestNextSystemChunk()
                return@launch
            }

            _deleteState.update {
                it.copy(
                    phase = DeletePhase.AWAITING_CONFIRM,
                    pendingRequest = SystemDeleteRequest(
                        id = ++requestSeq,
                        sender = sender,
                        chunkNumber = session.currentChunkNumber,
                        chunkCount = session.chunkCount,
                    ),
                )
            }
        }
    }

    /** 시스템 확인 창의 결과(허용/취소). */
    fun onSystemDeleteResult(approved: Boolean) {
        val session = systemSession ?: return
        if (_deleteState.value.phase != DeletePhase.AWAITING_CONFIRM) return
        val chunk = session.currentChunk ?: return
        val section = _deleteState.value.section

        val continues = session.completeCurrent(
            if (approved) ChunkDecision.APPROVED else ChunkDecision.DECLINED,
        )
        if (approved) {
            applyDeletedFiles(
                section = section,
                result = DeleteResult(deleted = chunk),
                announce = false,
            )
        }
        publishSessionProgress(session)
        if (continues) requestNextSystemChunk() else completeSystemSession()
    }

    /** 시스템 확인 창을 띄우지 못했을 때(런처 실패 등). */
    fun onSystemDeleteLaunchFailed() {
        val session = systemSession ?: return
        if (_deleteState.value.phase != DeletePhase.AWAITING_CONFIRM) return
        session.completeCurrent(ChunkDecision.DECLINED)
        publishSessionProgress(session)
        completeSystemSession(note = "시스템 확인 창을 열지 못해 남은 항목은 처리하지 않았습니다.")
    }

    /** 화면의 '중단' 버튼. */
    fun cancelDelete() {
        if (!_deleteState.value.active) return
        deleteCancel.set(true)
        val session = systemSession
        if (session != null) {
            session.cancel()
            publishSessionProgress(session)
            completeSystemSession()
        }
        // 직접 삭제는 실행 중인 러너가 다음 묶음 경계에서 멈춘다.
    }

    private fun publishSessionProgress(session: ChunkedDeleteSession, message: String? = null) {
        _deleteState.update {
            it.copy(
                phase = DeletePhase.RUNNING,
                pendingRequest = null,
                processedCount = session.processedCount,
                deletedCount = session.approvedCount,
                freedBytes = session.approvedBytes,
                chunkIndex = session.processedChunks,
                chunkCount = session.chunkCount,
                message = message ?: it.message,
            )
        }
    }

    private fun completeSystemSession(note: String? = null) {
        val session = systemSession ?: return
        systemSession = null
        val section = _deleteState.value.section
        val toTrash = _deleteState.value.trash
        val base = BulkDeleteSummary(
            totalCount = session.totalCount,
            deletedCount = session.approvedCount,
            failedCount = 0,
            skippedCount = session.skippedCount,
            totalBytes = session.totalBytes,
            freedBytes = session.approvedBytes,
            chunkSize = session.chunkSize,
            chunkCount = session.chunkCount,
            processedChunks = session.processedChunks,
            status = if (session.cancelled) BulkDeleteStatus.CANCELLED else BulkDeleteStatus.COMPLETED,
        )
        deleteJob = viewModelScope.launch {
            try {
                finishDelete(section, session.files, toTrash, base, null, note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                finishWithError(section, session.files, toTrash, error)
            }
        }
    }

    /** 끝난 뒤: 목록을 다시 읽어 실제로 남은 개수·용량을 세고 요약을 보여 준다. */
    private suspend fun finishDelete(
        section: CleanerSection,
        files: List<MediaFile>,
        toTrash: Boolean,
        base: BulkDeleteSummary,
        folderResult: FolderDeleteResult?,
        note: String? = null,
    ) {
        val refreshed = runCatching { refreshSection(section) }.getOrNull()
        val predictedRemaining = (files.size - base.deletedCount).coerceAtLeast(0)
        // 다시 읽은 목록이 비었는데 처리 결과가 '전부 삭제'가 아니면 권한 문제 등으로 읽지 못한 것으로 본다.
        val scanUsable = refreshed != null && (refreshed.isNotEmpty() || predictedRemaining == 0)

        val stillThere = if (scanUsable) files.filter { it.id in refreshed.orEmpty() } else null
        val removedCount = stillThere?.let { files.size - it.size } ?: base.deletedCount
        val removedBytes = stillThere
            ?.let { remaining -> (base.totalBytes - remaining.sumOf { it.sizeBytes }).coerceAtLeast(0L) }
            ?: base.freedBytes

        val folderNote = folderResult
            ?.takeIf { it.deleted.isNotEmpty() }
            ?.let { "빈 폴더 ${it.deleted.size}개도 함께 삭제했습니다." }

        val summary = DeleteSummary(
            totalCount = files.size,
            totalBytes = base.totalBytes,
            removedCount = removedCount,
            removedBytes = removedBytes,
            failedCount = base.failedCount,
            chunkSize = base.chunkSize,
            chunkCount = base.chunkCount,
            processedChunks = base.processedChunks,
            cancelled = base.cancelled,
            trash = toTrash,
            scanRefreshed = scanUsable,
            note = folderNote ?: note,
        )

        _deleteState.update {
            it.copy(
                phase = DeletePhase.FINISHED,
                pendingRequest = null,
                deletedCount = removedCount,
                freedBytes = removedBytes,
                summary = summary,
            )
        }

        if (removedCount > 0 || (folderResult?.deleted?.isNotEmpty() == true)) {
            recordCleanup(
                CleanupRecord(
                    finishedAt = System.currentTimeMillis(),
                    freedBytes = removedBytes,
                    removedCount = removedCount,
                    sectionLabel = sectionLabel(section),
                    trash = toTrash,
                ),
            )
        }
    }

    private fun recordCleanup(record: CleanupRecord) {
        _history.value = prefs.addHistory(record)
    }

    private fun sectionLabel(section: CleanerSection): String = when (section) {
        CleanerSection.SCREENSHOTS -> "스크린샷·다운로드"
        CleanerSection.JUNK -> "찌꺼기"
        CleanerSection.RECORDINGS -> "통화 녹음"
    }

    private suspend fun finishWithError(
        section: CleanerSection,
        files: List<MediaFile>,
        toTrash: Boolean,
        error: Exception,
    ) {
        val base = BulkDeleteSummary(
            totalCount = files.size,
            deletedCount = 0,
            failedCount = 0,
            skippedCount = files.size,
            totalBytes = files.sumOf { it.sizeBytes },
            freedBytes = 0L,
            chunkSize = DeleteChunking.DEFAULT_CHUNK_SIZE,
            chunkCount = DeleteChunking.chunkCount(files.size),
            processedChunks = 0,
            status = BulkDeleteStatus.CANCELLED,
        )
        finishDelete(
            section = section,
            files = files,
            toTrash = toTrash,
            base = base,
            folderResult = null,
            note = error.message ?: "정리 중 문제가 생겨 멈췄습니다.",
        )
    }

    fun dismissDeleteSummary() {
        if (_deleteState.value.phase != DeletePhase.FINISHED) return
        _deleteState.value = DeleteUiState()
    }

    private suspend fun refreshSection(section: CleanerSection): Set<String> = when (section) {
        CleanerSection.SCREENSHOTS -> {
            val files = scanner.scanScreenshots(_screenshotState.value.folders)
            applyScreenshots(files)
            files.mapTo(HashSet()) { it.id }
        }
        CleanerSection.RECORDINGS -> {
            val files = scanner.scanRecordings()
            applyRecordings(files)
            files.mapTo(HashSet()) { it.id }
        }
        CleanerSection.JUNK -> {
            val result = scanner.scanJunk(
                now = System.currentTimeMillis(),
                allFilesAccess = _permissions.value.allFiles,
            )
            applyJunk(result)
            result.allFiles.mapTo(HashSet()) { it.id }
        }
    }

    private fun removeEmptyFolders(result: FolderDeleteResult) {
        if (result.deleted.isEmpty()) return
        val deleted = result.deleted.toSet()
        _junkState.update { current ->
            current.copy(
                emptyFolders = current.emptyFolders.filterNot { it.relativePath in deleted },
                checkedFolders = current.checkedFolders - deleted,
            )
        }
    }

    private fun setNotice(section: CleanerSection, message: String) {
        when (section) {
            CleanerSection.SCREENSHOTS -> _screenshotState.update { it.copy(notice = message) }
            CleanerSection.JUNK -> _junkState.update { it.copy(notice = message) }
            CleanerSection.RECORDINGS -> _recordingState.update { it.copy(notice = message) }
        }
    }

    private fun applyDeletedFiles(section: CleanerSection, result: DeleteResult, announce: Boolean = true) {
        if (result.deleted.isEmpty() && result.failed.isEmpty()) return
        val deletedIds = result.deleted.mapTo(HashSet()) { it.id }
        val notice = if (announce) buildString {
            append("${result.deleted.size}개 파일(${SizeFormatter.format(result.freedBytes)})을 삭제했습니다.")
            if (result.hasFailure) append(" ${result.failed.size}개는 삭제하지 못했습니다.")
        } else {
            null
        }

        when (section) {
            CleanerSection.SCREENSHOTS -> _screenshotState.update {
                it.copy(
                    items = it.items.filterNot { file -> file.id in deletedIds },
                    deselected = it.deselected - deletedIds,
                    notice = notice ?: it.notice,
                )
            }
            CleanerSection.RECORDINGS -> {
                if (audioPreview.state.value.fileId in deletedIds) audioPreview.stop()
                _recordingState.update {
                    it.copy(
                        items = it.items.filterNot { file -> file.id in deletedIds },
                        deselected = it.deselected - deletedIds,
                        notice = notice ?: it.notice,
                    )
                }
            }
            CleanerSection.JUNK -> _junkState.update { state ->
                val groups = state.groups.mapValues { (_, files) ->
                    files.filterNot { file -> file.id in deletedIds }
                }.filterValues { it.isNotEmpty() }
                state.copy(
                    groups = groups,
                    checked = state.checked - deletedIds,
                    notice = notice ?: state.notice,
                )
            }
        }
    }

    fun clearNotice(section: CleanerSection) {
        when (section) {
            CleanerSection.SCREENSHOTS -> _screenshotState.update { it.copy(notice = null) }
            CleanerSection.JUNK -> _junkState.update { it.copy(notice = null) }
            CleanerSection.RECORDINGS -> _recordingState.update { it.copy(notice = null) }
        }
    }

    override fun onCleared() {
        deleteJob?.cancel()
        audioPreview.close()
        super.onCleared()
    }
}
